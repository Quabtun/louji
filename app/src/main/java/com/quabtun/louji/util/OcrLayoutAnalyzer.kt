package com.quabtun.louji.util

import com.quabtun.louji.data.OcrLineBox
import com.quabtun.louji.data.OcrResult
import com.quabtun.louji.data.ai.LocalPrivacyRedactor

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
    /** 小地图「送」图标下方标注提取的楼层参考（如 `5`、`6`、`4`），仅在订单卡漏楼层时兜底校验。 */
    val miniMapFloorHint: String? = null,
    /**
     * 核心区附近、经状态栏/UI 噪点过滤后的公开参照行（只读参考，供大模型理解断行连贯性，
     * 严禁用来覆盖主地址）。轻量未裁剪，便于修复 OCR 换行断字。
     */
    val rawReferenceLines: List<String> = emptyList(),
)

object OcrLayoutAnalyzer {

    private const val MAX_LANDMARKS = 5
    private const val MIN_MAP_TOP_RATIO = 0.06
    private const val DEFAULT_ORDER_TOP_RATIO = 0.35

    /** 位于地址**上方**的纯头部行（倒计时 / 预计送达 / 订单号 / 平台横幅 / 已完成状态）。 */
    private val HEADER_BANNER_ANCHOR = Regex(
        "剩余\\s*\\d+\\s*分钟|预计.*送达|\\d{1,2}:\\d{2}\\s*前送达" +
            "|(?:^|\\s)#\\d{1,4}(?:\\s|$)|建议优先面对面交付|携手打造更省心" +
            "|订单已送达|订单已完成|订单已取消",
    )

    /** 与地址**同行**的显式地址标签（命中时取该行 top，把地址本身纳入核心区）。 */
    private val ADDRESS_LABEL_ANCHOR = Regex("送货地址|收货地址|配送地址|顾客地址")

    /** 位于地址**下方**的尾号行（仅前两类都未命中时兜底）。 */
    private val PHONE_TAIL_ANCHOR = Regex("尾\\s*号\\s*[:：]?\\s*\\d{4}|尾\\s*号")

    private val BOTTOM_ANCHOR = Regex(
        "^(?:货品|商品|商品清单|实付|小计|优惠|打包费|配送费" +
            "|未联系|遇到问题|拍照送达|我已送达|确认送达|已送达" +
            "|对该商家满意吗|对该顾客满意吗|已对商家匿名|已对顾客匿名)",
    )

    /** 公开地理参照词（小地图地标只保留这些特征词的行）。 */
    private val GEO_HINT = Regex(
        "路|街|道|巷|弄|小学|中学|学校|医院|广场|公园|中心|大厦|小区|花园|园|村|站|市场" +
            "|社区|居|住宅楼|门诊|急诊|服务中心|餐饮|水产",
    )

    /** 纯地图碎片 / 状态栏 / 距离 / 单字图标，不能作为小地图地标。 */
    private val NOISE_LINE = Regex(
        "^(?:\\d+\\s*(?:栋|号楼|座|单元|层|楼)|\\d+单元\\d+层|(?:[东南西北]{1,2})?门" +
            "|\\d{1,2}:\\d{2}|\\d{1,3}%|\\d{1,4}(?:\\.\\d+)?|m|M|km|KM|米|公里" +
            "|送|取|店|起|终|骑行|步行|反馈|导航)$",
    )

    private val STATUS_HINT = Regex("(?i)KB/S|MB/S|B/S|[45]G")
    private val LEFT_DISTANCE_ONLY = Regex(
        """^(?:\d{1,4}(?:\.\d+)?(?:\s*(?:m|M|km|KM|米|公里))?|m|M|km|KM|米|公里)$""",
    )
    /** 最右侧独立 UI 按钮框。 */
    private val RIGHT_UI_BUTTON = Regex("^(?:导航|拨打电话|复制)$")
    private val HASH_ONLY = Regex("^#\\s*\\d{1,4}$")

    /** 多空格收敛（顶层常量，避免循环内每次新建）。 */
    private val MULTI_SPACE = Regex("""\s{2,}""")

