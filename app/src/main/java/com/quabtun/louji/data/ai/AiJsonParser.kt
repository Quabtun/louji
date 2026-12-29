package com.quabtun.louji.data.ai

import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Tolerant extraction of the model's JSON object. Reasoning models wrap JSON in `<think>` blocks,
 * ```json fences and prose, use snake_case / Chinese / synonym keys, nest under `data`/`result` and
 * return arrays / numbers / booleans / "null"/"未知" literals. This parser tolerates all of them.
 */
object AiJsonParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private enum class Field {
        LOCATION, ROOM_NO, FLOOR, PHONE_TAIL, GENDER, NO_STAIRS,
        DOOR_INTACT, CAN_OPEN_FROM_ABOVE, WILL_COME_DOWN, TRUST_LIST, CLIMB_NOTE, REMARK,
        MAP_LANDMARKS,
    }

    /** Normalized alias -> field. Keys are lowercased with `_ - space` stripped. */
    private val aliases: Map<Field, List<String>> = mapOf(
        Field.LOCATION to listOf(
            "location", "address", "addr", "building", "community", "place",
            "小区", "地址", "位置", "楼栋",
        ),
        // 刻意排除 doorNo / 门牌号：街道门牌号（如「43号」）不能被误当成房号。
        Field.ROOM_NO to listOf("roomNo", "room", "roomNumber", "houseNo", "房号", "房间号"),
        Field.FLOOR to listOf("floor", "floorNo", "level", "story", "楼层", "层数"),
        Field.PHONE_TAIL to listOf("phoneTail", "tail", "phone", "mobileTail", "手机尾号", "尾号", "电话尾号"),
        Field.GENDER to listOf("gender", "sex", "性别"),
        Field.NO_STAIRS to listOf("noStairs", "freeClimb", "hasElevator", "elevator", "免爬", "不用爬楼", "无需爬楼", "有电梯"),
        Field.DOOR_INTACT to listOf("doorIntact", "doorOk", "doorStatus", "门是否完好", "门完好", "门状态"),
        Field.CAN_OPEN_FROM_ABOVE to listOf("canOpenFromAbove", "openFromAbove", "remoteOpen", "上面能否开门", "上面能开门", "楼上开门"),
        Field.WILL_COME_DOWN to listOf("willComeDown", "comeDown", "pickupDownstairs", "会下楼", "会下来拿", "是否下楼"),
        Field.TRUST_LIST to listOf("trustList", "listType", "blacklist", "名单", "黑白名单"),
        Field.CLIMB_NOTE to listOf("climbNote", "climbReason", "stairsNote", "爬楼说明", "爬楼原因", "为什么要爬楼"),
        Field.REMARK to listOf("remark", "note", "notes", "memo", "comment", "备注", "客户备注", "性格备注"),
        Field.MAP_LANDMARKS to listOf(
            "mapLandmarks", "landmarks", "nearbyLandmarks", "周边地标", "小地图地标",
        ),
    )

    /** 反向语义键：出现这些键表示「需要爬楼」，取反后才是 noStairs。 */
    private val reverseNoStairsAliases = listOf("needClimb", "needStairs", "climb", "要爬", "需要爬楼")

    fun parseExtractionResponse(rawContent: String): AiExtractedRecord? {
        var best: AiExtractedRecord? = null
        var bestScore = -1
        for (candidate in extractJsonCandidates(rawContent)) {
            val root = runCatching { json.parseToJsonElement(candidate) as? JsonObject }
                .getOrNull() ?: continue
            val record = buildRecord(unwrapNested(root))
            val score = record.nonNullFieldCount()
            if (score > bestScore) {
                best = record
                bestScore = score
            }
        }
        return best
    }

    /** Strips `<think>` blocks/tags, then collects every top-level balanced `{...}` object. */
    internal fun extractJsonCandidates(raw: String): List<String> {
        var text = THINK_CLOSED.replace(raw, " ")
        text = THINK_TAG.replace(text, " ")
        return extractBalancedObjects(text)
    }

    private fun extractBalancedObjects(text: String): List<String> {
        val result = mutableListOf<String>()
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false
        text.forEachIndexed { index, char ->
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                return@forEachIndexed
            }
            when (char) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = index
                    depth++
                }
                '}' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) {
                            result += text.substring(start, index + 1)
                            start = -1
                        }
                    }
                }
            }
        }
        return result
    }

    /** Unwraps a single wrapper key (`data`/`result`/`record`/`order`/`extracted` …) holding an object. */
    private fun unwrapNested(root: JsonObject): JsonObject {
        var current = root
        while (current.size == 1) {
            val only = current.values.firstOrNull() as? JsonObject ?: break
            current = only
        }
        return current
    }

    private fun buildRecord(root: JsonObject): AiExtractedRecord {
        val index = HashMap<String, JsonElement>()
        root.forEach { (key, element) -> index[normalizeKey(key)] = element }

        fun find(field: Field): Pair<String, JsonElement>? {
            aliases[field].orEmpty().forEach { alias ->
                index[normalizeKey(alias)]?.let { return normalizeKey(alias) to it }
            }
            return null
        }
        fun findReverse(aliases: List<String>): JsonElement? {
            aliases.forEach { alias ->
                index[normalizeKey(alias)]?.let { return it }
            }
            return null
        }

        val location = textValue(find(Field.LOCATION)?.second)?.let { collapseSpaces(it).take(60) }
        val roomNo = normalizeRoomNo(textValue(find(Field.ROOM_NO)?.second))?.take(24)
        val floor = normalizeFloor(textValue(find(Field.FLOOR)?.second))?.take(12)
        val phoneDigits = textValue(find(Field.PHONE_TAIL)?.second)?.filter(Char::isDigit)
        val phoneTail = phoneDigits?.takeLast(4)?.takeIf { it.length == 4 }

        val noStairs = resolveNoStairs(find(Field.NO_STAIRS), findReverse(reverseNoStairsAliases))
        val trustList = parseTrustList(
            find(Field.TRUST_LIST)?.second,
            matchedKey = find(Field.TRUST_LIST)?.first,
        )

        return AiExtractedRecord(
            location = location,
            roomNo = roomNo,
            floor = floor,
            phoneTail = phoneTail,
            gender = parseGender(textValue(find(Field.GENDER)?.second)),
            noStairs = noStairs,
            doorIntact = parseDoorStatus(textValue(find(Field.DOOR_INTACT)?.second)),
            canOpenFromAbove = parseDoorOpenOption(textValue(find(Field.CAN_OPEN_FROM_ABOVE)?.second)),
            willComeDown = parseTriState(textValue(find(Field.WILL_COME_DOWN)?.second)),
            trustList = trustList,
            climbNote = textValue(find(Field.CLIMB_NOTE)?.second)?.let { collapseSpaces(it).take(300) },
            remark = textValue(find(Field.REMARK)?.second)?.let { collapseSpaces(it).take(300) },
            mapLandmarks = parseLandmarks(find(Field.MAP_LANDMARKS)?.second),
        )
    }

    /** 小地图地标：接受字符串数组或逗号分隔字符串；过滤手机号/尾号/房号，最多 5 条。 */
    internal fun parseLandmarks(element: JsonElement?): List<String> {
        val rawItems = when (element) {
            null, is JsonNull -> emptyList()
            is JsonArray -> element.mapNotNull { part ->
                (part as? JsonPrimitive)?.let { sanitizeLiteral(primitiveText(it)) }
            }
            is JsonPrimitive -> {
                val text = sanitizeLiteral(primitiveText(element)) ?: ""
                text.split(',', '，', '、', ';', '；')
            }
            else -> emptyList()
        }
        return rawItems
            .mapNotNull { LocalPrivacyRedactor.stripPlaceholders(it) }
            .map { it.trim().take(20) }
            .filter { it.length in 2..20 }
            .filter { !LocalPrivacyRedactor.shouldBlockExternalMapSearch(it) }
            .distinct()
            .take(5)
    }

    /** noStairs 优先直键；缺失时用反向键（needClimb 等）取反。 */
    private fun resolveNoStairs(
        direct: Pair<String, JsonElement>?,
        reverseElement: JsonElement?,
    ): TriState? {
        if (direct != null) return parseTriState(textValue(direct.second))
        val reverse = textValue(reverseElement) ?: return null
        return when (parseTriState(reverse)) {
            TriState.YES -> TriState.NO
            TriState.NO -> TriState.YES
            else -> null
        }
    }

    /** 原语/数组 → 字符串；过滤 "null"/"无"/"未知" 等脏字面量。 */
    private fun textValue(element: JsonElement?): String? = when (element) {
        null -> null
        is JsonNull -> null
        is JsonPrimitive -> sanitizeLiteral(primitiveText(element))
        is JsonArray -> element.mapNotNull { part ->
            (part as? JsonPrimitive)?.let { sanitizeLiteral(primitiveText(it)) }
        }.joinToString("，").takeIf { it.isNotBlank() }
        else -> null
    }

    private fun primitiveText(primitive: JsonPrimitive): String? {
        if (primitive is JsonNull) return null
        return primitive.content.trim().takeIf { it.isNotEmpty() }
    }

    private fun sanitizeLiteral(value: String?): String? {
        if (value == null) return null
        val trimmed = value.trim()
        return if (trimmed.lowercase(Locale.ROOT) in NULL_LITERALS) null else trimmed
    }

    private fun collapseSpaces(value: String): String = value.replace(MULTI_SPACE_WS, " ").trim()

    private fun parseGender(raw: String?): Gender? = when (normalize(raw)) {
        "MALE", "男", "先生", "男士", "帅哥" -> Gender.MALE
        "FEMALE", "女", "女士", "小姐", "太太", "美女" -> Gender.FEMALE
        else -> null
    }

    private fun parseTriState(raw: String?): TriState? = when (normalize(raw)) {
        "YES", "TRUE", "1", "是", "有", "可以", "能", "好", "好的", "正常", "正常可用",
        "免爬", "不用爬", "无需爬", "无需爬楼", "不需要爬楼", "直达", "步梯无需",
        "会", "会下来", "会下楼", "下楼", "下来", "电梯直达", "有电梯",
        "完好", "可开", "能开", "能从上面开", "能开门", "可从上面开" -> TriState.YES
        "NO", "FALSE", "0", "否", "不可以", "不能", "坏", "损坏", "坏了", "有问题",
        "打不开", "开不了", "不可开", "不能开", "不能从上面开",
        "要爬", "需要爬", "需爬", "爬楼", "爬", "没电梯", "无电梯", "老小区无电梯",
        "需刷卡", "步梯", "不上楼", "不会", "不会下来", "不会下楼", "无" -> TriState.NO
        else -> null
    }

    /** 门状态：兼容旧库里直接存的 YES/NO 以及新枚举名。 */
    private fun parseDoorStatus(raw: String?): DoorStatus? = when (normalize(raw)) {
        "INTACT", "YES", "TRUE", "1", "完好", "正常", "门完好", "门没问题", "好", "好的" ->
            DoorStatus.INTACT
        "DAMAGED", "NO", "FALSE", "0", "损坏", "坏", "坏了", "门坏", "门损坏", "有问题" ->
            DoorStatus.DAMAGED
        "NO_DOOR", "NODOOR", "没有门", "没门", "无门", "开放式" -> DoorStatus.NO_DOOR
        else -> null
    }

    /** 开门情况：兼容旧库 YES/NO 与「门好但下来拿」。 */
    private fun parseDoorOpenOption(raw: String?): DoorOpenOption? = when (normalize(raw)) {
        "CAN_OPEN", "CANOPEN", "YES", "TRUE", "1",
        "能开门", "能开", "可开", "能从上面开", "可从上面开" -> DoorOpenOption.CAN_OPEN
        "CANNOT_OPEN", "CANNOTOPEN", "NO", "FALSE", "0",
        "不能开门", "不能开", "不可开", "打不开", "开不了", "不能从上面开" ->
            DoorOpenOption.CANNOT_OPEN
        "COME_DOWN", "COMEDOWN", "门好但下来拿", "门好下来拿", "下来拿", "下楼拿", "会下来拿" ->
            DoorOpenOption.COME_DOWN
        else -> null
    }

    private fun parseTrustList(element: JsonElement?, matchedKey: String?): TrustList? {
        val raw = textValue(element) ?: return null
        if (matchedKey != null && matchedKey == "blacklist") {
            return when (normalize(raw)) {
                "TRUE", "YES", "1", "是" -> TrustList.BLACKLIST
                "FALSE", "NO", "0", "否" -> TrustList.WHITELIST
                else -> null
            }
        }
        return when (normalize(raw)) {
            "WHITELIST", "WHITE", "白名单", "白", "正常", "可信", "TRUSTED" -> TrustList.WHITELIST
            "BLACKLIST", "BLACK", "黑名单", "黑", "雷区", "风险", "BLOCKED" -> TrustList.BLACKLIST
            else -> null
        }
    }

    private fun normalize(raw: String?): String? = raw
        ?.trim()
        ?.uppercase(Locale.ROOT)
        ?.replace(" ", "")
        ?.replace("_", "")
        ?.takeIf { it.isNotEmpty() }

    private fun normalizeKey(key: String): String =
        key.lowercase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "")

    private fun AiExtractedRecord.nonNullFieldCount(): Int = listOf(
        location, roomNo, floor, phoneTail, gender, noStairs, doorIntact,
        canOpenFromAbove, willComeDown, trustList, climbNote, remark,
    ).count { it != null }

    private val NULL_LITERALS = setOf(
        "", "null", "nil", "none", "n/a", "无", "暂无", "未知", "不确定", "不详", "-", "--",
    )

    private val THINK_CLOSED = Regex("""(?is)<think>[\s\S]*?</think>""")
    private val THINK_TAG = Regex("""(?i)</?think>""")
}

/** Visible for tests: flatten OpenAI content that may be a string or an array of text parts. */
internal fun aiContentText(content: JsonElement?): String? {
    return when (content) {
        is JsonPrimitive -> content.contentOrNull
        is JsonArray -> content.mapNotNull { part ->
            when (part) {
                is JsonPrimitive -> part.contentOrNull
                is JsonObject -> (part["text"] as? JsonPrimitive)?.contentOrNull
                else -> null
            }
        }.joinToString("").takeIf { it.isNotBlank() }
        else -> null
    }
}

/** 楼层归一化：6F/6楼/6层/第6层 → 6；B1/负1层/负一层/地下1层/地下一层 → B1；中文楼层 → 数字。 */
internal fun normalizeFloor(raw: String?): String? {
    if (raw == null) return null
    val value = raw.trim()
    if (value.isEmpty()) return null

    // 地下室：B1 / b1 / 负1层 / 负一层 / 地下1层 / 地下一层
    if (BASEMENT_PREFIX.containsMatchIn(value) ||
        BASEMENT_CN_HINT.containsMatchIn(value)
    ) {
        val digits = DIGITS_1_3.find(value)?.value
        return "B" + (digits ?: "1")
    }

    // 带楼层后缀的阿拉伯数字：6F / 6楼 / 6层 / 第6层
    FLOOR_SUFFIX_ARABIC.find(value)?.let {
        return it.groupValues[1]
    }

    // 纯中文楼层：一楼 ~ 二十楼 / 六层 / 十八楼
    if (value.none { it.isDigit() } && CJK_CHAR.containsMatchIn(value)) {
        return chineseFloorToArabic(value)
    }

    // 其余（纯数字/已有格式）原样返回，截断交给上层 take。
    return value
}

/** 房号归一化：去除尾部多余 室/房/户（1804室 → 1804），保留 A502 / 2-301。 */
internal fun normalizeRoomNo(raw: String?): String? {
    if (raw == null) return null
    val value = raw.trim()
    if (value.isEmpty()) return null
    return value.replace(ROOM_TRAILING_SUFFIX, "").trim().takeIf { it.isNotEmpty() }
}

// 楼层/房号归一化热路径正则（文件级预编译，避免每次调用构造；pattern 与原内联逐字符一致）。
private val MULTI_SPACE_WS = Regex("""\s+""")
private val BASEMENT_PREFIX = Regex("""(?i)^(?:B|负|地下|下)""")
private val BASEMENT_CN_HINT = Regex("""负一|地下一|下一""")
private val DIGITS_1_3 = Regex("""\d{1,3}""")
private val FLOOR_SUFFIX_ARABIC = Regex("""^第?\s*(\d{1,3})\s*(?:层|楼|F|f)$""")
private val CJK_CHAR = Regex("""[\u4e00-\u9fa5]""")
private val ROOM_TRAILING_SUFFIX = Regex("""[室房户]+$""")

private val CHINESE_DIGITS = mapOf(
    '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
    '六' to 6, '七' to 7, '八' to 8, '九' to 9,
)

/** 中文楼层 → 阿拉伯数字：一楼→1，六楼→6，十八楼→18，二十三→23。 */
internal fun chineseFloorToArabic(raw: String): String? {
    val core = raw.trim()
        .removeSuffix("楼").removeSuffix("层").removeSuffix("F").removeSuffix("f").trim()
    if (core.isEmpty()) return null
    return when {
        core.length == 1 -> CHINESE_DIGITS[core[0]]?.toString()
        core == "十" -> "10"
        core.startsWith("十") -> {
            val ones = CHINESE_DIGITS.getOrElse(core.getOrElse(1) { ' ' }) { 0 }
            (10 + ones).toString()
        }
        core.endsWith("十") -> CHINESE_DIGITS[core[0]]?.times(10)?.toString()
        core.length == 3 && core[1] == '十' -> {
            val tens = CHINESE_DIGITS[core[0]]
            val ones = CHINESE_DIGITS[core[2]]
            if (tens != null && ones != null) (tens * 10 + ones).toString() else null
        }
        else -> null
    }
}
