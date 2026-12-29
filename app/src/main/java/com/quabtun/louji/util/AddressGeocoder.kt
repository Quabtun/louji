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
import com.quabtun.louji.util.ClipboardOrderParser
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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

    /** 逆地理结果：主推荐地址 + 针尖周边去重后的多个可选地名（按距离优先排序）。 */
    data class ReverseGeocodeResult(
        val primaryAddress: String,
        val candidates: List<String>,
        val city: String? = null,
        val district: String? = null,
    )

    private val appContext = context.applicationContext

    private val prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** 用户设置的工作城市/区县；非空时正向寻址强限定，杜绝跨市/跨区重名漂移。 */
    @Volatile
    private var workCity: String? = prefs.getString(KEY_WORK_CITY, null)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    @Volatile
    private var workDistrict: String? = prefs.getString(KEY_WORK_DISTRICT, null)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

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

    /** 最近一次确认的城市（工作城市优先）；Inputtips 同城限定与跨城纠偏都以此为准。 */
    fun currentCity(): String = workCity ?: cachedCity.orEmpty()

    fun currentWorkCity(): String = workCity.orEmpty()

    fun currentWorkDistrict(): String = workDistrict.orEmpty()

    /** 返回最近缓存的合法同城参考坐标（仅用于地图初始居中兜底，绝不直接当订单坐标保存）。 */
    fun lastAnchor(): Pair<Double, Double>? {
        val lat = anchorLat ?: return null
        val lng = anchorLng ?: return null
        return if (CoordinateConverter.isInChinaMainland(lat, lng)) lat to lng else null
    }

    /** 设置/清除工作城市与区县；同时落盘，冷启动即可同城限定。 */
    fun setWorkRegion(city: String?, district: String?) {
        val cleanCity = city?.trim()?.takeIf { it.isNotEmpty() }
        val cleanDistrict = district?.trim()?.takeIf { it.isNotEmpty() }
        workCity = cleanCity
        workDistrict = cleanDistrict
        prefs.edit().apply {
            if (cleanCity != null) putString(KEY_WORK_CITY, cleanCity) else remove(KEY_WORK_CITY)
            if (cleanDistrict != null) {
                putString(KEY_WORK_DISTRICT, cleanDistrict)
            } else {
                remove(KEY_WORK_DISTRICT)
            }
        }.apply()
    }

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

    suspend fun resolve(
        rawLocation: String,
        referenceLandmarks: List<String> = emptyList(),
    ): ResolvedLocation? = withContext(Dispatchers.IO) {
        // 步骤 1：本地先剥掉可能混入的房号/楼层，再送隐私门禁 ——
        // 否则用户输入框带「401房」时整次地址搜索会被门禁拦截返回 null（明明查的是公开地名）。
        val publicAddress = runCatching {
            ClipboardOrderParser.splitAddress(rawLocation).location
        }.getOrNull()
            ?.trim('（', '）', '(', ')', ' ')
            ?.takeIf { it.isNotBlank() }
            ?: rawLocation.trim('（', '）', '(', ')', ' ')
        val clean = LocalPrivacyRedactor.sanitizeExternalDestinationName(publicAddress)
        if (clean == "目的地" || LocalPrivacyRedactor.shouldBlockExternalMapSearch(clean)) {
            return@withContext null
        }

        // 步骤 2：确保同城提示（只取 city/anchor，不把当前 GPS 坐标当订单坐标返回）。
        var city = cachedCity
        val configuredCity = workCity
        val configuredDistrict = workDistrict
        if (city.isNullOrBlank() && configuredCity.isNullOrBlank() &&
            LocationHelper.hasPermission(appContext)
        ) {
            val hint = withTimeoutOrNull(CITY_HINT_TIMEOUT_MS) {
                LocationHelper.currentPlace(appContext)
            }
            if (hint is LocationHelper.Result.Success) {
                updateCityHint(hint.city, hint.latitude, hint.longitude)
                city = currentCity()
            }
        }
        val effectiveCity = configuredCity ?: city
        val queryCity = effectiveCity.orEmpty()
        val strictRegion = !configuredCity.isNullOrBlank() || !configuredDistrict.isNullOrBlank()
        // 工作城市与本机 GPS 不同城时，旧 GPS 坐标不能用于 80km 过滤或距离排序。
        val useGpsAnchor = shouldApplyGpsAnchor(configuredCity, cachedCity)

        // 步骤 2.5：小地图公开参照地标 → 交叉锚点（最多取 2 个，平均坐标）。
        val miniMapAnchor = resolveLandmarkAnchor(
            referenceLandmarks = referenceLandmarks.take(2),
            city = queryCity,
            district = configuredDistrict,
        )

        // 步骤 3：多级候选查找（同城优先，街号地址先走 Geocode，小区/POI 先走 Inputtips）。
        val candidates = CoordinateConverter.normalizeAddressQueryCandidates(clean)
        val declaresForeign = declaresOtherRegion(clean, effectiveCity)
        val districtPrefix =
            if (!configuredDistrict.isNullOrBlank() &&
                !clean.contains(configuredDistrict.orEmpty()) && !declaresForeign
            ) {
                configuredDistrict
            } else {
                null
            }
        var cityLimitedMiss = false
        var weakFallback: ResolvedLocation? = null
        for (candidate in candidates) {
            val queries = buildList {
                if (districtPrefix != null) add(districtPrefix + candidate)
                add(candidate)
            }
            for (query in queries) {
                val streetAddress = STREET_ADDRESS_HINT.containsMatchIn(query)
                if (BuildConfig.HAS_AMAP_KEY) {
                    val attempts: List<suspend () -> ResolvedLocation?> = if (streetAddress) {
                        listOf(
                            {
                                amapGeocode(
                                    query,
                                    queryCity,
                                    configuredDistrict,
                                    miniMapAnchor,
                                    useGpsAnchor,
                                )
                            },
                            {
                                amapInputtips(
                                    query,
                                    queryCity,
                                    cityLimit = queryCity.isNotEmpty(),
                                    district = configuredDistrict,
                                    anchor = miniMapAnchor,
                                    allowGpsAnchor = useGpsAnchor,
                                )
                            },
                        )
                    } else {
                        listOf(
                            {
                                amapInputtips(
                                    query,
                                    queryCity,
                                    cityLimit = queryCity.isNotEmpty(),
                                    district = configuredDistrict,
                                    anchor = miniMapAnchor,
                                    allowGpsAnchor = useGpsAnchor,
                                )
                            },
                            {
                                amapGeocode(
                                    query,
                                    queryCity,
                                    configuredDistrict,
                                    miniMapAnchor,
                                    useGpsAnchor,
                                )
                            },
                        )
                    }
                    for (attempt in attempts) {
                        val found = attempt()
                        if (found != null &&
                            isWithinReasonableRange(found, query, effectiveCity, useGpsAnchor)
                        ) {
                            val withCity = found.withCity(found.city ?: effectiveCity)
                            // 小地图交叉校验：偏离地标锚点 >3km 的命中降级为弱候选。
                            if (miniMapAnchor != null &&
                                distanceMeters(
                                    miniMapAnchor.first,
                                    miniMapAnchor.second,
                                    withCity.latitude,
                                    withCity.longitude,
                                ) > MINI_MAP_ANCHOR_MAX_METERS
                            ) {
                                if (weakFallback == null) weakFallback = withCity
                                continue
                            }
                            return@withContext withCity
                        }
                        if (queryCity.isNotEmpty()) cityLimitedMiss = true
                    }
                }
            }
        }

        // 步骤 3.5：小地图地标 + 主地址组合重试，避免主地址单独漂移到几公里外。
        if (miniMapAnchor != null && referenceLandmarks.isNotEmpty()) {
            for (landmark in referenceLandmarks.take(2)) {
                for (candidate in candidates.take(2)) {
                    val combo = listOfNotNull(configuredDistrict, landmark, candidate)
                        .joinToString(" ")
                    val found = amapGeocode(
                        combo,
                        queryCity,
                        configuredDistrict,
                        miniMapAnchor,
                        useGpsAnchor,
                    )
                        ?.takeIf {
                            isWithinReasonableRange(it, combo, effectiveCity, useGpsAnchor)
                        }
                    if (found != null && distanceMeters(
                            miniMapAnchor.first,
                            miniMapAnchor.second,
                            found.latitude,
                            found.longitude,
                        ) <= MINI_MAP_ANCHOR_MAX_METERS
                    ) {
                        return@withContext found.withCity(found.city ?: effectiveCity)
                    }
                }
            }
        }
        if (weakFallback != null) return@withContext weakFallback

        // 步骤 4：同一城市内全部落空时，才用最宽松候选做一次全国检索（无 cityLimit）。
        // 用户显式设置了工作城市/区县且地址未声明异地时，严禁全国回退，宁可返回 null 让用户拖动地图。
        if (BuildConfig.HAS_AMAP_KEY && cityLimitedMiss && queryCity.isNotEmpty() &&
            !(strictRegion && !declaresForeign)
        ) {
            val fallbackKeyword = candidates.lastOrNull() ?: clean
            amapInputtips(
                fallbackKeyword,
                queryCity,
                cityLimit = false,
                district = configuredDistrict,
                anchor = miniMapAnchor,
                allowGpsAnchor = useGpsAnchor,
            )
                ?.takeIf { isWithinReasonableRange(it, fallbackKeyword, effectiveCity, useGpsAnchor) }
                ?.let { return@withContext it }
        }

        // 步骤 5：系统 Geocoder 兜底（仅在 AMap 完全未命中时）。
        // 同样必须过工作城市/区县与 80km/小地图校验，绝不绕过区域限制。
        // 先补工作市/区前缀再查：无前缀查询常命中外省同名地点，随后被区县校验全部过滤。
        // 地址自身已声明异地（如「广州市…」）时不再叠加本市/区前缀，避免必然失配。
        val districtClean = configuredDistrict?.trim()?.takeIf { it.isNotEmpty() }
        val cityCore = effectiveCity?.trim()?.removeSuffix("市").orEmpty()
        val adminPrefix = listOfNotNull(
            effectiveCity?.trim()?.takeIf { it.isNotBlank() },
            districtClean,
        ).joinToString("")
        for (candidate in candidates) {
            val queries = LinkedHashSet<String>()
            if (!declaresForeign && adminPrefix.isNotEmpty() &&
                (cityCore.isEmpty() || !candidate.contains(cityCore)) &&
                (districtClean == null || !candidate.contains(districtClean))
            ) {
                queries += adminPrefix + candidate
            }
            if (!declaresForeign && districtClean != null && !candidate.contains(districtClean)) {
                queries += districtClean + candidate
            }
            queries += candidate
            for (query in queries) {
                val resolved = androidGeocode(query, effectiveCity, configuredDistrict) ?: continue
                if (!isWithinReasonableRange(resolved, query, effectiveCity, useGpsAnchor)) continue
                if (miniMapAnchor != null &&
                    distanceMeters(
                        miniMapAnchor.first,
                        miniMapAnchor.second,
                        resolved.latitude,
                        resolved.longitude,
                    ) > MINI_MAP_ANCHOR_MAX_METERS
                ) {
                    if (weakFallback == null) weakFallback = resolved
                    continue
                }
                return@withContext resolved
            }
        }
        if (weakFallback != null) return@withContext weakFallback
        null
    }

    /**
     * 小地图公开参照地标 → 交叉锚点：在当前城市/区县内快速正向寻址，最多取 2 个有效点求平均。
     * 只使用公开路名/学校/广场等地标，绝不包含客户隐私。
     */
    private suspend fun resolveLandmarkAnchor(
        referenceLandmarks: List<String>,
        city: String,
        district: String?,
        limit: Int = 2,
    ): Pair<Double, Double>? {
        if (referenceLandmarks.isEmpty()) return null
        val points = mutableListOf<Pair<Double, Double>>()
        for (landmark in referenceLandmarks) {
            val clean = LocalPrivacyRedactor.sanitizeExternalDestinationName(landmark)
            if (clean == "目的地" || LocalPrivacyRedactor.shouldBlockExternalMapSearch(clean)) {
                continue
            }
            val query = if (!district.isNullOrBlank() && !clean.contains(district)) {
                district + clean
            } else {
                clean
            }
            // 高德受限（如 Key 搜索服务未授权）时回退系统 Geocoder，保证小地图交叉校验依然生效。
            val found = if (BuildConfig.HAS_AMAP_KEY) {
                amapGeocode(query, city, district)
                    ?: amapInputtips(query, city, cityLimit = city.isNotEmpty(), district = district)
            } else {
                null
            } ?: androidGeocode(
                listOfNotNull(city.takeIf { it.isNotBlank() }, district).joinToString("") + clean,
                city.takeIf { it.isNotBlank() },
                district,
            )
            if (found != null) points += found.latitude to found.longitude
            if (points.size >= limit) break
        }
        if (points.isEmpty()) return null
        return points.map { it.first }.average() to points.map { it.second }.average()
    }

    /**
     * 仅按图片小地图公开参照地标定位片区中心
     * （当主地址为未收录小巷/自建房时用于地图校验居中）。
     */
    suspend fun resolveByLandmarks(referenceLandmarks: List<String>): ResolvedLocation? =
        withContext(Dispatchers.IO) {
            if (referenceLandmarks.isEmpty()) return@withContext null
            val city = currentCity()
            val district = workDistrict
            val anchor = resolveLandmarkAnchor(
                referenceLandmarks = referenceLandmarks.take(3),
                city = city,
                district = district,
                limit = 3,
            ) ?: return@withContext null
            ResolvedLocation(
                latitude = anchor.first,
                longitude = anchor.second,
                matchedName = referenceLandmarks.firstOrNull()?.trim(),
                city = city.takeIf { it.isNotBlank() },
            )
        }

    /**
     * 统一收口逆地理编码，优先给出简洁精准的小区/AOI 名，供拖动选点与长按选点直观展示。
     * 查询半径 60m：只取针尖附近的语义，避免命中隔壁小区或街道中心。
     */
    suspend fun reverseGeocode(latitude: Double, longitude: Double): String? =
        withContext(Dispatchers.IO) {
            reverseGeocodeDetailed(latitude, longitude).primaryAddress.takeIf { it.isNotBlank() }
        }

    /**
     * 详细逆地理：主推荐地址 + 多个可选候选（街道门牌 / 最近 POI / AOI / 附近道路 / 精简完整地址）。
     * 高德查询半径 120m 且开启 `EXTENSIONS_ALL`，否则拿不到 pois/aois/roads。
     */
    suspend fun reverseGeocodeDetailed(
        latitude: Double,
        longitude: Double,
    ): ReverseGeocodeResult = withContext(Dispatchers.IO) {
        if (BuildConfig.HAS_AMAP_KEY) {
            val amap = amapReverseDetailed(latitude, longitude)
            if (amap.primaryAddress.isNotBlank()) return@withContext amap
        }
        androidReverseDetailed(latitude, longitude)
    }

    /** 专供设置页「从当前定位自动识别」：解析针尖所在 (城市, 区县)。 */
    suspend fun reverseGeocodeRegion(
        latitude: Double,
        longitude: Double,
    ): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val detailed = reverseGeocodeDetailed(latitude, longitude)
        val city = detailed.city?.trim()?.takeIf { it.isNotEmpty() }
        val district = detailed.district?.trim()?.takeIf { it.isNotEmpty() }
        if (!city.isNullOrBlank()) updateCityHint(city)
        city to district
    }

    // ---------------------------------------------------------------------------------------------
    // 高德 Inputtips：小区/大厦 POI 精准度最高；默认同城限定，多命中时选距锚点最近者。
    // ---------------------------------------------------------------------------------------------
    private suspend fun amapInputtips(
        keyword: String,
        city: String,
        cityLimit: Boolean,
        district: String? = null,
        anchor: Pair<Double, Double>? = null,
        allowGpsAnchor: Boolean = true,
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
                        val pois = tips.orEmpty()
                            .filter { tip ->
                                // 高德有 district 时严格按工作区县过滤；没有区县字段时保留，交给距离锚点择优。
                                val districtText = tip.district?.trim().orEmpty()
                                district.isNullOrBlank() || districtText.isEmpty() ||
                                    matchesWorkDistrict(
                                        districtText + " " + tip.address.orEmpty(),
                                        district,
                                    )
                            }
                            .mapNotNull { tip ->
                                val point = tip.point
                                if (point == null ||
                                    !CoordinateConverter.isInChinaMainland(
                                        point.latitude,
                                        point.longitude,
                                    )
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
                        pickNearest(pois, anchor, allowGpsAnchor)?.let {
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
        district: String? = null,
        anchor: Pair<Double, Double>? = null,
        allowGpsAnchor: Boolean = true,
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
                                    .filter { item ->
                                        val districtText = item.district?.trim().orEmpty()
                                        district.isNullOrBlank() || districtText.isEmpty() ||
                                            matchesWorkDistrict(
                                                districtText + " " +
                                                    item.formatAddress.orEmpty(),
                                                district,
                                            )
                                    }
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
                                    .let { pickNearest(it, anchor, allowGpsAnchor) }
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
    /**
     * 系统 Geocoder：拿到坐标后统一转 GCJ-02（境外原样保留）。
     * 必须按工作城市/区县校验：模拟器或异地环境下系统库常返回外市同名地点。
     *
     * [Geocoder.getFromLocationName] 是**阻塞且不可中断**的调用（内部可能走网络）。
     * 协程超时无法放弃它，必须用独立的单线程池 + `Future.get(timeout)` 做硬超时：
     * 超时后立即放弃该任务返回 null，绝不让保存链路无限等待。
     */
    private suspend fun androidGeocode(
        address: String,
        expectedCity: String?,
        expectedDistrict: String?,
    ): ResolvedLocation? = withContext(Dispatchers.IO) {
        val task = ANDROID_GEOCODE_POOL.submit<ResolvedLocation?> {
            androidGeocodeBlocking(address, expectedCity, expectedDistrict)
        }
        runCatching {
            task.get(ANDROID_GEOCODE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrElse {
            task.cancel(true)
            null
        }
    }

    private fun androidGeocodeBlocking(
        address: String,
        expectedCity: String?,
        expectedDistrict: String?,
    ): ResolvedLocation? = runCatching {
        if (!Geocoder.isPresent()) return@runCatching null
        Geocoder(appContext, Locale.CHINA)
            .getFromLocationName(address, 5)
            ?.firstOrNull { item ->
                val cityCore = expectedCity?.trim()?.removeSuffix("市")?.takeIf { it.isNotEmpty() }
                val district = expectedDistrict?.trim()?.takeIf { it.isNotEmpty() }
                val addressLine = runCatching { item.getAddressLine(0) }.getOrNull().orEmpty()
                val cityText = listOfNotNull(item.locality, item.adminArea, addressLine)
                    .joinToString(" ")
                if (cityCore != null &&
                    listOfNotNull(item.locality, item.adminArea, addressLine)
                        .any { it.trim().isNotEmpty() } &&
                    !cityText.contains(cityCore)
                ) {
                    return@firstOrNull false
                }
                if (district != null) {
                    val districtText =
                        listOfNotNull(item.subLocality, addressLine).joinToString(" ")
                    if (!matchesWorkDistrict(districtText, district)) return@firstOrNull false
                }
                true
            }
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

    private suspend fun amapReverseDetailed(
        latitude: Double,
        longitude: Double,
    ): ReverseGeocodeResult = withTimeoutOrNull(GEO_TIMEOUT_MS) {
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
                            val detailed = buildReverseResult(address)
                            if (continuation.isActive) continuation.resume(detailed)
                        }

                        override fun onGeocodeSearched(result: GeocodeResult?, code: Int) = Unit
                    },
                )
                // EXTENSIONS_ALL 才能拿到 pois / aois / roads；base 只有 formatAddress。
                client.getFromLocationAsyn(
                    RegeocodeQuery(LatLonPoint(latitude, longitude), 120f, GeocodeSearch.AMAP)
                        .apply { extensions = GeocodeSearch.EXTENSIONS_ALL },
                )
            }.onFailure {
                if (continuation.isActive) continuation.resume(emptyReverseResult())
            }
            continuation.invokeOnCancellation {
                runCatching { search?.setOnGeocodeSearchListener(null) }
            }
        }
    } ?: emptyReverseResult()

    /**
     * 从 RegeocodeAddress 收集高质量候选：
     * 街道门牌（≤80m）→ 最近有效 POI（≤100m）→ AOI（≤60m）→ 附近道路（≤60m）→ 精简完整地址。
     * 全部去重、去省市区前缀，最多 6 个，按距离优先排序；AOI 不再独占掩盖紧邻的巷/学校。
     */
    private fun buildReverseResult(address: RegeocodeAddress?): ReverseGeocodeResult {
        if (address == null) return emptyReverseResult()
        val collected = mutableListOf<String>()

        fun add(value: String?) {
            val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            val cleaned = text
                .trimStart('|', '｜', ' ', '，', ',')
                .trim()
                .takeIf { it.isNotEmpty() } ?: return
            if (collected.none { it == cleaned }) collected += cleaned.take(80)
        }

        // 1) 针尖街道 + 门牌（距离 ≤80m 排最前）
        address.streetNumber?.let { number ->
            val distance = number.distance
            if (!distance.isNaN() && distance <= 80f) {
                val combined = (number.street?.trim().orEmpty() + number.number?.trim().orEmpty())
                    .trim()
                add(combined)
            }
        }

        // 2) 最近有效 POI（≤100m，过滤停车场/公厕/ATM 等无意义点）
        address.pois.orEmpty()
            .filter { poi ->
                val title = poi.title?.trim().orEmpty()
                val type = listOfNotNull(poi.typeDes, poi.typeCode).joinToString(" ")
                title.isNotEmpty() &&
                    poi.distance in 0..POI_RADIUS_METERS &&
                    !POI_NOISE.containsMatchIn(title) && !POI_NOISE.containsMatchIn(type)
            }
            .sortedBy { it.distance }
            .forEach { add(it.title) }

        // 3) AOI（≤60m）：作为候选之一，不再独占
        address.aois.orEmpty()
            .filter { aoi -> !aoi.distance.isNaN() && aoi.distance in 0f..AOI_MAX_DISTANCE_METERS }
            .sortedBy { it.distance }
            .forEach { add(it.aoiName) }

        // 4) 附近道路（≤60m）
        address.roads.orEmpty()
            .filter { road -> !road.distance.isNaN() && road.distance in 0f..ROAD_MAX_DISTANCE_METERS }
            .sortedBy { it.distance }
            .forEach { add(it.name) }

        // 5) 精简完整地址兜底
        add(stripAdministrativePrefix(address))

        val candidates = collected.distinct().take(MAX_REVERSE_CANDIDATES)
        val primary = candidates.firstOrNull().orEmpty()
        return ReverseGeocodeResult(
            primaryAddress = primary,
            candidates = candidates,
            city = address.city?.trim()?.takeIf { it.isNotEmpty() },
            district = address.district?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private fun emptyReverseResult(): ReverseGeocodeResult = ReverseGeocodeResult("", emptyList())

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

    /**
     * 系统 Geocoder 兜底：高德返回的是 GCJ-02，必须先反算 WGS-84 再查询（否则偏几百米）。
     * 最多返回 5 条候选，做省/市/区前缀与重复路段名清洗。
     */
    private fun androidReverseDetailed(
        latitude: Double,
        longitude: Double,
    ): ReverseGeocodeResult = runCatching {
        if (!Geocoder.isPresent()) return@runCatching ReverseGeocodeResult("", emptyList())
        val (wgsLat, wgsLng) = CoordinateConverter.gcj02ToWgs84(latitude, longitude)
        val addresses = Geocoder(appContext, Locale.CHINA)
            .getFromLocation(wgsLat, wgsLng, 5)
            .orEmpty()
        val collected = mutableListOf<String>()
        var city: String? = null
        var district: String? = null
        addresses.forEachIndexed { index, item ->
            if (index == 0) {
                city = item.locality?.trim()?.takeIf { it.isNotEmpty() }
                district = item.subLocality?.trim()?.takeIf { it.isNotEmpty() }
            }
            val feature = item.featureName?.trim().orEmpty()
            val thoroughfare = item.thoroughfare?.trim().orEmpty()
            val subLocality = item.subLocality?.trim().orEmpty()
            // thoroughfare 已包含在 featureName 中时绝不重复拼接。
            val parts = buildList {
                if (subLocality.isNotEmpty()) add(subLocality)
                if (thoroughfare.isNotEmpty() && !feature.contains(thoroughfare)) {
                    add(thoroughfare)
                }
                if (feature.isNotEmpty()) add(feature)
            }.distinct()
            val combined = parts.joinToString("")
            if (combined.isNotBlank()) collected += combined.take(80)
        }
        val candidates = collected.distinct().take(MAX_REVERSE_CANDIDATES)
        ReverseGeocodeResult(
            primaryAddress = candidates.firstOrNull().orEmpty(),
            candidates = candidates,
            city = city,
            district = district,
        )
    }.getOrDefault(ReverseGeocodeResult("", emptyList()))

    /**
     * 多条有效 POI 时选距离参照锚点最近的一条。
     * 优先小地图锚点；仅当 GPS 锚点与当前工作城市同城（[allowGpsAnchor]）时才回落到本机坐标，
     * 否则取第一条——避免用户在外地出差、本机 GPS 属旧城时把结果排序到几百公里外。
     */
    private fun pickNearest(
        pois: List<Triple<String?, Double, Double>>,
        anchorOverride: Pair<Double, Double>? = null,
        allowGpsAnchor: Boolean = true,
    ): Triple<String?, Double, Double>? {
        if (pois.isEmpty()) return null
        val refLat = anchorOverride?.first ?: anchorLat.takeIf { allowGpsAnchor }
        val refLng = anchorOverride?.second ?: anchorLng.takeIf { allowGpsAnchor }
        if (refLat == null || refLng == null || pois.size == 1) return pois.first()
        return pois.minByOrNull { distanceMeters(refLat, refLng, it.second, it.third) }
            ?: pois.first()
    }

    /**
     * 跨城过滤：已知锚点时，超过 80km 的命中视为同名/市政级误匹配。
     * 豁免 1：原地址本身明确写了其他省/市名（用户就是要查异地地址）。
     * 豁免 2：[useGpsAnchor] 为 false（工作城市与本机 GPS 不同城）时完全跳过 80km 拦截，
     *         否则跨城工作会因旧 GPS 把本城合法结果全部误杀。
     */
    private fun isWithinReasonableRange(
        resolved: ResolvedLocation,
        query: String,
        effectiveCity: String?,
        useGpsAnchor: Boolean,
    ): Boolean {
        if (declaresOtherRegion(query, effectiveCity)) return true
        if (!useGpsAnchor) return true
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
        const val KEY_WORK_CITY = "work_city"
        const val KEY_WORK_DISTRICT = "work_district"
        const val KEY_ANCHOR_LAT = "anchor_lat"
        const val KEY_ANCHOR_LNG = "anchor_lng"

        const val GEO_TIMEOUT_MS = 5_000L
        const val CITY_HINT_TIMEOUT_MS = 4_000L

        /**
         * 系统 Geocoder 兜底的硬超时。它内部是阻塞网络调用，超时后线程仍可能继续跑完，
         * 但调用方会立即拿到 null 继续走保存流程，绝不让入库卡住。
         */
        const val ANDROID_GEOCODE_TIMEOUT_MS = 2_500L

        /** 系统 Geocoder 专用单线程池：阻塞调用超时后直接丢弃，避免拖住共享 IO 线程。 */
        private val ANDROID_GEOCODE_POOL: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "android-geocoder").apply { isDaemon = true }
            }

        /** 逆地理查询半径与语义阈值。 */
        const val AOI_MAX_DISTANCE_METERS = 60f
        const val ROAD_MAX_DISTANCE_METERS = 60f
        const val POI_RADIUS_METERS = 100
        const val MAX_REVERSE_CANDIDATES = 6

        /** 小地图地标锚点与主地址命中的最大可信偏差：超过 3km 视为不同片区。 */
        const val MINI_MAP_ANCHOR_MAX_METERS = 3_000.0

        /**
         * 工作城市与本机 GPS 缓存城市是否同城；决定能否用旧 GPS 坐标做 80km 过滤与距离排序。
         * 未设置工作城市时沿用原 GPS 行为；设置了但与缓存城市不同 → 视为外城，禁用 GPS 锚点。
         */
        internal fun shouldApplyGpsAnchor(workCity: String?, cachedCity: String?): Boolean {
            val work = workCity?.trim()?.removeSuffix("市")?.takeIf { it.isNotEmpty() } ?: return true
            val cached = cachedCity?.trim()?.removeSuffix("市")?.takeIf { it.isNotEmpty() }
                ?: return false
            return cached.contains(work) || work.contains(cached)
        }

        /**
         * 工作区县匹配：去末尾「区/县/市/镇」后做包含判断；workDistrict 为空时一律通过。
         */
        internal fun matchesWorkDistrict(candidateText: String?, workDistrict: String?): Boolean {
            val district = workDistrict?.trim()?.takeIf { it.isNotEmpty() } ?: return true
            val candidate = candidateText?.trim()?.takeIf { it.isNotEmpty() } ?: return false
            val districtCore = district.trimEnd('区', '县', '市', '镇').trim()
            val candidateCore = candidate.replace(ADMIN_UNIT_SUFFIX, "")
            return districtCore.isNotEmpty() && candidateCore.contains(districtCore)
        }

        /** 行政区后缀（顶层常量，避免每次调用新建 Regex）。 */
        private val ADMIN_UNIT_SUFFIX = Regex("""[区县市镇]""")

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