    /** 小地图「送」图标文字。 */
    private const val DELIVERY_PIN_TEXT = "送"

    /** 地图取送路线示意等 UI 文字（不是地标）。 */
    private val MAP_ROUTE_HINT = Regex("取送路线示意.*|非导航规划.*|请遵守交规.*")

    /** 「送」图标下方楼层/单元标注（`3号楼2单元5层`、`2单元6层`、`4层`）里的楼层数字。 */
    private val FLOOR_HINT_PATTERN = Regex(
        """(\d{1,3})\s*(?:层|楼)(?:\s|$|[）)])""",
    )

    /** 折行合并判断：下一行是否以房号数字开头。 */
    private val STARTS_WITH_ROOM = Regex("""^\s*[A-Za-z]?\d{2,4}""")

    /** 行尾下拉箭头（用于识别无餐饮后缀的品牌店，如 `某饮品 v`）。 */
    private val TRAILING_CHEVRON = Regex("""\s*[vV∨▼▽>＞»]+$""")

    /** 商铺街道地址行（如 `…号商铺`）。 */
    private val SHOP_ADDRESS_LINE = Regex("""号\s*(?:商铺|门面|门店|档口|铺面)""")

    /** 明确户室/单元（含这些就不是商铺地址）。 */
    private val EXPLICIT_ROOM_LINE = Regex("""\d{3,4}\s*(?:室|房|号房)|单元""")

    /** 强地址主体词（用于判定「混排横幅行仍含地址」与「无括号长地址折行合并」）。 */
    private val ADDRESS_BODY_WORD = Regex(
        "路|街|道|巷|小区|花园|公寓|大厦|栋|号|单元|房|室|苑|村|广场|城|府|公馆|园区",
    )

    /** 地址折行合并：下一行以楼栋/单元/房号/数字/A座等开头。 */
    private val STARTS_WITH_BLOCK = Regex(
        """^\s*(?:[A-Za-z]?\d{1,4}\s*(?:号楼|栋|单元|室|房|号)?|[A-Za-z]\s*座|第?\d+\s*号楼)""",
    )

    /** 横幅行内的 `#1234` 分段（剥除时保留地址正文）。 */
    private val HEADER_HASH_FRAGMENT = Regex("""(?:^|\s)#\d{1,4}(?:\s|$)""")

    /** 平台横幅：倒计时，可带括号的「HH:MM 前送达」后缀。 */
    private val BANNER_COUNTDOWN = Regex("""剩余\s*\d+\s*分钟(?:\(?\s*\d{1,2}:\d{2}\s*前送达\s*\)?)?""")

    /** 平台横幅：独立的「HH:MM 前送达」。 */
    private val BANNER_DELIVER_BY = Regex("""\d{1,2}:\d{2}\s*前送达""")

    /** 平台横幅：固定文案（整串字面匹配）。 */
    private val BANNER_SLOGANS = listOf("建议优先面对面交付", "携手打造更省心")

    /** 行尾已是房号/室/房结尾（说明地址已完整，不再向下合并）。 */
    private val ADDRESS_COMPLETE_TAIL = Regex("""(?:室|房|号)\s*$|\d{3,4}\s*$""")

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

        // 1) 上半屏小地图：公开地理参照（先剔除地图 UI 噪点）
        val miniMapBoxes = boxes.filter { box ->
            box.top > imageHeight * MIN_MAP_TOP_RATIO && box.bottom <= orderTop &&
                !OrderScreenshotCleaner.isUiNoiseLine(box.text.trim()) &&
                !MAP_ROUTE_HINT.matches(box.text.trim())
        }
        // 「送」图标：其下方标注含楼层参考，且地标按距它由近到远排序。
        val deliveryPin = miniMapBoxes.firstOrNull { it.text.trim() == DELIVERY_PIN_TEXT }
        var deliveryNote: String? = null
        val floorHint = deliveryPin?.let { pin ->
            findLandmarkFloorHint(miniMapBoxes, pin, imageWidth)?.also { hint ->
                deliveryNote = "${hint.label}（楼层参考：${hint.floor}层）"
            }
        }?.floor
        val landmarks = extractLandmarks(miniMapBoxes, deliveryPin)

