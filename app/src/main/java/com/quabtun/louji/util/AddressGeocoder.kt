package com.quabtun.louji.util

import android.content.Context
import android.location.Geocoder
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.core.ServiceSettings
import com.amap.api.services.geocoder.GeocodeQuery
import com.amap.api.services.geocoder.GeocodeResult
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeAddress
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
 * [currentCity] 与参考锚点只用于同城检索过滤与距离排序/跨城纠偏，绝不把当前锚点直接当作订单坐标。
 *
 * 城市与锚点持久化在 SharedPreferences `louji_geo_city_hint`，冷启动也能同城优先。
 */
class AddressGeocoder(context: Context) {

    data class ResolvedLocation(
        val latitude: Double,
        val longitude: Double,
        val matchedName: String? = null,
        val city: String? = null,
    )

    private val appContext = context.applicationContext

    private val prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var cachedCity: String? = prefs.getString(KEY_CITY, null)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    @Volatile
    private var anchorLat: Double? = prefs.getFloat(KEY_ANCHOR_LAT, Float.NaN)
        .takeIf { !it.isNaN() }
        ?.toDouble()

    @Volatile
    private var anchorLng: Double? = prefs.getFloat(KEY_ANCHOR_LNG, Float.NaN)
        .takeIf { !it.isNaN() }
        ?.toDouble()

    /** 最近一次确认的城市；Inputtips 同城限定与跨城纠偏都以此为准。 */
    fun currentCity(): String = cachedCity.orEmpty()

    /** 缓存当前所在城市名与参考锚点，仅用于同城检索提示与距离排序；同时落盘以便冷启动复用。 */
    fun updateCityHint(city: String?, anchorLat: Double? = null, anchorLng: Double? = null) {
        val cleanCity = city?.trim()?.takeIf { it.isNotEmpty() }
        val editor = prefs.edit()
        if (cleanCity != null && cleanCity != cachedCity) {
            cachedCity = cleanCity
            editor.putString(KEY_CITY, cleanCity)
        }
        if (anchorLat != null && anchorLng != null &&
            CoordinateConverter.isInChinaMainland(anchorLat, anchorLng)
        ) {
            this.anchorLat = anchorLat
            this.anchorLng = anchorLng
            editor.putFloat(KEY_ANCHOR_LAT, anchorLat.toFloat())
            editor.putFloat(KEY_ANCHOR_LNG, anchorLng.toFloat())
        }
        editor.apply()
    }

    suspend fun resolve(rawLocation: String): ResolvedLocation? = withContext(Dispatchers.IO) {
        // 步骤 1：隐私门禁 —— 清洗并拦截敏感词。
        val clean = LocalPrivacyRedactor.sanitizeExternalDestinationName(rawLocation)
        if (clean == "目的地" || LocalPrivacyRedactor.shouldBlockExternalMapSearch(clean)) {
            return@withContext null
        }

        // 步骤 2：确保同城提示（只取 city/anchor，不把当前 GPS 坐标当订单坐标返回）。
        var city = cachedCity
        if (city.isNullOrBlank() && LocationHelper.hasPermission(appContext)) {
            val hint = withTimeoutOrNull(CITY_HINT_TIMEOUT_MS) {
                LocationHelper.currentPlace(appContext)
            }
            if (hint is LocationHelper.Result.Success) {
                updateCityHint(hint.city, hint.latitude, hint.longitude)
                city = currentCity()
            }
        }
        val queryCity = city.orEmpty()

        // 步骤 3：多级候选查找（同城优先，街号地址先走 Geocode，小区/POI 先走 Inputtips）。
        val candidates = CoordinateConverter.normalizeAddressQueryCandidates(clean)
        var cityLimitedMiss = false
        for (candidate in candidates) {
            val streetAddress = STREET_ADDRESS_HINT.containsMatchIn(candidate)
            if (BuildConfig.HAS_AMAP_KEY) {
                val attempts: List<suspend () -> ResolvedLocation?> = if (streetAddress) {
                    listOf(
                        { amapGeocode(candidate, queryCity) },
                        { amapInputtips(candidate, queryCity, cityLimit = queryCity.isNotEmpty()) },
                    )
                } else {
                    listOf(
                        { amapInputtips(candidate, queryCity, cityLimit = queryCity.isNotEmpty()) },
                        { amapGeocode(candidate, queryCity) },
                    )
                }
                for (attempt in attempts) {
                    val found = attempt()
                    if (found != null && isWithinReasonableRange(found, candidate)) {
                        return@withContext found.withCity(found.city ?: city)
                    }
                    if (queryCity.isNotEmpty()) cityLimitedMiss = true
                }
            }
            androidGeocode(candidate)?.let { resolved ->
                if (isWithinReasonableRange(resolved, candidate)) return@withContext resolved
            }
        }

        // 步骤 4：同城全部落空时，才用最宽松候选做一次全国检索（无 cityLimit）。
        if (BuildConfig.HAS_AMAP_KEY && cityLimitedMiss && queryCity.isNotEmpty()) {
            val fallbackKeyword = candidates.lastOrNull() ?: clean
            amapInputtips(fallbackKeyword, queryCity, cityLimit = false)
                ?.takeIf { isWithinReasonableRange(it, fallbackKeyword) }
                ?.let { return@withContext it }
        }
        null
    }

