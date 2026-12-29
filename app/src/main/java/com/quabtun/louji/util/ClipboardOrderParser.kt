package com.quabtun.louji.util

import com.quabtun.louji.model.DeliveryMethod
import com.quabtun.louji.model.Gender

data class ParsedOrder(
    val location: String? = null,
    val orderNo: String? = null,
    val phoneTail: String? = null,
    val phoneExt: String? = null,
    val floor: String? = null,
    val roomNo: String? = null,
    val gender: Gender? = null,
    val deliveryMethod: DeliveryMethod? = null,
    val remarkHint: String? = null,
) {
    val isEmpty: Boolean
        get() = location == null && orderNo == null && phoneTail == null && phoneExt == null &&
            floor == null && roomNo == null && gender == null && deliveryMethod == null

    fun labels(): List<String> = buildList {
        // Only the fields the simplified form actually shows; order number, extension and
        // delivery preference stay parsed for compatibility but never surface as noise.
        if (location != null) add("位置")
        if (phoneTail != null) add("尾号")
        if (floor != null) add("楼层")
        if (roomNo != null) add("房号")
        if (gender != null) add("性别")
    }

    /** Fills values missing here from a second parse (shared text + OCR of the same order). */
    fun fillMissingFrom(other: ParsedOrder): ParsedOrder = copy(
        location = location ?: other.location,
        orderNo = orderNo ?: other.orderNo,
        phoneTail = phoneTail ?: other.phoneTail,
        phoneExt = phoneExt ?: other.phoneExt,
        floor = floor ?: other.floor,
        roomNo = roomNo ?: other.roomNo,
        gender = gender ?: other.gender,
        deliveryMethod = deliveryMethod?.takeIf { it != DeliveryMethod.UNKNOWN }
            ?: other.deliveryMethod,
        remarkHint = remarkHint ?: other.remarkHint,
    )

    fun summary(): String = buildList {
        location?.let { add("位置：$it") }
        phoneTail?.let { add("尾号：$it") }
        floor?.let { add("楼层：$it") }
        roomNo?.let { add("房号：$it") }
        gender?.let { add("性别：${it.label()}") }
        remarkHint?.let { add("建议备注：$it") }
    }.joinToString("\n")
}

/**
 * Best-effort extraction of the fields riders usually copy from a delivery platform.
 * It never invents a value: anything not confidently found is left null for manual entry.
 *
 * 2.0 adds masked virtual numbers with extensions, compound Chinese address splitting and
 * delivery-method / remark hints.
 */
object ClipboardOrderParser {
    private const val MAX_INPUT = 12_000

    private val addressLabel = Regex(
        """(?:收货地址|送餐地址|配送地址|顾客地址|地址|送到)\s*[:：]\s*(.+)""",
        RegexOption.IGNORE_CASE,
    )
    private val addressKeyword = Regex(
        """(小区|花园|公寓|大厦|苑|号楼|栋|单元|路|街|道|巷|广场|中心|城|村|里|居|府|庭|境|公馆|名邸|院|弄|幢|工业园|科技园|产业园|园区|(?<!日)(?<!星)(?<!学)期|SOHO|A座|B座|C座|D座|社区)""",
        RegexOption.IGNORE_CASE,
    )
    /** 强地址主体（跨行换行拼接时，上一行必须命中这些主体词才算地址主体，门牌量词不算）。 */
    private val strongAddressBody = Regex(
        """(路|街|道|巷|弄|小区|花园|公寓|大厦|广场|园|村|城|苑|社区|居|里|府|庭|境|公馆|名邸|院)""",
    )

    /** 核心名剥离：去掉末尾楼栋/单元/门牌，用于判断两个前缀是否同地名。 */
    private val CORE_NAME_SUFFIX = Regex(
        """\s*[-－]?\s*\d{0,4}\s*(?:号楼|号院|号|栋|幢|座|单元|梯|层|楼)?\s*$""",
    )

    /** 括号内末尾裸房号：`1号401`、`3号 602`、`2单元 502`、`二单元 601`、`3栋2单元502`。 */
    private val BARE_TRAILING_ROOM = Regex(
        """(?:^|[\s号单元栋幢座层楼梯])([A-Za-z]?\d{3,4})\s*$""",
    )

