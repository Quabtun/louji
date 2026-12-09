package com.quabtun.louji.util

import com.quabtun.louji.data.OcrLineBox
import com.quabtun.louji.data.OcrResult

/**
 * 本地 ML Kit 空间坐标布局分析（纯 Kotlin，零 Android 依赖）。
 *
 * 把 OCR 行框按几何位置分层：
 * 1) 上半屏小地图 → 提取公开地理参照地标（路/街/巷/学校/广场/小区等，绝不含客户隐私）；
 * 2) 中部订单卡 → 剔除左栏独立距离列，标注「大字主地址」与「疑似商家·非顾客地址」。
 *
 * 输出的 [StructuredOrderLayout.structuredPromptText] 会先经过本地脱敏再送云端，
 * 让纯文本大模型也能理解截图视觉层级与小地图周边环境。
 */
data class StructuredOrderLayout(
    /** 供大模型阅读的空间结构化文本（小地图参照 + 标注字号/分栏的订单核心区）。 */
    val structuredPromptText: String,
    /** 从截图上半屏小地图提取的公开地理参照名（路/街/巷/小学/中学/广场/小区等，最多 5 条）。 */
    val miniMapLandmarks: List<String>,
    /** 纯净核心区文本（供本地正则解析）。 */
    val coreText: String,
)

object OcrLayoutAnalyzer {

    private const val MAX_LANDMARKS = 5
    private const val MIN_MAP_TOP_RATIO = 0.06
    private const val DEFAULT_ORDER_TOP_RATIO = 0.35

    private val ORDER_HEAD_ANCHOR = Regex(
        "剩余\\s*\\d+\\s*分钟|预计.*送达|\\d{1,2}:\\d{2}\\s*前送达" +
            "|(?:^|\\s)#\\d{1,4}(?:\\s|$)|建议优先面对面交付|携手打造更省心" +
            "|送货地址|收货地址|配送地址|顾客地址|尾\\s*号",
    )

    private val BOTTOM_ANCHOR = Regex(
        "^(?:货品|商品|商品清单|实付|小计|优惠|打包费|配送费" +
            "|未联系|遇到问题|拍照送达|我已送达|确认送达|已送达)",
    )

    /** 公开地理参照词（小地图地标只保留这些特征词的行）。 */
    private val GEO_HINT = Regex(
        "路|街|道|巷|弄|小学|中学|学校|医院|广场|公园|中心|大厦|小区|花园|园|村|站|市场",
    )

    /** 纯地图碎片 / 状态栏 / 距离 / 单字图标，不能作为小地图地标。 */
    private val NOISE_LINE = Regex(
        "^(?:\\d+\\s*(?:栋|号楼|座|单元|层|楼)|\\d+单元\\d+层|(?:[东南西北]{1,2})?门" +
            "|\\d{1,2}:\\d{2}|\\d{1,3}%|\\d{1,4}(?:\\.\\d+)?|m|M|km|KM|米|公里" +
            "|送|取|店|起|终|骑行|步行|反馈|导航)$",
    )

    private val STATUS_HINT = Regex("(?i)KB/S|MB/S|B/S|[45]G")
    private val LEFT_DISTANCE_ONLY = Regex("""^(?:\d{1,4}(?:\.\d+)?|m|M|km|KM|米|公里)$""")
    private val MERCHANT_SUFFIX = Regex(
        "(?:店|餐厅|饭店|饭庄|茶饮|奶茶|咖啡|蛋糕|糕点|烘焙|甜品|烧烤|火锅" +
            "|面馆|粉馆|饺子馆|超市|便利店|药房|药店|水果店|鲜花店|零食铺" +
            "|炸鸡|汉堡|披萨|小厨|粥铺)\\s*$",
    )