        // 2) 中部订单核心区
        val orderBottom = resolveOrderBottom(boxes, orderTop, imageHeight)
        val coreBoxes = boxes.filter { box ->
            box.centerY in orderTop..orderBottom && box.top <= orderBottom
        }
        val rows = groupRows(coreBoxes)
            .map { row -> row.filterNot { box -> isLeftDistanceBox(row, box, imageWidth) || isRightUiButton(box, imageWidth) } }
            .filter { it.isNotEmpty() }

        // 先做折行合并（括号折行 + 无括号长地址折行），再统一过滤噪点：
        // 这样「3号楼2单元」这种会被 NOISE_LINE 单独丢弃的续行，能与上一地址行合并后保留。
        val bracketMerged = mergeWrappedBracketRows(rows)
        val mergedRows = mergeWrappedAddressRows(bracketMerged).filter { row ->
            val text = row.joinToString(" ") { it.text }.trim()
            text.isNotEmpty() &&
                !NOISE_LINE.matches(text) &&
                !isStatusText(text) &&
                !HASH_ONLY.matches(text) &&
                bannerStillUsable(text) &&
                !OrderScreenshotCleaner.isUiNoiseLine(text) &&
                !OrderScreenshotCleaner.isMapOverlayLine(text)
        }
        val medianHeight = medianOf(mergedRows.flatten().map { it.height })

        val taggedLines = mutableListOf<String>()
        val coreLines = mutableListOf<String>()
        val processed = mutableListOf<ProcessedRow>()
        mergedRows.forEach { row ->
            val rawText = row.sortedBy { it.left }
                .map { it.text.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .replace(MULTI_SPACE, " ")
                .trim()
            if (rawText.isEmpty()) return@forEach
            // 混排地址行中的横幅片段（倒计时/#N/送达时间）单独剥除，保留地址正文。
            val strippedBanner = if (isAddressBearingRow(rawText)) stripBannerFragments(rawText) else rawText
            if (strippedBanner.isEmpty()) return@forEach
            // 行尾下拉箭头必须取自清洗前的原文（cleanLine 会剥掉箭头，导致商家判定失真）。
            val hadChevron = TRAILING_CHEVRON.containsMatchIn(strippedBanner)
            // 每行组装后统一走 cleanLine 再入核心区与标注区，二次去噪残留距离/箭头/UI 后缀。
            val text = OrderScreenshotCleaner.cleanLine(strippedBanner)
            if (text.isEmpty() || HASH_ONLY.matches(text)) return@forEach
            processed += ProcessedRow(
                text = text,
                maxHeight = row.maxOfOrNull { it.height } ?: 0,
                hadChevron = hadChevron,
            )
        }

        // 先判定所有商家行，再决定哪些进 coreLines（防止本地规则误选商铺地址）。
        val merchantFlags = processed.mapIndexed { index, row ->
            val suffixMerchant = OrderScreenshotCleaner.isLikelyMerchantLine(row.text)
            val chevronMerchant = row.hadChevron && row.maxHeight < medianHeight * 1.25 &&
                processed.drop(index + 1).any { next ->
                    !PHONE_TAIL_ANCHOR.containsMatchIn(next.text) && next.maxHeight >= row.maxHeight
                }
            val shopLine = SHOP_ADDRESS_LINE.containsMatchIn(row.text) &&
                !EXPLICIT_ROOM_LINE.containsMatchIn(row.text)
            suffixMerchant || chevronMerchant || shopLine
        }
        // 顾客地址行（非尾号、含中文）最后出现的位置：其之前的商家行从核心区剔除。
        val lastCustomerAddressIndex = processed.indexOfLast { row ->
            !PHONE_TAIL_ANCHOR.containsMatchIn(row.text) &&
                row.text.any { it in '\u4e00'..'\u9fa5' } &&
                (row.maxHeight >= medianHeight * 1.25 || row.text.length >= 4)
        }

        processed.forEachIndexed { index, row ->
            val isMerchant = merchantFlags[index]
            // 商家行（品牌店/商铺地址）且其下方存在顾客地址时：只进 taggedLines 供大模型避开，
            // 不进 coreLines，防止本地规则误选商铺地址当顾客地址。
            if (isMerchant && index < lastCustomerAddressIndex) {
                taggedLines += "[疑似商家·非顾客地址] " + row.text
                return@forEachIndexed
            }
            coreLines += row.text
            val isLargeHeadline = !isMerchant &&
                !PHONE_TAIL_ANCHOR.containsMatchIn(row.text) &&
                row.text.any { it in '\u4e00'..'\u9fa5' } &&
                row.text.length >= 4 &&
                medianHeight > 0 && row.maxHeight >= medianHeight * 1.25
            val prefix = buildString {
                if (isLargeHeadline) append("[大字主地址] ")
                if (isMerchant) append("[疑似商家·非顾客地址] ")
            }
            taggedLines += prefix + row.text
        }

        val structured = buildString {
            if (landmarks.isNotEmpty()) {
                append("[小地图周边参照]\n")
                landmarks.forEach { append("- ").append(it).append('\n') }
                append('\n')
            }
            deliveryNote?.let { append("[小地图送达点标注]\n").append(it).append("\n\n") }
            append("[订单核心卡片]\n")
            append(taggedLines.joinToString("\n"))
        }.trim()

        return StructuredOrderLayout(
            structuredPromptText = structured,
            miniMapLandmarks = landmarks,
            coreText = coreLines.joinToString("\n").ifBlank { fallback.coreText },
            miniMapFloorHint = floorHint,
            // 轻量未裁剪参考上下文：核心区内外经噪点过滤的公开行，供大模型修复断行，严禁覆盖主地址。
            rawReferenceLines = boxes
                .filter { box ->
                    !isStatusText(box.text) &&
                        !OrderScreenshotCleaner.isUiNoiseLine(box.text.trim()) &&
                        !OrderScreenshotCleaner.isMapOverlayLine(box.text.trim()) &&
                        box.text.trim().isNotEmpty()
                }
                .sortedWith(compareBy({ it.centerY }, { it.left }))
                .map { it.text.trim() }
                .take(40),
        )
    }