    /** 折行合并：下一行是否以房号数字开头（`502）`、`201（绿色铁门）`）。 */
    private val WRAPPED_STARTS_WITH_ROOM = Regex("""^\s*[A-Za-z]?\d{2,4}""")

    /** 嵌套描述性内括号内容不得含楼栋/单元/门牌词（含则是地址而非备注）。 */
    private val BRACKET_ADDRESS_TOKEN = Regex("""栋|单元|号|层|楼|\d{3,4}""")

    /** 多空格收敛（顶层常量，避免循环内每次新建）。 */
    private val MULTI_SPACE = Regex("""\s+""")
    private val orderLabel = Regex(
        """(?:订单号|订单编号|单号|流水号|取货码|取餐码|取餐号)\s*[:：#]?\s*([A-Za-z0-9][A-Za-z0-9-]{1,31})""",
        RegexOption.IGNORE_CASE,
    )
    private val hashOrder = Regex("""(?<![A-Za-z0-9])#\s*([A-Za-z0-9]{2,32})""")
    private val longOrderDigits = Regex(
        """(?:订单号|订单编号|单号)\s*[:：#]?\s*((?:\d\s*){6,})""",
    )
    private val genericOrder = Regex(
        """(?:^|\s)订单\s*[:：#]?\s*([A-Za-z0-9][A-Za-z0-9-]{2,31})""",
        RegexOption.IGNORE_CASE,
    )
    private val phoneTail = Regex("""尾\s*号\s*[:：]?\s*((?:\d\s*){4})""")
    private val maskedPhone = Regex(
        """(?<!\d)1[3-9]\d{0,2}[\s*＊×xX•·]{2,8}(\d{4})(?!\d)""",
    )
    private val phoneNumber = Regex("""(?<!\d)(1[3-9](?:\s*\d){9})(?!\d)""")
    private val phoneWithDashExt = Regex(
        """(?<!\d)1[3-9](?:\s*\d){9}\s*[-－—]\s*(\d{2,6})(?!\d)""",
    )
    private val extLabel = Regex("""(?:转接号|分机号?|转)\s*[:：]?\s*(\d{2,6})""")
    private val floorLabel = Regex("""楼\s*层\s*[:：]?\s*((?:\d\s*){1,3})""")
    private val floorSuffix = Regex("""(?<![\dA-Za-z])(\d{1,3})\s*(?:楼|层|F|f)(?!\s*号)""")
    private val basementFloor = Regex("""(?:地下\s*(\d{1,2})\s*层?)|(?:B\s*(\d{1,2})\s*(?:楼|层|F))""")
    private val roomLabel = Regex(
        """房\s*(?:号|间)\s*[:：]?\s*((?:[A-Za-z0-9]\s*){2,12})""",
        RegexOption.IGNORE_CASE,
    )
    private val roomDashed = Regex(
        """(?<![\dA-Za-z支瓶包份个杯盒袋])([A-Za-z]?\d{1,3}-\d{3,4})(?![\dA-Za-z])""",
    )
    private val roomSuffix = Regex("""(?<![\dA-Za-z])([A-Za-z]?\d{2,4})\s*(?:室|号房|房)""")
    private val trailingRoomDigits = Regex("""(\d{3,4})\s*$""")
    /** 「字母+数字」楼栋前缀（`B1` / `a12`），横线房号 `B1-105` 的左侧段。 */
    private val letterDigitPrefix = Regex("""^[A-Za-z]+\d+$""")
    private val buildingMarker = Regex(
        """(栋|号楼|座|单元|层|楼|幢|号|工业园|科技园|园区|村|巷|弄)""",
    )
    private val maleWords = Regex("""先生|男士|帅哥""")
    private val femaleWords = Regex("""女士|小姐|太太|美女""")

    /** A line that is only a field label, with or without a trailing colon. */
    private val bareLabel = Regex(
        """^(收货地址|送餐地址|配送地址|顾客地址|地址|送到|订单号|订单编号|单号|流水号|取货码)\s*[:：]?$""",
        RegexOption.IGNORE_CASE,
    )

    /** UI chrome that OCR picks up next to the real value. */
    private val noiseWords = listOf(
        "查看地图", "拨打电话", "打电话", "导航", "联系顾客", "联系商家", "联系骑手",
        "复制", "呼叫", "一键拨号", "查看详情", "展开",
    )

