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

    /** GCJ-02 → WGS-84；用 3 次迭代逼近，精度 < 0.5 米（系统 Geocoder 只接受 WGS-84）。 */
    fun gcj02ToWgs84(latitude: Double, longitude: Double): Pair<Double, Double> {
        if (latitude.isNaN() || longitude.isNaN() ||
            !isInChinaMainland(latitude, longitude)
        ) {
            return latitude to longitude
        }
        var wgsLat = latitude
        var wgsLng = longitude
        repeat(3) {
            val (gLat, gLng) = wgs84ToGcj02(wgsLat, wgsLng)
            wgsLat += latitude - gLat
            wgsLng += longitude - gLng
        }
        return wgsLat to wgsLng
    }

    /**
     * 生成有序候选查询列表（去重、保序）：
     * 1) 括号平整版（`清风巷（43号一单元）` → `清风巷 43号一单元`），空括号直接丢弃；
     * 2) 重叠前缀去重：`清风雅居 清风雅居3栋2单元` → `清风雅居3栋2单元`（保留更完整的一段）；
     * 3) 逐级剥离末尾单元/梯/层 → 栋/号楼/幢/座/号院 → 纯门牌号（支持阿拉伯与中文数字），
     *    例如 `清风巷 43号一单元` → `清风巷 43号` → `清风巷`；
     * 4) 多段地址（`南山社区 广场街30号二单元`）额外追加每个独立段及其去门牌版，
     *    提高高德 / 系统 Geocoder 的命中率。
     *
     * 高德对带具体单元/门牌的地址容易解析失败或漂移到街道中心，逐级回退能稳定命中同城小区。
     */
    fun normalizeAddressQueryCandidates(rawAddress: String): List<String> {
        val clean = rawAddress.trim()
        if (clean.isEmpty()) return emptyList()
        val flattened = flattenBrackets(clean)
        if (flattened.isEmpty()) return emptyList()
        val primary = collapseOverlappingPrefixes(flattened)

        val result = linkedSetOf<String>()
        // 1) 主链：整串逐级剥离。
        appendStripChain(result, primary)
        // 2) 多段地址：仅展开「本身是地名主体」的独立段（含社区/路/街等），
        //    避免把「43号一单元」「三号楼」这类纯门牌段当成独立查询拉偏。
        val segments = primary.split(SEGMENT_SEPARATOR)
            .map { it.trim() }
            .filter { it.length >= 2 }
        if (segments.size >= 2) {
            segments.filter { SEGMENT_BODY_HINT.containsMatchIn(it) }
                .forEach { segment -> appendStripChain(result, segment) }
        }
        return result.toList()
    }

    /** 独立段必须含明确地名主体词才单独成候选，纯门牌/单元段不展开。 */
    private val SEGMENT_BODY_HINT = Regex(
        "路|街|道|巷|弄|小区|花园|公寓|大厦|广场|园|村|城|苑|社区|居|里|府|庭|院|镇",
    )

    /** 把 "A A+B" 这类重复前缀压成更完整的 "A+B"，避免查询串里同一地名出现两次。 */
    private fun collapseOverlappingPrefixes(value: String): String {
        val segments = value.split(SEGMENT_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.size < 2) return value
        val collapsed = mutableListOf<String>()
        segments.forEach { segment ->
            val previous = collapsed.lastOrNull()
            when {
                previous == null -> collapsed += segment
                // 后一段以整段前缀开头（清水雅居 → 清风雅居3栋2单元）：替换为更完整的一段。
                segment.startsWith(previous) -> {
                    collapsed[collapsed.lastIndex] = segment
                }
                // 前一段是后一段的前缀，后一段更短则忽略后一段。
                previous.startsWith(segment) -> Unit
                else -> collapsed += segment
            }
        }
        return collapsed.joinToString(" ")
    }

    /** 逐级剥离并把每一级加入候选集（去重保序）。 */
    private fun appendStripChain(result: MutableSet<String>, start: String) {
        var current = start
        var steps = 0
        while (steps++ < MAX_STRIP_STEPS) {
            if (current.length < 2) break
            result += current
            val next = stripTrailingComponent(current)
            if (next == current) break
            current = next
        }
    }

    /** 全角/半角括号统一压成空格，顺带去掉残留空括号与多余空白。 */
    private fun flattenBrackets(value: String): String = value
        .replace(BRACKETS_AND_SEPARATORS, " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .trim('，', ',', '、', '-', '·', '；', ';')

    private fun stripTrailingComponent(value: String): String {
        for (regex in STRIP_SUFFIXES) {
            val stripped = regex.replace(value, "")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trimEnd('，', ',', '、', '-', '·', ' ')
            if (stripped.length >= 2 && stripped != value) return stripped
        }
        return value
    }

    private val SEGMENT_SEPARATOR = Regex("""\s+""")

    private val BRACKETS_AND_SEPARATORS = Regex("""[（）()\[\]【】]""")

    /** 阿拉伯数字 + 中文数字 + 甲乙丙丁 + 单元字母（B座 / A栋）。 */
    private const val NUMERAL = """[0-9０-９一二三四五六七八九十甲乙丙丁A-Za-z]"""

    private val STRIP_SUFFIXES = listOf(
        // 单元 / 梯 / 层（「1单元4层」先剥「4层」，再剥「1单元」）
        Regex("""\s*$NUMERAL{1,4}\s*(?:单元|梯|层)$"""),
        // 楼栋 / 号院 / 门牌号
        Regex("""\s*$NUMERAL{1,4}\s*(?:号楼|号院|栋|幢|座|院|号)$"""),
        // 裸门牌号（「清风巷 43」）
        Regex("""\s*$NUMERAL{1,4}$"""),
    )

    private const val MAX_STRIP_STEPS = 6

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
