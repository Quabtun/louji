package com.quabtun.louji.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.amap.api.location.AMapLocation
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.quabtun.louji.BuildConfig
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object LocationHelper {
    sealed interface Result {
        data class Success(
            val place: String,
            val latitude: Double,
            val longitude: Double,
            val city: String? = null,
        ) : Result

        /** Coordinates are known but the device has no usable geocoder (common without GMS). */
        data class CoordinatesOnly(
            val label: String,
            val latitude: Double,
            val longitude: Double,
        ) : Result

        data object PermissionMissing : Result
        data object LocationDisabled : Result
        data object Timeout : Result
        data class Failed(val message: String? = null) : Result
    }

    fun hasPermission(context: Context): Boolean =
        hasFinePermission(context) || hasCoarsePermission(context)

    suspend fun currentPlace(context: Context): Result = withContext(Dispatchers.IO) {
        try {
            currentPlaceInternal(context)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Result.Failed(error.message)
        }
    }

    private suspend fun currentPlaceInternal(context: Context): Result {
        if (!hasPermission(context)) return Result.PermissionMissing

        // 高德优先：3.5s 内连续采样，挑精度最好的一帧（优于系统基站/网络定位）。
        val amapFix = amapCurrentPlace(context)
        // 只要高德给出有效坐标就直接使用；即使没有 POI 名称也绝不回退到过期的系统定位，
        // 否则会出现「高德已精准、界面却跳到几百米外基站位置」的错位。
        if (amapFix != null) return amapFix.toResult()

        val manager = context.getSystemService(LocationManager::class.java)
            ?: return Result.Failed("设备没有定位服务")

        val fine = hasFinePermission(context)
        // GPS 优先、网络兜底：GPS 精度通常 5–20m，网络基站定位常常漂到几百米外。
        val allowedProviders = buildList {
            if (fine && isProviderEnabled(manager, LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (isProviderEnabled(manager, LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
        }
        if (allowedProviders.isEmpty()) return Result.LocationDisabled

        val recentLastKnown = lastKnownLocation(
            manager,
            allowedProviders,
            maxAgeMs = RECENT_LAST_KNOWN_MS,
        )
        if (recentLastKnown != null) {
            return resolvePlace(context, recentLastKnown)
        }

        var location: Location? = null
        for (provider in allowedProviders) {
            val candidate = requestCurrentLocation(
                context = context,
                manager = manager,
                provider = provider,
                timeoutMs = if (provider == LocationManager.GPS_PROVIDER) {
                    GPS_TIMEOUT_MS
                } else {
                    NETWORK_TIMEOUT_MS
                },
            )
            if (candidate != null && candidate.isAccurateEnough()) {
                location = candidate
                break
            }
        }
        if (location == null) {
            location = lastKnownLocation(
                manager,
                allowedProviders,
                maxAgeMs = FALLBACK_LAST_KNOWN_MS,
            )
        }
        if (location == null) {
            return if (allowedProviders.isEmpty()) Result.LocationDisabled else Result.Timeout
        }
        return resolvePlace(context, location)
    }

    private data class AmapFix(
        val place: String?,
        val latitude: Double,
        val longitude: Double,
        val city: String? = null,
        val accuracy: Float = Float.MAX_VALUE,
    ) {
        fun toResult(): Result = place?.let {
            Result.Success(it, latitude, longitude, city)
        } ?: Result.CoordinatesOnly(
            label = coordinateLabel(latitude, longitude),
            latitude = latitude,
            longitude = longitude,
        )
    }

    /**
     * 采集高德最佳定位帧：连续定位（间隔 1s），最多约 3.5s。3.5s 内出现 45m 内的高精度帧
     * 立即返回；否则返回窗口内精度最好的一帧。无效帧（errorCode≠0、(0,0)、境外、精度>150m）
     * 直接丢弃。AMap 的 listener 依赖 looper，客户端固定在主线程创建与销毁。
     */
    private suspend fun amapCurrentPlace(context: Context): AmapFix? {
        if (!BuildConfig.HAS_AMAP_KEY) return null
        var client: AMapLocationClient? = null
        val best = AtomicReference<AmapFix?>(null)
        return try {
            val early = withContext(Dispatchers.Main) {
                withTimeoutOrNull(AMAP_TIMEOUT_MS) {
                    suspendCancellableCoroutine { continuation ->
                        fun offer(location: AMapLocation?) {
                            val fix = location?.toAmapFix() ?: return
                            // 保留窗口内精度最好的一帧（CAS 自旋，避免依赖 API 24 的 accumulateAndGet）。
                            var current = best.get()
                            while (current == null || fix.accuracy < current.accuracy) {
                                if (best.compareAndSet(current, fix)) break
                                current = best.get()
                            }
                            if (continuation.isActive &&
                                fix.accuracy in MIN_GOOD_ACCURACY..MAX_GOOD_ACCURACY
                            ) {
                                continuation.resume(fix)
                            }
                        }
                        runCatching {
                            AMapLocationClient.updatePrivacyShow(context, true, true)
                            AMapLocationClient.updatePrivacyAgree(context, true)
                            val locationClient = AMapLocationClient(context)
                            client = locationClient
                            val option = AMapLocationClientOption().apply {
                                setLocationMode(
                                    AMapLocationClientOption.AMapLocationMode.Hight_Accuracy,
                                )
                                setOnceLocation(false)
                                setOnceLocationLatest(false)
                                setInterval(AMAP_SAMPLE_INTERVAL_MS)
                                setNeedAddress(true)
                                setHttpTimeOut(AMAP_HTTP_TIMEOUT_MS)
                                // 禁止返回上次送单的陈旧缓存位置，避免把历史 GPS 误当当前位置。
                                isLocationCacheEnable = false
                                // 开启传感器提升朝向与定位精度。
                                isSensorEnable = true
                                // GPS 优先，但最多等 2s，室内无星时让网络帧也能在窗口内返回。
                                setGpsFirst(true)
                                setGpsFirstTimeout(AMAP_GPS_FIRST_TIMEOUT_MS)
                            }
                            locationClient.setLocationOption(option)
                            locationClient.setLocationListener { location ->
                                if (location != null && location.errorCode == 0) {
                                    offer(location)
                                }
                            }
                            locationClient.startLocation()
                        }.onFailure {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                }
            }
            // 超时未命中 45m 内高精度帧时，退回窗口内精度最好的一帧；没有有效帧则为 null。
            early ?: best.get()
        } finally {
            // Destroy off the cancelled/IO caller, but always on the client's main looper.
            val created = client
            if (created != null) {
                withContext(NonCancellable + Dispatchers.Main) {
                    runCatching {
                        created.stopLocation()
                        created.onDestroy()
                    }
                }
            }
        }
    }

    /** 无效/漂移帧判定：拒收 (0,0)、境外坐标与精度差于 150m 的帧。 */
    private fun AMapLocation.toAmapFix(): AmapFix? {
        if (latitude == 0.0 && longitude == 0.0) return null
        if (!CoordinateConverter.isInChinaMainland(latitude, longitude)) return null
        val rawAccuracy = accuracy
        if (rawAccuracy.isNaN() || rawAccuracy > MAX_ACCEPTED_ACCURACY) return null
        // 0/负值代表系统没给出精度：按最差可信值参与择优，但不允许它提前结束采样。
        val accuracy = if (rawAccuracy <= 0f) MAX_ACCEPTED_ACCURACY else rawAccuracy
        return AmapFix(
            place = amapPlaceName(this),
            latitude = latitude,
            longitude = longitude,
            city = city?.trim()?.takeIf { it.isNotEmpty() },
            accuracy = accuracy,
        )
    }

    /** 精度差于 150m 的系统定位一律视为基站漂移，不进入地址解析。 */
    private fun Location.isAccurateEnough(): Boolean {
        if (latitude == 0.0 && longitude == 0.0) return false
        if (!CoordinateConverter.isInChinaMainland(latitude, longitude)) return false
        val accuracy = accuracy
        return !accuracy.isNaN() && accuracy <= MAX_ACCEPTED_ACCURACY
    }

    private fun amapPlaceName(location: AMapLocation): String? = sequenceOf(
        location.poiName,
        location.aoiName,
        listOfNotNull(location.district, location.street, location.streetNum)
            .joinToString(""),
        location.address,
    )
        .mapNotNull { it?.trim() }
        .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        .map { it.take(60) }
        .firstOrNull()

    private fun coordinateLabel(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.5f, %.5f", latitude, longitude)

    private fun hasFinePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasCoarsePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun isProviderEnabled(manager: LocationManager, provider: String): Boolean =
        runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)

    /**
     * 近期缓存定位择优：只在 [maxAgeMs] 窗口内、精度不差于 150m 的缓存中挑 `accuracy` 最小的一条，
     * 而不是简单取时间最新——时间最新的那条往往恰是几百米误差的基站/网络缓存。
     */
    @SuppressLint("MissingPermission")
    private fun lastKnownLocation(
        manager: LocationManager,
        providers: List<String>,
        maxAgeMs: Long,
    ): Location? {
        val now = System.currentTimeMillis()
        return providers.mapNotNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }
            .filter { now - it.time <= maxAgeMs }
            .filter { it.isAccurateEnough() }
            .minByOrNull { it.accuracy }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestCurrentLocation(
        context: Context,
        manager: LocationManager,
        provider: String,
        timeoutMs: Long,
    ): Location? = withTimeoutOrNull(timeoutMs) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getCurrentLocation(context, manager, provider)
        } else {
            requestSingleUpdate(manager, provider)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    @SuppressLint("MissingPermission")
    private suspend fun getCurrentLocation(
        context: Context,
        manager: LocationManager,
        provider: String,
    ): Location? = suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        try {
            manager.getCurrentLocation(
                provider,
                signal,
                ContextCompat.getMainExecutor(context),
            ) { location ->
                if (continuation.isActive) continuation.resume(location)
            }
        } catch (_: Throwable) {
            if (continuation.isActive) continuation.resume(null)
        }
        continuation.invokeOnCancellation { signal.cancel() }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    @SuppressLint("MissingPermission")
    private suspend fun requestSingleUpdate(
        manager: LocationManager,
        provider: String,
    ): Location? = suspendCancellableCoroutine { continuation ->
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (continuation.isActive) continuation.resume(location)
            }

            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

            override fun onProviderEnabled(provider: String) = Unit

            override fun onProviderDisabled(provider: String) = Unit
        }
        try {
            manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        } catch (_: Throwable) {
            if (continuation.isActive) continuation.resume(null)
        }
        continuation.invokeOnCancellation { manager.removeUpdates(listener) }
    }

    @Suppress("DEPRECATION")
    private fun resolvePlace(context: Context, location: Location): Result {
        // 系统 LocationManager 给出的是 WGS-84，统一转为 GCJ-02 后再入库，保证与高德地图一致。
        val gcj = CoordinateConverter.wgs84ToGcj02(location.latitude, location.longitude)
        val address = runCatching {
            if (!Geocoder.isPresent()) return@runCatching null
            Geocoder(context, Locale.CHINA)
                .getFromLocation(location.latitude, location.longitude, 1)
                ?.firstOrNull()
        }.getOrNull()
        val name = address?.let { item ->
            listOfNotNull(item.subLocality, item.thoroughfare, item.featureName)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("")
                .takeIf { it.isNotBlank() }
        }
        if (name != null) {
            val city = address.locality?.trim()?.takeIf { it.isNotEmpty() }
            return Result.Success(name.take(60), gcj.first, gcj.second, city)
        }
        // Never put raw coordinates into the building-name field: it would pollute the library.
        val label = coordinateLabel(gcj.first, gcj.second)
        return Result.CoordinatesOnly(label, gcj.first, gcj.second)
    }

    private const val RECENT_LAST_KNOWN_MS = 2 * 60 * 1000L
    private const val FALLBACK_LAST_KNOWN_MS = 10 * 60 * 1000L
    private const val NETWORK_TIMEOUT_MS = 6_000L
    private const val GPS_TIMEOUT_MS = 8_000L

    /** 高德连续采样窗口：最多约 3.5s，间隔 1s。 */
    private const val AMAP_TIMEOUT_MS = 3_500L
    private const val AMAP_SAMPLE_INTERVAL_MS = 1_000L
    private const val AMAP_HTTP_TIMEOUT_MS = 3_000L
    private const val AMAP_GPS_FIRST_TIMEOUT_MS = 2_000L

    /** 0.1–45m 视为高精度帧，可提前结束采样；>150m 视为基站漂移直接丢弃。 */
    private const val MIN_GOOD_ACCURACY = 0.1f
    private const val MAX_GOOD_ACCURACY = 45f
    private const val MAX_ACCEPTED_ACCURACY = 150f
}