    /** Content that never starts an address, even if it happens to contain a keyword char. */
    private val nonAddressLine = Regex(
        """^(日期|时间|备注|订单|温馨提示|预计|送达|骑手|商家|顾客|电话|手机|编号|金额|支付)""",
    )

    /** Label markers that end the location part, tolerant of OCR spacing inside the label. */
    private val locationStopLabel = Regex(
        "尾\\s*号|手\\s*机|电\\s*话|楼\\s*层|房\\s*号|房\\s*间|订\\s*单|分\\s*机|备\\s*注" +
            "|查看地图|拨打电话|打电话|导航|联系顾客|联系商家|复制|呼叫" +
            "|先生|女士|小姐|1[3-9]\\d{9}|1[3-9][\\s*＊×•·]{2,}\\d{4}" +
            "|(?<![\\dA-Za-z])[A-Za-z]?\\d{2,4}\\s*(?:室|号房|房)",
    )

    fun parse(raw: String): ParsedOrder {
        val text = raw.take(MAX_INPUT)
            .replace('\u00A0', ' ')
            .replace("\r\n", "\n")
        if (text.isBlank()) return ParsedOrder()
        // 先裁掉骑手订单截图的上半屏地图与下半屏货品/操作栏，只保留订单卡核心区。
        val cleaned = OrderScreenshotCleaner.clean(text)
        val lines = mergeWrappedAddressLines(mergeLabelLines(cleaned.coreLines))
        val normalized = lines.joinToString("\n")
        val fullNormalized = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString("\n")
        val address = splitAddress(parseRawLocation(lines))
        // 主地址自身拆出的房号/楼层优先于全文其他行的干扰数字（同屏货品价格/距离等噪声）。
        val room = address.roomNo ?: parseRoom(normalized)
        val floor = address.floor ?: parseFloor(normalized) ?: deriveFloor(room)
        // 地址内嵌描述性备注（如「绿色铁门」）与正文备注合并去重。
        val remarkParts = listOfNotNull(
            address.remarkHint?.trim()?.takeIf { it.isNotEmpty() },
            parseRemarkHint(normalized)?.trim()?.takeIf { it.isNotEmpty() },
        ).distinct()
        return ParsedOrder(
            location = address.location,
            // 单号可来自全量文本（订单号常位于地址标签上方，被裁进地图区也无妨）。
            orderNo = parseOrderNo(normalized) ?: parseOrderNo(fullNormalized),
            // 尾号以核心区为准，核心区没有时才回退全量文本兜底。
            phoneTail = parsePhoneTail(normalized) ?: parsePhoneTail(fullNormalized),
            phoneExt = parsePhoneExt(normalized),
            floor = floor,
            roomNo = room,
            gender = parseGender(normalized),
            deliveryMethod = parseDelivery(normalized),
            remarkHint = remarkParts.joinToString(" · ").takeIf { it.isNotEmpty() },
        )
    }

    /**
     * 折行括号合并：某行存在未闭合左括号（`（`/`(` 多于 `）`/`)`），
     * 且下一行不是尾号/遮罩手机行、包含右括号或以房号数字开头 → 合并到当前行（最多连并 2 行）。
     */
    private fun mergeWrappedAddressLines(lines: List<String>): List<String> {
        if (lines.isEmpty()) return lines
        val merged = mutableListOf<String>()
        var index = 0
        while (index < lines.size) {
            var current = lines[index]
            var mergeCount = 0
            while (mergeCount < 2 && index + 1 < lines.size) {
                val open = current.count { it == '（' || it == '(' }
                val close = current.count { it == '）' || it == ')' }
                if (open <= close) break
                val next = lines[index + 1].trim()
                if (next.isEmpty() ||
                    phoneTail.containsMatchIn(next) ||
                    maskedPhone.containsMatchIn(next) ||
                    OrderScreenshotCleaner.isUiNoiseLine(next)
                ) {
                    break
                }
                val hasClose = next.contains('）') || next.contains(')')
                val startsWithRoom = WRAPPED_STARTS_WITH_ROOM.containsMatchIn(next)
                if (!hasClose && !startsWithRoom) break
                current = "$current $next"
                index++
                mergeCount++
            }
            merged += current
            index++
        }
        return merged
    }

