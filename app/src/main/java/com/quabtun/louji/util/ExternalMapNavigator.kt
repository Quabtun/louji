package com.quabtun.louji.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.quabtun.louji.data.ai.LocalPrivacyRedactor
import java.net.URLEncoder
import java.util.Locale

/**
 * Builds and launches external navigation URIs. All URI builders are pure so they can be unit
 * tested on the JVM; only [openNavigation] touches Android.
 *
 * Priority: AMap -> Baidu -> generic geo: intent.
 */
object ExternalMapNavigator {
    private const val AMAP_SOURCE = "louji"
    private const val BAIDU_SOURCE = "com.quabtun.louji"

    fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0

    /** 31.2304 -> "31.230400"; locale-independent so the URI never contains a comma decimal. */
    fun formatCoordinate(value: Double): String = String.format(Locale.US, "%.6f", value)

    fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun amapUri(latitude: Double, longitude: Double, name: String?): String {
        val destination = LocalPrivacyRedactor.sanitizeExternalDestinationName(name)
        return "amapuri://route/plan/?dlat=${formatCoordinate(latitude)}" +
            "&dlon=${formatCoordinate(longitude)}" +
            "&dname=${encode(destination)}" +
            "&dev=0&t=0&sourceApplication=$AMAP_SOURCE"
    }

    fun baiduUri(latitude: Double, longitude: Double, name: String?): String {
        val destination = LocalPrivacyRedactor.sanitizeExternalDestinationName(name)
        val lat = formatCoordinate(latitude)
        val lng = formatCoordinate(longitude)
        return "baidumap://map/direction?destination=${encode(destination)}%7C$lat,$lng" +
            "&coord_type=gcj02&mode=driving&src=$BAIDU_SOURCE"
    }

    fun geoUri(latitude: Double, longitude: Double, name: String?): String {
        val destination = LocalPrivacyRedactor.sanitizeExternalDestinationName(name)
        val lat = formatCoordinate(latitude)
        val lng = formatCoordinate(longitude)
        return "geo:$lat,$lng?q=$lat,$lng(${encode(destination)})"
    }

    /** Candidate URIs in launch order; empty when the coordinate is invalid. */
    fun candidates(latitude: Double, longitude: Double, name: String?): List<String> {
        if (!isValidCoordinate(latitude, longitude)) return emptyList()
        return listOf(
            amapUri(latitude, longitude, name),
            baiduUri(latitude, longitude, name),
            geoUri(latitude, longitude, name),
        )
    }

    /**
     * Tries each candidate URI until one starts successfully. Returns false (never throws) when
     * no navigation app is installed or all launches fail.
     */
    fun openNavigation(context: Context, latitude: Double, longitude: Double, name: String?): Boolean {
        candidates(latitude, longitude, name).forEach { uri ->
            val launched = runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }
}
