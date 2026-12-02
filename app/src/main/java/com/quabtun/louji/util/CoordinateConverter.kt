package com.quabtun.louji.util

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 纯 Kotlin 坐标系工具：解决中国大陆 WGS-84 与高德 GCJ-02 之间的 300–700 米偏移。
 * 零 Android 依赖，可直接在 JVM 上单测。
 */
object CoordinateConverter {
    // Krasovsky 1940 椭球参数。
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323
    private const val PI = Math.PI

    /** 粗略判断是否在中国大陆坐标边界内；海外坐标不做偏移。 */
    fun isInChinaMainland(latitude: Double, longitude: Double): Boolean =
        latitude in 0.8293..55.8271 && longitude in 72.004..137.8347

    /** WGS-84 → GCJ-02；境外或无效经纬度原样返回。 */
    fun wgs84ToGcj02(latitude: Double, longitude: Double): Pair<Double, Double> {
        if (latitude.isNaN() || longitude.isNaN() ||
            !isInChinaMainland(latitude, longitude)
        ) {
            return latitude to longitude
        }
        var dLat = transformLat(longitude - 105.0, latitude - 35.0)
        var dLng = transformLng(longitude - 105.0, latitude - 35.0)
        val radLat = latitude / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return (latitude + dLat) to (longitude + dLng)
    }

    /**
     * 生成有序候选查询列表（去重）：
     * 1) 原清洗地址；2) 剥离末尾楼栋/单元/号楼/幢/座/梯/层后缀后的小区主名。
     * 解决高德精确地理编码对「具体栋号/单元号」解析失败或漂移到街道中心的问题。
     */
    fun normalizeAddressQueryCandidates(rawAddress: String): List<String> {
        val clean = rawAddress.trim()
        if (clean.isEmpty()) return emptyList()
        val result = linkedSetOf<String>()
        result += clean
        val stripped = BUILDING_SUFFIX.replace(clean, "")
            .trim()
            .trimEnd('，', ',', '、', '-', '·', ' ')
        if (stripped.isNotEmpty() && stripped != clean) result += stripped
        return result.toList()
    }

    private val BUILDING_SUFFIX = Regex(
        """\s*[0-9B-]+\s*(?:栋|号楼|幢|座|单元|梯|层|号)\S*$""",
    )

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y +
            0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y +
            0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