    /**
     * Joins a label-only line ("收货地址" with no value) to the next meaningful line so screenshots
     * that wrap the label and the value onto separate rows still parse.
     */
    private fun mergeLabelLines(lines: List<String>): List<String> {
        val merged = mutableListOf<String>()
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            val label = bareLabel.find(line)?.groupValues?.getOrNull(1)
            if (label != null) {
                var next = index + 1
                while (next < lines.size && isNoiseLine(lines[next])) next++
                val candidate = lines.getOrNull(next)
                if (candidate != null && bareLabel.find(candidate) == null) {
                    merged += "$label：$candidate"
                    index = next + 1
                    continue
                }
            }
            merged += line
            index++
        }
        return merged
    }

    private fun isNoiseLine(line: String): Boolean {
        val trimmed = line.trim(' ', '：', ':', '|', '-', '·')
        if (trimmed.isEmpty()) return true
        return noiseWords.any { trimmed == it || trimmed.startsWith(it) }
    }

    /**
     * 精准锁定顾客送货地址，避免地图碎片 / 取货商家抢占：
     * 1) 显式地址标签；2) 紧贴尾号行上方 1–2 行；3) 评分选取最像完整地址的行。
     */
    private fun parseRawLocation(lines: List<String>): String? {
        // 优先级 1：显式地址标签行。
        lines.forEach { line ->
            addressLabel.find(line)?.groupValues?.getOrNull(1)?.let { value ->
                cleanLocation(value)?.let { return it }
            }
        }

        // 优先级 2：美团/饿了么骑手卡中，地址紧贴在「尾号」行正上方。
        val tailIdx = lines.indexOfFirst {
            phoneTail.containsMatchIn(it) || maskedPhone.containsMatchIn(it)
        }
        if (tailIdx >= 0) {
            // 跨行换行长地址优先：tailIdx-1 仅含括号门牌/楼栋/单元/房号，
            // 且 tailIdx-2 是含地址主体（路/巷/小区等）的非商家非噪点行 → 拼接两行返回。
            val prev = lines.getOrNull(tailIdx - 1)?.trim().orEmpty()
            val prevOnlyDoorplate = prev.isNotEmpty() &&
                (prev.startsWith("（") || prev.startsWith("(")) &&
                !strongAddressBody.containsMatchIn(prev)
            if (prevOnlyDoorplate) {
                val prev2 = lines.getOrNull(tailIdx - 2)?.trim().orEmpty()
                val cleanedPrev2 = cleanLocation(prev2)
                if (cleanedPrev2 != null &&
                    !OrderScreenshotCleaner.isLikelyMerchantLine(prev2) &&
                    !OrderScreenshotCleaner.isUiNoiseLine(prev2) &&
                    !OrderScreenshotCleaner.isMapOverlayLine(prev2) &&
                    strongAddressBody.containsMatchIn(prev2)
                ) {
                    val joined = cleanLocation("$cleanedPrev2 $prev")
                    if (joined != null && isLikelyAddressLine(joined)) return joined
                }
            }
            for (offset in 1..2) {
                val candidate = lines.getOrNull(tailIdx - offset) ?: break
                if (OrderScreenshotCleaner.isLikelyMerchantLine(candidate)) continue
                cleanLocation(candidate)?.let { cleaned ->
                    if (isLikelyAddressLine(cleaned)) return cleaned
                }
            }
        }

        // 优先级 3：评分选取（跳过商家、非地址行与纯地图碎片）。
        return lines
            .asSequence()
            .filter { it.length in 2..60 }
            .filter { addressKeyword.containsMatchIn(it) }
            .filter { !it.contains("订单") }
            .filter { !nonAddressLine.containsMatchIn(it) }
            .filter { !isNoiseLine(it) }
            .filter { !OrderScreenshotCleaner.isLikelyMerchantLine(it) }
            .filter { !isMapFragmentLine(it) }
            .mapNotNull { cleanLocation(it) }
            .maxByOrNull { scoreLocationLine(it) }
    }

    /** 具备「路/巷/小区主体 + 门牌/单元/房号」的完整地址行。 */
    private fun isLikelyAddressLine(line: String): Boolean {
        if (isMapFragmentLine(line)) return false
        if (!addressKeyword.containsMatchIn(line)) return false
        return true
    }

    private fun isMapFragmentLine(line: String): Boolean {
        val value = line.trim()
        if (Regex("""^\d+\s*(?:栋|号楼|座|单元|层|楼)$""").matches(value)) return true
        if (Regex("""^\d+单元\d+层$""").matches(value)) return true
        if (Regex("""^(?:[东南西北]{1,2})?门$""").matches(value)) return true
        if (Regex("""^(?:骑行|步行|反馈|导航)$""").matches(value)) return true
        if (Regex("""^\d{1,2}:\d{2}$""").matches(value)) return true
        return false
    }

    /** 地址行评分：小区/道路主体权重最高，门牌与户室次之。 */
    private fun scoreLocationLine(line: String): Int {
        var score = 0
        // 与 addressKeyword 保持一致：园区类地址同样按强地址加权。
        if (Regex("小区|花园|公寓|大厦|苑|广场|城|村|公馆|名邸|院|里|府|庭|境|SOHO" +
                "|工业园|科技园|产业园|园区")
                .containsMatchIn(line)
        ) {
            score += 4
        }
        if (Regex("路|街|道|巷|弄|幢").containsMatchIn(line)) score += 3
        if (Regex("单元|号楼|栋|座").containsMatchIn(line)) score += 1
        if (Regex("""\d{2,4}\s*号""").containsMatchIn(line)) score += 2
        if (Regex("""\d{3,4}\s*(?:室|房|号房)""").containsMatchIn(line)) score += 2
        return score
    }

    private fun cleanLocation(raw: String): String? {
        var value = raw.replace(
            Regex("""^(?:收货地址|送餐地址|配送地址|顾客地址|地址|送到)\s*[:：]?\s*"""),
            "",
        )
        // 先清掉 OCR 错位产生的「488某巷 m 43号」拆分距离残留与行尾下拉箭头/UI 后缀。
        value = OrderScreenshotCleaner.cleanLine(value)
        // Semantic boundaries only: a double space is how OCR separates columns on the same row,
        // so cutting there would throw away a valid "小区 3栋" location.
        value = cutAtStopLabel(value)
        value = value
            .trim()
            .trimStart('：', ':', '#', '-', ' ')
            .trim('，', ',', '。', '；', ';', '·', '|')
            .replace(Regex("""\s{2,}"""), " ")
        if (value.length !in 2..60) return null
        // 二次去噪：清洗结果命中平台提示/UI 噪点，或命中商家且不含户室，一律放弃。
        if (OrderScreenshotCleaner.isUiNoiseLine(value)) return null
        if (OrderScreenshotCleaner.isLikelyMerchantLine(value)) return null
        return value
    }

    /**
     * 在停止标签处截断；若命中点位于括号内（如「清风巷（12号一单元401房）」的 401房），
     * 跳过该命中继续找括号之后的标签，避免把括号内容从中间截断。
     */
    private fun cutAtStopLabel(value: String): String {
        var searchFrom = 0
        while (true) {
            val stop = locationStopLabel.find(value, searchFrom) ?: return value
            val openBracket = maxOf(
                value.lastIndexOf('（', stop.range.first),
                value.lastIndexOf('(', stop.range.first),
            )
            val closeBracket = maxOf(
                value.lastIndexOf('）', stop.range.first),
                value.lastIndexOf(')', stop.range.first),
            )
            if (openBracket > closeBracket) {
                val closing = value.indexOfAny(charArrayOf('）', ')'), openBracket + 1)
                if (closing < 0) return value
                searchFrom = closing + 1
                continue
            }
            return value.substring(0, stop.range.first)
        }
    }

    data class AddressParts(
        val location: String? = null,
        val floor: String? = null,
        val roomNo: String? = null,
        /** 地址内嵌描述性括号（如「绿色铁门」），作为备注兜底候选。 */
        val remarkHint: String? = null,
    )

    /**
     * Splits a compound Chinese address: `某小区三期12栋2单元1804室` → building + 18F + 1804,
     * `某公寓B座7楼702` → building + 7F + 702, `某某小区3号楼B1-105` → building + B1 + B1-105,
     * `某巷（12号一单元401房）` → 某巷 12号一单元 + 4F + 401.
     */
    fun splitAddress(raw: String?): AddressParts {
        if (raw.isNullOrBlank()) return AddressParts()
        // 清除行首距离前缀（488 m / 488m某巷）、OCR 错位拆分距离残留与行尾 UI 按钮（导航）。
        var rest = OrderScreenshotCleaner.stripSplitDistanceNoise(raw.trim())
            .replace(
                Regex("""^\s*\d+(?:\.\d+)?\s*(?:m|M|米|km|KM|公里)(?:\s+|(?=[\u4e00-\u9fa5]))"""),
                "",
            )
            .replace(Regex("""\s+(?:导航|查看地图|拨打电话|联系顾客|复制)$"""), "")
            .trim()
            .trim('，', ',', '。', '；', ';')
        var room: String? = null
        var floor: String? = null
        var bracketNote: String? = null

        // 0) 括号内复合门牌：用括号深度平衡扫描取最外层区间（不再用 [^（）()]* 误匹配内层括号）。
        val outer = findOuterBracket(rest)
        if (outer != null) {
            val (outerStart, outerEnd) = outer // outerEnd 指向右括号下标（含）
            val innerRaw = rest.substring(outerStart + 1, outerEnd)
            // 先剥离嵌套描述性内括号（绿色铁门 / 红色门 / 放门口），收集为备注。
            var inner = innerRaw
            var guard = 0
            while (guard++ < 4) {
                val nested = findOuterBracket(inner) ?: break
                val note = inner.substring(nested.first + 1, nested.second).trim()
                val isNote = note.length in 2..16 &&
                    !BRACKET_ADDRESS_TOKEN.containsMatchIn(note)
                if (!isNote) break
                if (bracketNote == null) bracketNote = note
                inner = (inner.removeRange(nested.first, nested.second + 1)).trim()
            }

            var remaining = inner
            val innerRoom = roomSuffix.find(inner) ?: roomDashed.find(inner)
            if (innerRoom != null) {
                room = innerRoom.groupValues[1]
                remaining = inner.removeRange(innerRoom.range).trim()
                if (room.startsWith("B", ignoreCase = true) && room.contains('-')) {
                    floor = room.substringBefore('-').uppercase()
                }
            } else {
                // 末尾裸房号：`1号401`、`3号 602`、`2单元 502`、`二单元 601`、`3栋2单元502`。
                // 只移除末尾房号数字，完整保留前面的「号/单元/栋」（分隔符不计入切除范围）。
                val bareRoom = BARE_TRAILING_ROOM.find(inner)
                if (bareRoom != null) {
                    val digits = bareRoom.groupValues[1]
                    val value = digits.toIntOrNull()
                    if (value == null || value !in 2020..2035) {
                        room = digits
                        val digitStart = bareRoom.groups[1]?.range?.first ?: bareRoom.range.first
                        remaining = inner.substring(0, digitStart).trim()
                    }
                }
            }

            // 重复前缀去重：外括号左侧 vs 括号内剩余。
            val outerPrefix = rest.substring(0, outerStart).trim().trim('，', ',', '·', '-')
            val mergedLocation = mergeDuplicatePrefix(outerPrefix, remaining.trim())
            val after = rest.substring(outerEnd + 1).trim()
            rest = listOf(mergedLocation, after)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .replace(MULTI_SPACE, " ")
                .trim()
        }

        // 1) dashed room such as B1-105 / 2-301
        if (room == null) {
            val dashed = Regex("""([Bb]?\d{1,3}-\d{3,4})\s*$""").find(rest)
            if (dashed != null) {
                room = dashed.groupValues[1]
                rest = rest.substring(0, dashed.range.first).trim()
                if (room.startsWith("B", ignoreCase = true)) {
                    floor = room.substringBefore('-').uppercase()
                }
            }
        }

        // 2) room with 室/号房/房 suffix
        if (room == null) {
            roomSuffix.find(rest)?.let { match ->
                room = match.groupValues[1]
                rest = rest.substring(0, match.range.first).trim()
            }
        }

        // 3) bare trailing room digits: `3栋1804` / `B座702` / `2单元501`. Only 3-4 digit numbers
        //    in a plausible room range count, so building numbers (`12号院`, `3号楼`) stay in the
        //    location instead of being mistaken for rooms.
        if (room == null && buildingMarker.containsMatchIn(rest)) {
            trailingRoomDigits.find(rest)?.let { match ->
                val candidate = match.groupValues[1]
                val value = candidate.toIntOrNull()
                // 排除年份（2020..2035），避免把「2025」当成房号。
                if (value != null && value in 101..9999 && value !in 2020..2035) {
                    room = candidate
                    rest = rest.substring(0, match.range.first).trim()
                }
            }
        }

        // 4) floor phrase left in the remainder
        if (floor == null) {
            basementFloor.find(rest)?.let { match ->
                val digits = match.groupValues[1].ifBlank { match.groupValues[2] }
                if (digits.isNotBlank()) floor = "B$digits"
            }
            if (floor == null) {
                floorSuffix.find(rest)?.let { floor = it.groupValues[1] }
            }
        }
        if (floor != null) {
            rest = basementFloor.replace(rest, " ")
            rest = Regex("""(?<![\dA-Za-z])\d{1,3}\s*(?:楼|层|F|f)(?!\s*号)""").replace(rest, " ")
            rest = rest.replace(MULTI_SPACE, " ").trim().trim('，', ',', '。', '；', ';')
        }

        // 5) derive the floor from the leading digit of the room number (1804 → 1, 501 → 5)
        if (floor == null) floor = deriveFloorFromRoom(room)

        val location = rest
            .replace(MULTI_SPACE, " ")
            .trim()
            .trim('，', ',', '。', '；', ';', '（', '）', '(', ')')
            .takeIf { it.length in 1..60 }
        return AddressParts(
            location = location,
            floor = floor,
            roomNo = room,
            remarkHint = bracketNote,
        )
    }

    /** 用括号深度平衡扫描定位最外层括号区间（返回左右下标，含）。支持全角与半角混用。 */
    private fun findOuterBracket(value: String): Pair<Int, Int>? {
        var depth = 0
        var start = -1
        value.forEachIndexed { index, ch ->
            when (ch) {
                '（', '(' -> {
                    if (depth == 0) start = index
                    depth++
                }
                '）', ')' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) return start to index
                    }
                }
            }
        }
        return null
    }

    /**
     * 重复前缀去重：外括号左侧 `outerPrefix` 与括号内剩余 `innerRemainder`。
     * - innerRemainder 以 outerPrefix 开头 → 采用更完整的 innerRemainder；
     * - outerPrefix 是更细的楼栋（如 `松林东村-3号楼`）而 inner 是核心名 → 保留 outerPrefix；
     * - 否则拼接 `outerPrefix innerRemainder`。
     */
    private fun mergeDuplicatePrefix(outerPrefix: String, innerRemainder: String): String {
        val left = outerPrefix.trim()
        val right = innerRemainder.trim()
        if (left.isEmpty()) return right
        if (right.isEmpty()) return left
        if (right.startsWith(left)) return right
        if (left.startsWith(right)) return left
        // 比较核心名（剥掉末尾楼栋/号/单元等）判断是否为同一地名。
        val leftCore = CORE_NAME_SUFFIX.replace(left, "").trim()
        val rightCore = CORE_NAME_SUFFIX.replace(right, "").trim()
        if (leftCore.isNotEmpty() && rightCore.isNotEmpty() && rightCore == leftCore) {
            // 同核心名：left 更细就保留 left，否则用 right。
            return if (left.length >= right.length) left else right
        }
        return "$left $right"
    }

    private fun parseOrderNo(text: String): String? {
        orderLabel.find(text)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.let { return it.takeIf { value -> value.length in 2..32 } }
        longOrderDigits.find(text)?.groupValues?.getOrNull(1)?.let { raw ->
            val digits = raw.filter(Char::isDigit)
            if (digits.length in 6..32) return digits
        }
        hashOrder.find(text)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.let { return it.takeIf { value -> value.length in 2..32 } }
        return genericOrder.find(text)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.length in 3..32 }
            ?.takeIf { candidate ->
                // A bare short number after the word "订单" is usually a count, not an id.
                candidate.any { !it.isDigit() } || candidate.length >= 6
            }
    }

    private fun parsePhoneTail(text: String): String? =
        phoneTail.find(text)?.groupValues?.getOrNull(1)?.filter(Char::isDigit)
            ?: maskedPhone.find(text)?.groupValues?.getOrNull(1)
            ?: phoneNumber.find(text)?.value?.filter(Char::isDigit)?.takeLast(4)

    private fun parsePhoneExt(text: String): String? {
        extLabel.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        phoneWithDashExt.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun parseFloor(text: String): String? =
        floorLabel.find(text)?.groupValues?.getOrNull(1)?.filter(Char::isDigit)
            ?.takeIf { it.isNotBlank() }
            ?: basementFloor.find(text)?.let { match ->
                val digits = match.groupValues[1].ifBlank { match.groupValues[2] }
                if (digits.isBlank()) null else "B$digits"
            }
            ?: floorSuffix.find(text)?.groupValues?.getOrNull(1)

    private fun parseRoom(text: String): String? =
        roomLabel.find(text)?.groupValues?.getOrNull(1)
            ?.filterNot(Char::isWhitespace)
            ?.takeIf { it.isNotBlank() }
            ?: roomDashed.find(text)?.groupValues?.getOrNull(1)
            ?: roomSuffix.find(text)?.groupValues?.getOrNull(1)

    /**
     * 从房号推导楼层。规则（保守，不含数字或 1–2 位纯数字一律返回 null，绝不瞎猜）：
     * - `B1-105` / `b2-201` → `B1` / `B2`（横线前为「字母+数字」楼栋前缀，直接作楼层）
     * - `2-301` → `3`（横线前为纯数字时，取横线后房号段推导楼层）
     * - `1804` / `1203` / `2506` → `18` / `12` / `25`（4 位纯数字取前 2 位，范围 1..99）
     * - `0104` → `1`（前导零剥掉，楼层永远是纯十进制整数）
     * - `302` / `601` → `3` / `6`（3 位纯数字取前 1 位）
     * - `A502` → `5`（剥离字母前缀后按 3 位数字处理）
     * - `05` / `12` → null
     */
    fun deriveFloorFromRoom(room: String?): String? {
        val raw = room?.trim()?.filterNot(Char::isWhitespace) ?: return null
        if (raw.isEmpty()) return null

        // 1) 短横线分隔：B1-105 / b2-201 / 2-301
        val dashIndex = raw.indexOfFirst { it == '-' || it == '—' || it == '－' }
        if (dashIndex > 0 && dashIndex < raw.length - 1) {
            val left = raw.substring(0, dashIndex)
            val right = raw.substring(dashIndex + 1)
            if (letterDigitPrefix.matches(left)) return left.uppercase()
            // 其余（左侧纯数字 / 其它）一律用横线右侧房号段推导。
            return floorFromDigits(right)
        }

        // 2) 无短横线：按房号里的数字段推导（A502 → 502），floorFromDigits 内部自行滤出数字。
        return floorFromDigits(raw)
    }

    /** 数字房号段 → 楼层：4 位取前 2 位（1..99），3 位取前 1 位，其余 null。 */
    private fun floorFromDigits(segment: String?): String? {
        val digits = segment?.filter(Char::isDigit) ?: return null
        val prefix = when (digits.length) {
            4 -> digits.substring(0, 2)
            3 -> digits.substring(0, 1)
            else -> return null
        }
        // 经 Int 往返去掉 `0104` → `01` 的前导零；0 层不存在，一并排除。
        return prefix.toIntOrNull()?.takeIf { it in 1..99 }?.toString()
    }

    private fun deriveFloor(room: String?): String? = deriveFloorFromRoom(room)

    private fun parseGender(text: String): Gender? = when {
        maleWords.containsMatchIn(text) -> Gender.MALE
        femaleWords.containsMatchIn(text) -> Gender.FEMALE
        else -> null
    }

    /** Maps remark keywords to a delivery preference; most specific wins. */
    fun parseDelivery(text: String): DeliveryMethod? = when {
        Regex("""外卖柜|丰巢|快递柜|驿站|自提柜""").containsMatchIn(text) ->
            DeliveryMethod.LOCKER
        Regex("""下楼拿|下来拿|下楼取|下来取|下楼来拿""").containsMatchIn(text) ->
            DeliveryMethod.COME_DOWN
        Regex("""放门口|放鞋架|挂门把|门把手|放门边|放地上|送到门口|送至门口""")
            .containsMatchIn(text) -> DeliveryMethod.DOORSTEP
        Regex("""当面交|当面给|亲手交|当面""").containsMatchIn(text) ->
            DeliveryMethod.HAND_TO_HAND
        else -> null
    }

    /** Collects handling warnings verbatim so the rider can paste them into the note. */
    fun parseRemarkHint(text: String): String? {
        val hits = listOf(
            "别敲门", "不要敲门", "别按铃", "不要按铃", "家里有狗", "有恶犬",
            "电梯坏", "电梯维修", "轻点敲", "放门卫",
        ).filter { text.contains(it) }
        return hits.take(3).takeIf { it.isNotEmpty() }?.joinToString("、")
    }
}