    /**
     * 统一收口逆地理编码，优先给出简洁精准的小区/AOI 名，供拖动选点与长按选点直观展示。
     * 查询半径 60m：只取针尖附近的语义，避免命中隔壁小区或街道中心。
     */
    suspend fun reverseGeocode(latitude: Double, longitude: Double): String? =
        withContext(Dispatchers.IO) {
            if (BuildConfig.HAS_AMAP_KEY) {
                amapReverse(latitude, longitude) ?: androidReverse(latitude, longitude)
            } else {
                androidReverse(latitude, longitude)
            }
        }

    // ---------------------------------------------------------------------------------------------
    // 高德 Inputtips：小区/大厦 POI 精准度最高；默认同城限定，多命中时选距锚点最近者。
    // ---------------------------------------------------------------------------------------------
    private suspend fun amapInputtips(
        keyword: String,
        city: String,
        cityLimit: Boolean,
    ): ResolvedLocation? = withTimeoutOrNull(GEO_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            var inputtips: Inputtips? = null
            runCatching {
                ServiceSettings.updatePrivacyShow(appContext, true, true)
                ServiceSettings.updatePrivacyAgree(appContext, true)
                val query = InputtipsQuery(keyword, city).apply { setCityLimit(cityLimit) }
                val client = Inputtips(appContext, query)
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
    // 高德正向地理编码（直接输出 GCJ-02）：带门牌的街道地址用它比 Inputtips 更准。
    // ---------------------------------------------------------------------------------------------
    private suspend fun amapGeocode(
        address: String,
        city: String,
    ): ResolvedLocation? = withTimeoutOrNull(GEO_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            var search: GeocodeSearch? = null
            runCatching {
                ServiceSettings.updatePrivacyShow(appContext, true, true)
                ServiceSettings.updatePrivacyAgree(appContext, true)
                val client = GeocodeSearch(appContext)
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
        Geocoder(appContext, Locale.CHINA)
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
                    ServiceSettings.updatePrivacyShow(appContext, true, true)
                    ServiceSettings.updatePrivacyAgree(appContext, true)
                    val client = GeocodeSearch(appContext)
                    search = client
                    client.setOnGeocodeSearchListener(
                        object : GeocodeSearch.OnGeocodeSearchListener {
                            override fun onRegeocodeSearched(result: RegeocodeResult?, code: Int) {
                                val address = if (code == AMapException.CODE_AMAP_SUCCESS) {
                                    result?.regeocodeAddress
                                } else {
                                    null
                                }
                                address?.city?.trim()?.takeIf { it.isNotEmpty() }?.let { city ->
                                    // 顺手用逆地理结果刷新同城提示，下一次正向寻址即可同城优先。
                                    updateCityHint(city)
                                }
                                val name = pickReverseLabel(address)
                                if (continuation.isActive) continuation.resume(name?.take(80))
                            }

                            override fun onGeocodeSearched(result: GeocodeResult?, code: Int) = Unit
                        },
                    )
                    client.getFromLocationAsyn(
                        RegeocodeQuery(LatLonPoint(latitude, longitude), 60f, GeocodeSearch.AMAP),
                    )
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
                continuation.invokeOnCancellation {
                    runCatching { search?.setOnGeocodeSearchListener(null) }
                }
            }
        }

    /**
     * 逆地理命名优先级：针尖所在 AOI（≤60m）→ 35m 内最近有效 POI（过滤停车场/出入口/公厕等）
     * → 街道+门牌号 → formatAddress 去掉省/市/区前缀。保证显示的是「XX巷43号」这类真实门牌，
     * 而不是宽泛的街道中心名。
     */
    private fun pickReverseLabel(address: RegeocodeAddress?): String? {
        if (address == null) return null
        // 1) 针尖落在某个 AOI（小区/园区）内，AOI 名最贴近本体。
        address.aois.orEmpty()
            .mapNotNull { aoi ->
                val name = aoi.aoiName?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val distance = aoi.distance
                if (distance.isNaN() || distance < 0f || distance > AOI_MAX_DISTANCE_METERS) {
                    null
                } else {
                    name to distance
                }
            }
            .minByOrNull { it.second }
            ?.first
            ?.let { return it.take(80) }

        // 2) 35m 内最近的有效 POI（排除停车场、门岗、公厕、快递柜等无意义点）。
        address.pois.orEmpty()
            .mapNotNull { poi ->
                val title = poi.title?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val type = listOfNotNull(poi.typeDes, poi.typeCode).joinToString(" ")
                if (POI_NOISE.containsMatchIn(title) || POI_NOISE.containsMatchIn(type)) {
                    return@mapNotNull null
                }
                val distance = poi.distance
                if (distance < 0 || distance > POI_MAX_DISTANCE_METERS) null else title to distance
            }
            .minByOrNull { it.second }
            ?.first
            ?.let { return it.take(80) }

        // 3) 街道 + 门牌号。
        address.streetNumber?.let { number ->
            val street = number.street?.trim().orEmpty()
            val doorplate = number.number?.trim().orEmpty()
            val combined = (street + doorplate).trim()
            if (combined.isNotEmpty()) return combined.take(80)
        }

        // 4) 完整地址去掉省/市/区前缀，避免「广东省珠海市金湾区」这类冗长前缀。
        val formatted = stripAdministrativePrefix(address)
        return formatted?.take(80)
    }

    private fun stripAdministrativePrefix(address: RegeocodeAddress): String? {
        val formatted = address.formatAddress?.trim().takeIf { !it.isNullOrEmpty() } ?: return null
        var result = formatted
        listOfNotNull(address.province, address.city, address.district)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { prefix ->
                if (result.startsWith(prefix)) result = result.removePrefix(prefix)
            }
        result = result.trim().trimStart('，', ',', '、')
        return result.ifBlank { formatted }
    }

    private fun androidReverse(latitude: Double, longitude: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        Geocoder(appContext, Locale.CHINA)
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

    /**
     * 跨城过滤：已知锚点时，超过 80km 的命中视为同名/市政级误匹配。
     * 豁免：原地址本身明确写了其他省/市名（如「北京市朝阳区…」），说明用户就是要查异地地址。
     */
    private fun isWithinReasonableRange(resolved: ResolvedLocation, query: String): Boolean {
        if (declaresOtherRegion(query, cachedCity)) return true
        val anchorLat = anchorLat ?: return true
        val anchorLng = anchorLng ?: return true
        return distanceMeters(
            anchorLat,
            anchorLng,
            resolved.latitude,
            resolved.longitude,
        ) <= MAX_ANCHOR_DISTANCE_METERS
    }

    private fun ResolvedLocation.withCity(fallback: String?): ResolvedLocation =
        if (city.isNullOrBlank() && !fallback.isNullOrBlank()) copy(city = fallback) else this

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

    internal companion object {
        const val PREF_NAME = "louji_geo_city_hint"
        const val KEY_CITY = "city"
        const val KEY_ANCHOR_LAT = "anchor_lat"
        const val KEY_ANCHOR_LNG = "anchor_lng"

        const val GEO_TIMEOUT_MS = 5_000L
        const val CITY_HINT_TIMEOUT_MS = 4_000L

        /** 逆地理查询半径与语义阈值。 */
        const val AOI_MAX_DISTANCE_METERS = 60f
        const val POI_MAX_DISTANCE_METERS = 35

        /** 锚点到命中点的最大可信距离：超过 80km 视为跨城误匹配。 */
        const val MAX_ANCHOR_DISTANCE_METERS = 80_000.0

        /** 含门牌/道路特征的地址优先走正向 Geocode。 */
        val STREET_ADDRESS_HINT = Regex("""[0-9一二三四五六七八九十]+\s*(?:号|弄)|[路街巷]""")

        /** 省/市行政区名（2–7 个汉字 + 行政后缀）。 */
        val REGION_PATTERN = Regex("""[\u4e00-\u9fa5]{2,7}(?:省|市)""")

        /** 以「X市」结尾但不是行政区的普通词：城市/都市/夜市/菜市/超市等。 */
        val NON_ADMIN_REGION_SUFFIX = Regex(
            """(?:城市|都市|夜市|早市|菜市|超市|集市|闹市|黑市|股市|楼市|车市|门市|""" +
                """花市|鱼市|旧市|老市|新市)$""",
        )

        /** 「XX市/XX省」后紧跟这些字时是市政/市民/省心/省政府等普通词，不是行政区。 */
        const val REGION_NOISE_NEXT = "场超门夜菜上股楼车民面政区中府心事钱力时院馆"

        /**
         * 判断地址里是否明确写了「非本机城市」的省/市名；市场/超市/市政/市中心等普通词不算行政区。
         * 纯函数（currentCity 外部传入），可直接 JVM 单测。
         */
        internal fun declaresOtherRegion(query: String, currentCity: String?): Boolean {
            val city = currentCity?.removeSuffix("市")?.trim().orEmpty()
            var index = 0
            while (index < query.length) {
                val match = REGION_PATTERN.find(query, index) ?: return false
                index = match.range.last + 1
                val region = match.value
                // 「某市场」里的「某市」不是行政区名。
                if (NON_ADMIN_REGION_SUFFIX.containsMatchIn(region)) continue
                val next = query.getOrNull(index)
                if (next != null && next in REGION_NOISE_NEXT) continue
                if (city.isNotEmpty() && region.contains(city)) continue
                return true
            }
            return false
        }

        /** 无意义 POI：停车场/出入口/公厕/ATM/快递柜/充电桩/菜鸟驿站等。 */
        val POI_NOISE = Regex(
            """停车场|停车库|停车位|出入口|公厕|厕所|ATM|快递柜|充电桩|菜鸟驿站|""" +
                """(?:大门|正门|南门|北门|东门|西门|侧门|后门|入口|出口)$""",
        )
    }
}
