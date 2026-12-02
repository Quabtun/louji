package com.quabtun.louji.util

import android.content.Context
import android.location.Geocoder
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.core.ServiceSettings
import com.amap.api.services.geocoder.GeocodeQuery
import com.amap.api.services.geocoder.GeocodeResult
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeQuery
import com.amap.api.services.geocoder.RegeocodeResult
import com.amap.api.services.help.Inputtips
import com.amap.api.services.help.InputtipsQuery
import com.quabtun.louji.BuildConfig
import com.quabtun.louji.data.ai.LocalPrivacyRedactor
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 全 App 统一、隐私合规、同城优先的地址 → GCJ-02 坐标解析服务。
 *
 * 隐私铁律：任何地址查询前必须先经过 [LocalPrivacyRedactor] 门禁清洗；
 * 只发送纯公开小区/道路/楼栋名称，绝不外发手机号、尾号、房号、姓名或备注。
 * [cachedCity] 与参考锚点仅用于同城检索过滤与距离排序，绝不把当前锚点直接当作订单坐标返回。
 */
class AddressGeocoder(private val context: Context) {

    data class ResolvedLocation(
        val latitude: Double,
        val longitude: Double,
        val matchedName: String? = null,
        val city: String? = null,
    )

    @Volatile
    private var cachedCity: String? = null
    @Volatile
    private var anchorLat: Double? = null
    @Volatile
    private var anchorLng: Double? = null