    fun analyze(ocr: OcrResult): StructuredOrderLayout {
        val fallback = OrderScreenshotCleaner.clean(ocr.rawText)
        val boxes = ocr.boxes
        if (boxes.isEmpty() || ocr.imageHeight <= 0) {
            return StructuredOrderLayout(
                structuredPromptText = "[订单核心卡片]\n" + fallback.coreText,
                miniMapLandmarks = emptyList(),
                coreText = fallback.coreText,
            )
        }

        val imageHeight = ocr.imageHeight
        val imageWidth = ocr.imageWidth
        val orderTop = resolveOrderTop(boxes, imageHeight)

        // 1) 上半屏小地图：公开地理参照
        val miniMapBoxes = boxes.filter { box ->
            box.top > imageHeight * MIN_MAP_TOP_RATIO && box.bottom <= orderTop
        }
        val landmarks = extractLandmarks(miniMapBoxes)

        // 2) 中部订单核心区
        val orderBottom = resolveOrderBottom(boxes, orderTop, imageHeight)
        val coreBoxes = boxes.filter { box ->
            box.centerY in orderTop..orderBottom && box.top <= orderBottom
        }
        val rows = groupRows(coreBoxes)
            .map { row -> row.filterNot { box -> isLeftDistanceBox(row, box, imageWidth) } }
            .filter { it.isNotEmpty() }

        val usableRows = rows.filter { row ->
            val text = row.joinToString(" ") { it.text }.trim()
            text.isNotEmpty() && !NOISE_LINE.matches(text) && !isStatusText(text)
        }
        val medianHeight = medianOf(usableRows.flatten().map { it.height })

        val taggedLines = mutableListOf<String>()
        val coreLines = mutableListOf<String>()
        usableRows.forEach { row ->
            val text = row.sortedBy { it.left }
                .map { it.text.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
            if (text.isEmpty()) return@forEach
            coreLines += text
            val maxHeight = row.maxOfOrNull { it.height } ?: 0
            val prefix = buildString {
                if (medianHeight > 0 && maxHeight >= medianHeight * 1.25) {
                    append("[大字主地址] ")
                }
                if (MERCHANT_SUFFIX.containsMatchIn(text)) {
                    append("[疑似商家·非顾客地址] ")
                }
            }
            taggedLines += prefix + text
        }

        val structured = buildString {
            if (landmarks.isNotEmpty()) {
                append("[小地图周边参照]\n")
                landmarks.forEach { append("- ").append(it).append('\n') }
                append('\n')
            }
            append("[订单核心卡片]\n")
            append(taggedLines.joinToString("\n"))
        }.trim()

        return StructuredOrderLayout(
            structuredPromptText = structured,
            miniMapLandmarks = landmarks,
            coreText = coreLines.joinToString("\n").ifBlank { fallback.coreText },
        )
    }

    private fun resolveOrderTop(boxes: List<OcrLineBox>, imageHeight: Int): Int {
        val anchor = boxes
            .filter { ORDER_HEAD_ANCHOR.containsMatchIn(it.text) }
            .minByOrNull { it.top }
        // 从锚点行下方开始算核心区，避免把「剩余 24分钟」本身当成订单地址。
        return anchor?.bottom ?: (imageHeight * DEFAULT_ORDER_TOP_RATIO).toInt()
    }

    private fun resolveOrderBottom(
        boxes: List<OcrLineBox>,
        orderTop: Int,
        imageHeight: Int,
    ): Int {
        val anchor = boxes
            .filter { it.top > orderTop && BOTTOM_ANCHOR.containsMatchIn(it.text.trim()) }
            .minByOrNull { it.top }
        return anchor?.top ?: imageHeight
    }

    /** 左栏独立距离框：靠左、窄、纯距离数字且与右侧主文本有间距。 */
    private fun isLeftDistanceBox(
        row: List<OcrLineBox>,
        box: OcrLineBox,
        imageWidth: Int,
    ): Boolean {
        if (row.size < 2 || imageWidth <= 0) return false
        val sorted = row.sortedBy { it.left }
        if (sorted.first() !== box) return false
        val next = sorted[1]
        val narrow = box.left < imageWidth * 0.16f &&
            (box.right - box.left) < imageWidth * 0.18f
        val gap = next.left - box.right >= box.height * 0.6f
        return narrow && gap && LEFT_DISTANCE_ONLY.matches(box.text.trim())
    }

    private fun extractLandmarks(boxes: List<OcrLineBox>): List<String> {
        val result = linkedSetOf<String>()
        boxes.sortedWith(compareBy({ it.centerY }, { it.left })).forEach { box ->
            val text = box.text
                .trim()
                .trimStart('|', '｜', ' ')
                .trim()
            if (text.length !in 2..16) return@forEach
            if (NOISE_LINE.matches(text) || isStatusText(text)) return@forEach
            if (!GEO_HINT.containsMatchIn(text)) return@forEach
            result += text
        }
        return result.take(MAX_LANDMARKS)
    }

    private fun isStatusText(text: String): Boolean =
        STATUS_HINT.containsMatchIn(text) && text.length <= 20

    private fun groupRows(boxes: List<OcrLineBox>): List<List<OcrLineBox>> {
        if (boxes.isEmpty()) return emptyList()
        val sorted = boxes.sortedWith(compareBy({ it.centerY }, { it.left }))
        val rows = mutableListOf<MutableList<OcrLineBox>>()
        sorted.forEach { box ->
            val row = rows.lastOrNull()
            val tolerance = if (row == null) {
                0
            } else {
                (row.map { it.height }.average() * 0.55).toInt().coerceAtLeast(4)
            }
            val sameRow = row != null &&
                kotlin.math.abs(row.map { it.centerY }.average().toInt() - box.centerY) <= tolerance
            if (sameRow) row!!.add(box) else rows += mutableListOf(box)
        }
        return rows
    }

    private fun medianOf(values: List<Int>): Int {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }
}
