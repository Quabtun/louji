package com.quabtun.louji.data.ai

import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Tolerant extraction of the model's JSON object. Models routinely wrap JSON in an explanation
 * or a ```json fence; this parser finds the first balanced object and cleans every field.
 */
object AiJsonParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseExtractionResponse(rawContent: String): AiExtractedRecord? {
        val objectText = extractJsonObject(rawContent) ?: return null
        val root = runCatching {
            json.parseToJsonElement(objectText) as? JsonObject
        }.getOrNull() ?: return null

        val roomNo = text(root, "roomNo")?.take(24)
        val floor = text(root, "floor")?.take(12)
        val phoneDigits = text(root, "phoneTail")?.filter(Char::isDigit)
        return AiExtractedRecord(
            location = text(root, "location")?.replace(Regex("""\s+"""), " ")?.take(60),
            roomNo = roomNo,
            floor = floor,
            phoneTail = phoneDigits?.takeLast(4)?.takeIf { it.length == 4 },
            gender = parseGender(text(root, "gender")),
            noStairs = parseTriState(text(root, "noStairs")),
            doorIntact = parseTriState(text(root, "doorIntact")),
            canOpenFromAbove = parseTriState(text(root, "canOpenFromAbove")),
            willComeDown = parseTriState(text(root, "willComeDown")),
            trustList = parseTrustList(text(root, "trustList")),
            climbNote = text(root, "climbNote")?.take(300),
            remark = text(root, "remark")?.take(300),
        )
    }

    /** Scans for the first balanced `{...}` object, ignoring braces inside quoted strings. */
    internal fun extractJsonObject(raw: String): String? {
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false
        raw.forEachIndexed { index, char ->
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
                            return raw.substring(start, index + 1)
                        }
                    }
                }
            }
        }
        return null
    }

    private fun text(root: JsonObject, key: String): String? {
        val primitive = root[key] as? JsonPrimitive ?: return null
        if (primitive is JsonNull) return null
        return primitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun parseGender(raw: String?): Gender? = when (normalize(raw)) {
        "MALE", "男", "先生", "男士", "帅哥" -> Gender.MALE
        "FEMALE", "女", "女士", "小姐", "太太", "美女" -> Gender.FEMALE
        "UNKNOWN", "未知", "不确定" -> Gender.UNKNOWN
        else -> null
    }

    private fun parseTriState(raw: String?): TriState? = when (normalize(raw)) {
        "YES", "TRUE", "1", "是", "有", "免爬", "不用爬", "无需爬楼", "不需要爬楼",
        "电梯直达", "有电梯", "会", "会下来", "会下楼", "完好", "正常", "可开", "能开",
        "能从上面开" -> TriState.YES
        "NO", "FALSE", "0", "否", "无", "要爬", "需要爬", "需爬", "爬楼", "没电梯",
        "无电梯", "不会", "不会下来", "不会下楼", "损坏", "坏了", "不可开", "不能开",
        "不能从上面开" -> TriState.NO
        "UNKNOWN", "NULL", "未知", "不确定" -> TriState.UNKNOWN
        else -> null
    }

    private fun parseTrustList(raw: String?): TrustList? = when (normalize(raw)) {
        "WHITELIST", "WHITE", "白名单", "白", "正常", "可信", "TRUSTED" -> TrustList.WHITELIST
        "BLACKLIST", "BLACK", "黑名单", "黑", "雷区", "风险", "BLOCKED" -> TrustList.BLACKLIST
        else -> null
    }

    private fun normalize(raw: String?): String? = raw
        ?.trim()
        ?.uppercase(Locale.ROOT)
        ?.replace(" ", "")
        ?.replace("_", "")
        ?.takeIf { it.isNotEmpty() }
}

/** Visible for tests: flatten OpenAI content that may be a string or an array of text parts. */
internal fun aiContentText(content: kotlinx.serialization.json.JsonElement?): String? {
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
