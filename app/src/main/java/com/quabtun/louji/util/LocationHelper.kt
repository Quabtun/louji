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

        // AMap first: it resolves POI/AOI names (e.g. "阳光花园 3 栋") that the platform
        // geocoder often cannot, especially on devices without Google services.
        val amapFix = amapCurrentPlace(context)
        amapFix?.place?.let { place ->
            return Result.Success(place, amapFix.latitude, amapFix.longitude, amapFix.city)
        }

        val manager = context.getSystemService(LocationManager::class.java)
            ?: return amapFix?.toCoordinatesOnly() ?: Result.Failed("设备没有定位服务")

        val fine = hasFinePermission(context)
        val allowedProviders = buildList {
            if (isProviderEnabled(manager, LocationManager.NETWORK_PROVIDER)) {
                add(LocationManager.NETWORK_PROVIDER)
            }
            if (fine && isProviderEnabled(manager, LocationManager.GPS_PROVIDER)) {
                add(LocationManager.GPS_PROVIDER)
            }
            if (isProviderEnabled(manager, LocationManager.PASSIVE_PROVIDER)) {
                add(LocationManager.PASSIVE_PROVIDER)
            }
        }
        if (allowedProviders.isEmpty()) {
            return amapFix?.toCoordinatesOnly() ?: Result.LocationDisabled
        }

        val recentLastKnown = lastKnownLocation(manager, allowedProviders)
            ?.takeIf { System.currentTimeMillis() - it.time <= RECENT_LAST_KNOWN_MS }
        if (recentLastKnown != null) {
            return resolvePlace(context, recentLastKnown)
        }

        // Active requests are intentionally ordered network -> GPS: a quick network fix is
        // usually enough for a building name, and GPS gets a longer window when available.
        val activeProviders = allowedProviders.filter { it != LocationManager.PASSIVE_PROVIDER }
        var location: Location? = null
        for (provider in activeProviders) {
            location = requestCurrentLocation(
                context = context,
                manager = manager,
                provider = provider,
                timeoutMs = if (provider == LocationManager.NETWORK_PROVIDER) {
                    NETWORK_TIMEOUT_MS
                } else {
                    GPS_TIMEOUT_MS
                },
            )
            if (location != null) break
        }
        if (location == null) {
            location = lastKnownLocation(manager, allowedProviders)
                ?.takeIf { System.currentTimeMillis() - it.time <= FALLBACK_LAST_KNOWN_MS }
        }
        if (location == null) {
            return when {
                amapFix != null -> amapFix.toCoordinatesOnly()
                activeProviders.isEmpty() -> Result.LocationDisabled
                else -> Result.Timeout
            }
        }
        return resolvePlace(context, location)
    }

    private data class AmapFix(
        val place: String?,
        val latitude: Double,
        val longitude: Double,
        val city: String? = null,
    ) {
        fun toCoordinatesOnly(): Result = Result.CoordinatesOnly(
            label = coordinateLabel(latitude, longitude),
            latitude = latitude,
            longitude = longitude,
        )
    }

    /**
     * One AMap fix with address. AMap's listener needs a looper thread, so the client lives on
     * the main dispatcher; the surrounding caller is on IO and resumes when the fix arrives.
     */
    private suspend fun amapCurrentPlace(context: Context): AmapFix? {
        if (!BuildConfig.HAS_AMAP_KEY) return null
        var client: AMapLocationClient? = null
        return try {
            withContext(Dispatchers.Main) {
                withTimeoutOrNull(AMAP_TIMEOUT_MS) {
                    suspendCancellableCoroutine { continuation ->
                        runCatching {
                            AMapLocationClient.updatePrivacyShow(context, true, true)
                            AMapLocationClient.updatePrivacyAgree(context, true)
                            val locationClient = AMapLocationClient(context)
                            client = locationClient
                            val option = AMapLocationClientOption().apply {
                                setLocationMode(
                                    AMapLocationClientOption.AMapLocationMode.Hight_Accuracy,
                                )
                                setOnceLocation(true)
                                setOnceLocationLatest(true)
                                setNeedAddress(true)
                                setHttpTimeOut(AMAP_TIMEOUT_MS)
                                // 禁止返回上次送单的陈旧缓存位置，避免把历史 GPS 误当当前位置。
                                isLocationCacheEnable = false
                                // 开启传感器提升朝向与定位精度。
                                isSensorEnable = true
                            }
                            locationClient.setLocationOption(option)
                            locationClient.setLocationListener { location ->
                                val fix = if (location != null && location.errorCode == 0) {
                                    AmapFix(
                                        place = amapPlaceName(location),
                                        latitude = location.latitude,
                                        longitude = location.longitude,
                                        city = location.city?.trim()
                                            ?.takeIf { it.isNotEmpty() },
                                    )
                                } else {
                                    null
                                }
                                if (continuation.isActive) continuation.resume(fix)
                            }
                            locationClient.startLocation()
                        }.onFailure {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                }
            }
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

    @SuppressLint("MissingPermission")
    private fun lastKnownLocation(
        manager: LocationManager,
        providers: List<String>,
    ): Location? = providers.mapNotNull { provider ->
        runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
    }.maxByOrNull { it.time }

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
    private const val AMAP_TIMEOUT_MS = 8_000L
}