    /** 缓存当前所在城市名与参考锚点，仅用于同城检索提示与距离排序。 */
    fun updateCityHint(city: String?, anchorLat: Double? = null, anchorLng: Double? = null) {
        val cleanCity = city?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanCity != null) cachedCity = cleanCity
        if (anchorLat != null && anchorLng != null &&
            CoordinateConverter.isInChinaMainland(anchorLat, anchorLng)
        ) {
            this.anchorLat = anchorLat
            this.anchorLng = anchorLng
        }
    }

    suspend fun resolve(rawLocation: String): ResolvedLocation? = withContext(Dispatchers.IO) {
        // 步骤 1：隐私门禁 —— 清洗并拦截敏感词。
        val clean = LocalPrivacyRedactor.sanitizeExternalDestinationName(rawLocation)
        if (clean == "目的地" || LocalPrivacyRedactor.shouldBlockExternalMapSearch(clean)) {
            return@withContext null
        }

        // 步骤 2：轻量获取同城提示（仅记录 city，不返回当前 GPS 坐标）。
        var city = cachedCity
        if (city.isNullOrBlank() && LocationHelper.hasPermission(context)) {
            city = withTimeoutOrNull(CITY_HINT_TIMEOUT_MS) {
                (LocationHelper.currentPlace(context) as? LocationHelper.Result.Success)?.city
            }
            if (!city.isNullOrBlank()) cachedCity = city
        }
        val queryCity = city.orEmpty()

        // 步骤 3：多级候选查找（高德 Inputtips → 高德 Geocode → 系统 Geocoder）。
        val candidates = CoordinateConverter.normalizeAddressQueryCandidates(clean)
        for (candidate in candidates) {
            if (BuildConfig.HAS_AMAP_KEY) {
                amapInputtips(candidate, queryCity)?.let { return@withContext it }
                amapGeocode(candidate, queryCity)?.let { return@withContext it }
            }
            androidGeocode(candidate)?.let { return@withContext it }
        }
        null
    }

    /** 统一收口逆地理编码，优先给出简洁精准的小区名，供拖动选点时直观展示。 */
    suspend fun reverseGeocode(latitude: Double, longitude: Double): String? =
        withContext(Dispatchers.IO) {
            if (BuildConfig.HAS_AMAP_KEY) {
                amapReverse(latitude, longitude) ?: androidReverse(latitude, longitude)
            } else {
                androidReverse(latitude, longitude)
            }
        }

    // ---------------------------------------------------------------------------------------------
    // 高德 Inputtips：小区/大厦 POI 精准度最高，自带 city 限定；多条命中时选距离本机锚点最近者。
    // ---------------------------------------------------------------------------------------------
    private suspend fun amapInputtips(
        keyword: String,
        city: String,
    ): ResolvedLocation? = withTimeoutOrNull(GEO_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            var inputtips: Inputtips? = null
            runCatching {
                ServiceSettings.updatePrivacyShow(context, true, true)
                ServiceSettings.updatePrivacyAgree(context, true)
                val client = Inputtips(context, InputtipsQuery(keyword, city))
                client.setInputtipsListener(Inputtips.InputtipsListener { tips, code ->
                    val result = if (code == AMapException.CODE_AMAP_SUCCESS) {
                        val pois = tips.orEmpty().mapNotNull { tip ->
                            val point = tip.point
                            if (point == null ||
                                !CoordinateConverter.isInChinaMainland(point.latitude, point.longitude)
                            ) {
                                null
                            } else {
                                Triple(
                                    tip.name?.trim()?.takeIf { it.isNotEmpty() },
                                    point.latitude,
                                    point.longitude,
                                )
                            }
                        }
                        pickNearest(pois)?.let {
                            ResolvedLocation(
                                latitude = it.second,
                                longitude = it.third,
                                matchedName = it.first,
                                city = city.takeIf { value -> value.isNotEmpty() },
                            )
                        }
                    } else {
                        null
                    }
                    if (continuation.isActive) continuation.resume(result)
                })
                inputtips = client
                client.requestInputtipsAsyn()
            }.onFailure {
                if (continuation.isActive) continuation.resume(null)
            }
            continuation.invokeOnCancellation {
                runCatching { inputtips?.setInputtipsListener(null) }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 高德正向地理编码（直接输出 GCJ-02）。
    // ---------------------------------------------------------------------------------------------
    private suspend fun amapGeocode(
        address: String,
        city: String,
    ): ResolvedLocation? = withTimeoutOrNull(GEO_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            var search: GeocodeSearch? = null
            runCatching {
                ServiceSettings.updatePrivacyShow(context, true, true)
                ServiceSettings.updatePrivacyAgree(context, true)
                val client = GeocodeSearch(context)
                search = client
                client.setOnGeocodeSearchListener(
                    object : GeocodeSearch.OnGeocodeSearchListener {
                        override fun onRegeocodeSearched(result: RegeocodeResult?, code: Int) = Unit

                        override fun onGeocodeSearched(result: GeocodeResult?, code: Int) {
                            val resolved = if (code == AMapException.CODE_AMAP_SUCCESS) {
                                result?.geocodeAddressList.orEmpty()
                                    .mapNotNull { item ->
                                        val point = item.latLonPoint
                                        if (point == null ||
                                            !CoordinateConverter.isInChinaMainland(
                                                point.latitude,
                                                point.longitude,
                                            )
                                        ) {
                                            null
                                        } else {
                                            Triple(
                                                item.formatAddress?.trim()
                                                    ?.takeIf { it.isNotEmpty() },
                                                point.latitude,
                                                point.longitude,
                                            )
                                        }
                                    }
                                    .let { pickNearest(it) }
                                    ?.let {
                                        ResolvedLocation(
                                            latitude = it.second,
                                            longitude = it.third,
                                            matchedName = it.first,
                                            city = city.takeIf { value -> value.isNotEmpty() },
                                        )
                                    }
                            } else {
                                null
                            }
                            if (continuation.isActive) continuation.resume(resolved)
                        }
                    },
                )
                client.getFromLocationNameAsyn(GeocodeQuery(address, city))
            }.onFailure {
                if (continuation.isActive) continuation.resume(null)
            }
            continuation.invokeOnCancellation {
                runCatching { search?.setOnGeocodeSearchListener(null) }
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 系统 Geocoder 兜底：拿到坐标后统一转 GCJ-02（境外原样保留）。
    // ---------------------------------------------------------------------------------------------
    private fun androidGeocode(address: String): ResolvedLocation? = runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        Geocoder(context, Locale.CHINA)
            .getFromLocationName(address, 1)
            ?.firstOrNull()
            ?.let { item ->
                val gcj = CoordinateConverter.wgs84ToGcj02(item.latitude, item.longitude)
                ResolvedLocation(
                    latitude = gcj.first,
                    longitude = gcj.second,
                    matchedName = item.featureName?.trim()?.takeIf { it.isNotEmpty() },
                    city = item.locality?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
    }.getOrNull()

    private suspend fun amapReverse(latitude: Double, longitude: Double): String? =
        withTimeoutOrNull(GEO_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                var search: GeocodeSearch? = null
                runCatching {
                    ServiceSettings.updatePrivacyShow(context, true, true)
                    ServiceSettings.updatePrivacyAgree(context, true)
                    val client = GeocodeSearch(context)
                    search = client
                    client.setOnGeocodeSearchListener(
                        object : GeocodeSearch.OnGeocodeSearchListener {
                            override fun onRegeocodeSearched(result: RegeocodeResult?, code: Int) {
                                val name = if (code == AMapException.CODE_AMAP_SUCCESS) {
                                    val address = result?.regeocodeAddress
                                    sequenceOf(
                                        address?.pois?.firstOrNull()?.title,
                                        address?.aois?.firstOrNull()?.aoiName,
                                        address?.formatAddress,
                                    ).mapNotNull { it?.trim()?.takeIf { v -> v.isNotEmpty() } }
                                        .firstOrNull()
                                } else {
                                    null
                                }
                                if (continuation.isActive) continuation.resume(name?.take(80))
                            }

                            override fun onGeocodeSearched(result: GeocodeResult?, code: Int) = Unit
                        },
                    )
                    client.getFromLocationAsyn(
                        RegeocodeQuery(LatLonPoint(latitude, longitude), 120f, GeocodeSearch.AMAP),
                    )
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
                continuation.invokeOnCancellation {
                    runCatching { search?.setOnGeocodeSearchListener(null) }
                }
            }
        }

    private fun androidReverse(latitude: Double, longitude: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        Geocoder(context, Locale.CHINA)
            .getFromLocation(latitude, longitude, 1)
            ?.firstOrNull()
            ?.let { item ->
                listOfNotNull(item.subLocality, item.thoroughfare, item.featureName)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString("")
                    .takeIf { it.isNotBlank() }
                    ?.take(80)
            }
    }.getOrNull()

    /** 多条有效 POI 且已知参考锚点时，选距离本机最近的一条，杜绝跨省同名小区偏移。 */
    private fun pickNearest(pois: List<Triple<String?, Double, Double>>): Triple<String?, Double, Double>? {
        if (pois.isEmpty()) return null
        val anchorLat = anchorLat
        val anchorLng = anchorLng
        if (anchorLat == null || anchorLng == null || pois.size == 1) return pois.first()
        return pois.minByOrNull { distanceMeters(anchorLat, anchorLng, it.second, it.third) }
            ?: pois.first()
    }

    private fun distanceMeters(
        lat1: Double, lng1: Double, lat2: Double, lng2: Double,
    ): Double {
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)
        val dLat = radLat2 - radLat1
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(radLat1) * cos(radLat2) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * 6_371_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    private companion object {
        const val GEO_TIMEOUT_MS = 5_000L
        const val CITY_HINT_TIMEOUT_MS = 2_500L
    }
}