    /**
     * 订单核心区起点，按「锚点相对地址的位置」分三级：
     * 1) 头部横幅（倒计时/预计送达/订单号）在地址**上方** → 取下界参考内**最靠下**命中者的 bottom，
     *    彻底排除夹在中间的地图碎片、`9栋`、倒计时和 `#4`；
     * 2) 无横幅但有「收货地址：」标签 → 取该行 **top**，把标签与地址一起纳入；
     * 3) 只有「尾号」行（在地址**下方**）→ 取尾号行上方紧邻行，绝不从尾号下方起算；
     * 4) 都没有 → 按图片高度比例兜底。
     */
    private fun resolveOrderTop(boxes: List<OcrLineBox>, imageHeight: Int): Int {
        // 下界参考：最早的尾号行或底部货品/操作栏锚点（没有则为图片高度）。
        val lowerBound = boxes
            .filter {
                PHONE_TAIL_ANCHOR.containsMatchIn(it.text) ||
                    BOTTOM_ANCHOR.containsMatchIn(it.text.trim())
            }
            .minOfOrNull { it.top } ?: imageHeight

        // 头部横幅锚点：混排地址正文的行（同时含地址主体词）不作为 banner 头锚，避免把地址裁到核心区外。
        val header = boxes
            .filter {
                it.bottom <= lowerBound &&
                    HEADER_BANNER_ANCHOR.containsMatchIn(it.text) &&
                    !isAddressBearingRow(it.text)
            }
            .maxByOrNull { it.bottom }
        if (header != null) return header.bottom

        val addressLabel = boxes
            .filter { ADDRESS_LABEL_ANCHOR.containsMatchIn(it.text) }
            .minByOrNull { it.top }
        if (addressLabel != null) return addressLabel.top

        val tail = boxes
            .filter { PHONE_TAIL_ANCHOR.containsMatchIn(it.text) }
            .minByOrNull { it.top }
        if (tail != null) {
            val minAllowed = (imageHeight * MIN_MAP_TOP_RATIO).toInt()
            // 尾号上方**紧邻**的行（最多 3 行、允许 2 倍行高的垂直缝隙）才属于顾客地址，
            // 再往上就是小地图参照，绝不能因为取到更早的行而把地址本身裁掉。
            val candidates = boxes
                .filter { it.bottom <= tail.top && !isStatusText(it.text) }
                .sortedByDescending { it.centerY }
            val contiguous = mutableListOf<OcrLineBox>()
            var cursor = tail.top
            var cursorHeight = tail.height
            candidates.forEach { box ->
                if (contiguous.size >= 3) return@forEach
                val gap = cursor - box.bottom
                if (gap > maxOf(cursorHeight, box.height) * 2f) return@forEach
                contiguous += box
                cursor = box.top
                cursorHeight = box.height
            }
            val neighborTop = contiguous.minOfOrNull { it.top } ?: tail.top
            return neighborTop.coerceAtLeast(minAllowed).coerceAtMost(tail.top)
        }
        return (imageHeight * DEFAULT_ORDER_TOP_RATIO).toInt()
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

    /** 左栏独立距离框：靠左、窄、纯距离数字且与右侧主文本有间距；支持同行内多个堆叠距离框。 */
    private fun isLeftDistanceBox(
        row: List<OcrLineBox>,
        box: OcrLineBox,
        imageWidth: Int,
    ): Boolean {
        if (imageWidth <= 0) return false
        val sorted = row.sortedBy { it.left }
        val narrow = box.left < imageWidth * 0.18f &&
            box.right < imageWidth * 0.26f
        if (!narrow || !LEFT_DISTANCE_ONLY.matches(box.text.trim())) return false
        // 后面仍存在右侧正文框才剥除，避免整行只有一个距离框时误删。
        return sorted.any { it !== box && it.left >= box.right - box.height * 0.2f }
    }

    /** 最右侧独立 UI 按钮框（导航/拨打电话/复制）。 */
    private fun isRightUiButton(box: OcrLineBox, imageWidth: Int): Boolean =
        imageWidth > 0 && box.left > imageWidth * 0.72f &&
            RIGHT_UI_BUTTON.matches(box.text.trim())

    private fun extractLandmarks(
        boxes: List<OcrLineBox>,
        deliveryPin: OcrLineBox? = null,
    ): List<String> {
        val candidates = mutableListOf<OcrLineBox>()
        boxes.forEach { box ->
            val text = box.text
                .trim()
                .trimStart('|', '｜', ' ')
                .trim()
            if (text.length !in 2..16) return@forEach
            if (NOISE_LINE.matches(text) || isStatusText(text)) return@forEach
            if (!GEO_HINT.containsMatchIn(text)) return@forEach
            // 地标必须过隐私门禁：地图边角偶现的「101房」等门牌不得进入外发地标。
            if (LocalPrivacyRedactor.shouldBlockExternalMapSearch(text)) return@forEach
            candidates += box
        }
        // 有「送」图标时按到它的欧氏距离由近到远排序（送达点紧邻地标优先）。
        val ordered = if (deliveryPin != null) {
            candidates.sortedBy { box ->
                val dx = (box.left + box.right) / 2f - (deliveryPin.left + deliveryPin.right) / 2f
                val dy = box.centerY - deliveryPin.centerY
                dx * dx + dy * dy
            }
        } else {
            candidates.sortedWith(compareBy({ it.centerY }, { it.left }))
        }
        return ordered.map {
            it.text.trim().trimStart('|', '｜', ' ').trim()
        }.distinct().take(MAX_LANDMARKS)
    }

    /** 「送」图标正下方近邻中找楼层/单元标注，抽出楼层数字。 */
    /**
     * 「送」图标正下方近邻中找楼层/单元标注。
     * 返回 [DeliveryPinHint]：`floor` 为纯数字楼层（兜底 `miniMapFloorHint`），
     * `label` 为清洗后的完整楼栋/楼层文本（写入 `[小地图送达点标注]`，不丢楼栋/单元信息）。
     */
    private fun findLandmarkFloorHint(
        boxes: List<OcrLineBox>,
        deliveryPin: OcrLineBox,
        imageWidth: Int,
    ): DeliveryPinHint? {
        val pinCenterX = (deliveryPin.left + deliveryPin.right) / 2f
        return boxes
            .filter { box ->
                box.text.trim() != DELIVERY_PIN_TEXT &&
                    box.top >= deliveryPin.top &&
                    (box.top - deliveryPin.top) <= deliveryPin.height * 4 &&
                    kotlin.math.abs((box.left + box.right) / 2f - pinCenterX) <=
                    imageWidth * 0.25f
            }
            .sortedBy { it.top }
            .firstNotNullOfOrNull { box ->
                val label = LocalPrivacyRedactor
                    .sanitizeExternalDestinationName(box.text.trim())
                    .takeIf { candidate ->
                        candidate != "目的地" &&
                            !LocalPrivacyRedactor.shouldBlockExternalMapSearch(candidate)
                    }
                    ?: return@firstNotNullOfOrNull null
                val floor = FLOOR_HINT_PATTERN.find(label)?.groupValues?.getOrNull(1)
                    ?: return@firstNotNullOfOrNull null
                DeliveryPinHint(floor = floor, label = label)
            }
    }

    /**
     * 折行括号合并：第 i 行存在未闭合左括号，且下一行不是尾号/UI 噪点且含右括号或以房号数字开头，
     * 合并为一行（最多连续合并 2 次）。典型：`某雅居（某雅居3栋2单元` + `502）`。
     */
    private fun mergeWrappedBracketRows(
        rows: List<List<OcrLineBox>>,
    ): List<List<OcrLineBox>> {
        if (rows.isEmpty()) return rows
        val merged = mutableListOf<List<OcrLineBox>>()
        var index = 0
        while (index < rows.size) {
            var current = rows[index]
            var currentText = current.joinToString(" ") { it.text }
            var mergeCount = 0
            while (mergeCount < 2 && index + 1 < rows.size) {
                val open = currentText.count { it == '（' || it == '(' }
                val close = currentText.count { it == '）' || it == ')' }
                if (open <= close) break
                val next = rows[index + 1]
                val nextText = next.joinToString(" ") { it.text }.trim()
                if (nextText.isEmpty() ||
                    PHONE_TAIL_ANCHOR.containsMatchIn(nextText) ||
                    OrderScreenshotCleaner.isUiNoiseLine(nextText) ||
                    OrderScreenshotCleaner.isMapOverlayLine(nextText)
                ) {
                    break
                }
                val hasClose = nextText.contains('）') || nextText.contains(')')
                val startsWithRoom = STARTS_WITH_ROOM.containsMatchIn(nextText)
                if (!hasClose && !startsWithRoom) break
                current = current + next
                currentText = current.joinToString(" ") { it.text }
                index++
                mergeCount++
            }
            merged += current
            index++
        }
        return merged
    }

    /** 该行是否含地址主体词（用于避免把混排地址行误当头部横幅锚点）。 */
    private fun isAddressBearingRow(text: String): Boolean =
        ADDRESS_BODY_WORD.containsMatchIn(text)

    /**
     * 剥除横幅片段（倒计时 / #N / 送达时间 / 平台文案）后的正文。
     * 片段一律换成空格而非空串，防止两侧文字硬拼接出不存在的词；空白收敛交给调用方。
     */
    private fun stripBannerCore(text: String): String {
        var out = text
            .replace(BANNER_COUNTDOWN, " ")
            .replace(BANNER_DELIVER_BY, " ")
            .replace(HEADER_HASH_FRAGMENT, " ")
        BANNER_SLOGANS.forEach { out = out.replace(it, " ") }
        return out
    }

    /** 从混排地址行中剥除横幅片段，保留地址正文。 */
    private fun stripBannerFragments(text: String): String = stripBannerCore(text)
        .replace(MULTI_SPACE, " ")
        .trim()
        .trim('，', ',', '。', '；', ';')

    /**
     * 混排横幅行是否仍可用：
     * 短行(<=16)或不含地址主体词 → 按横幅丢弃；混有地址正文则仅剥除横幅片段后保留。
     */
    private fun bannerStillUsable(text: String): Boolean {
        if (!HEADER_BANNER_ANCHOR.containsMatchIn(text)) return true
        val stripped = stripBannerCore(text).trim()
        // 剥除横幅片段后仍含地址主体词 → 保留（真正地址不能因为同框横幅被整行丢弃）。
        return stripped.isNotEmpty() && ADDRESS_BODY_WORD.containsMatchIn(stripped)
    }

    /**
     * 无括号长地址折行合并：当第 i 行含强地址主体且未以房号结尾、非商家/尾号行时，
     * 若第 i+1 行较短(<=24)且以楼栋/单元/房号/数字开头、垂直间隙 <= max(h)*1.5，
     * 则合并为同一逻辑行（每行最多连续合并 1 次，避免过度粘连）。
     */
    private fun mergeWrappedAddressRows(
        rows: List<List<OcrLineBox>>,
    ): List<List<OcrLineBox>> {
        if (rows.isEmpty()) return rows
        val merged = mutableListOf<List<OcrLineBox>>()
        var index = 0
        while (index < rows.size) {
            var current = rows[index]
            var mergedOnce = false
            if (index + 1 < rows.size) {
                val curText = current.joinToString(" ") { it.text }.trim()
                val next = rows[index + 1]
                val nextText = next.joinToString(" ") { it.text }.trim()
                val curHasBody = ADDRESS_BODY_WORD.containsMatchIn(curText)
                val curComplete = ADDRESS_COMPLETE_TAIL.containsMatchIn(curText)
                val curMerchant = OrderScreenshotCleaner.isLikelyMerchantLine(curText)
                val curTail = PHONE_TAIL_ANCHOR.containsMatchIn(curText)
                val nextShort = nextText.isNotEmpty() && nextText.length <= 24
                val nextStartsBlock = STARTS_WITH_BLOCK.containsMatchIn(nextText)
                val nextNoise = OrderScreenshotCleaner.isUiNoiseLine(nextText) ||
                    OrderScreenshotCleaner.isMapOverlayLine(nextText) ||
                    PHONE_TAIL_ANCHOR.containsMatchIn(nextText)
                val hCur = current.maxOfOrNull { it.height } ?: 0
                val hNext = next.maxOfOrNull { it.height } ?: 0
                val curBottom = current.maxOfOrNull { it.bottom } ?: 0
                val nextTop = next.minOfOrNull { it.top } ?: 0
                val gap = nextTop - curBottom
                val gapOk = gap <= maxOf(hCur, hNext) * 1.5f
                if (curHasBody && !curComplete && !curMerchant && !curTail &&
                    nextShort && nextStartsBlock && !nextNoise && gapOk
                ) {
                    current = current + next
                    mergedOnce = true
                }
            }
            merged += current
            index += if (mergedOnce) 2 else 1
        }
        return merged
    }

    /** 小地图「送」图标正下方标注的解析结果：纯数字楼层 + 完整楼栋/楼层文本。 */
    private data class DeliveryPinHint(
        val floor: String,
        val label: String,
    )

    /** 核心区一行清洗后的信息：文本、最大字高、清洗前是否带行尾下拉箭头。 */
    private data class ProcessedRow(
        val text: String,
        val maxHeight: Int,
        val hadChevron: Boolean,
    )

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
            if (sameRow && row != null) row.add(box) else rows += mutableListOf(box)
        }
        return rows
    }

    private fun medianOf(values: List<Int>): Int {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }
}
