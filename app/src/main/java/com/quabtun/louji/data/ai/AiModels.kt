package com.quabtun.louji.data.ai

import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.RecordDraft
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import com.quabtun.louji.util.ClipboardOrderParser
import com.quabtun.louji.util.ParsedOrder
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.util.Locale

/** One-tap OpenAI-compatible provider preset. Kept pure so settings can render without Android. */
data class AiProviderPreset(
    val id: String,
    val name: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val defaultVision: Boolean,
) {
    companion object {
        const val CUSTOM_ID = "custom"

        val all: List<AiProviderPreset> = listOf(
            AiProviderPreset(
                id = "deepseek",
                name = "DeepSeek",
                defaultBaseUrl = "https://api.deepseek.com/v1",
                defaultModel = "deepseek-chat",
                defaultVision = false,
            ),
            AiProviderPreset(
                id = "qwen",
                name = "通义千问",
                defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
                defaultModel = "qwen-plus",
                defaultVision = false,
            ),
            AiProviderPreset(
                id = "glm",
                name = "智谱 GLM",
                defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
                defaultModel = "glm-4-flash",
                defaultVision = false,
            ),
            AiProviderPreset(
                id = "kimi",
                name = "Kimi",
                defaultBaseUrl = "https://api.moonshot.cn/v1",
                defaultModel = "moonshot-v1-8k",
                defaultVision = false,
            ),
            AiProviderPreset(
                id = "openai",
                name = "OpenAI",
                defaultBaseUrl = "https://api.openai.com/v1",
                defaultModel = "gpt-4o-mini",
                defaultVision = false,
            ),
            AiProviderPreset(
                id = CUSTOM_ID,
                name = "自定义",
                defaultBaseUrl = "",
                defaultModel = "",
                defaultVision = false,
            ),
        )

        fun byId(id: String): AiProviderPreset =
            all.firstOrNull { it.id == id } ?: all.last()
    }
}

/**
 * UI-safe AI state. It deliberately carries no plaintext key: only [hasApiKey] and a masked
 * suffix hint ever leave [SecureKeyStore].
 */
data class AiLlmConfig(
    val enabled: Boolean = false,
    val providerId: String = AiProviderPreset.CUSTOM_ID,
    val baseUrl: String = "",
    val model: String = "",
    val supportsVision: Boolean = false,
    val hasApiKey: Boolean = false,
    val apiKeyHint: String = "",
) {
    val provider: AiProviderPreset get() = AiProviderPreset.byId(providerId)
    val readyForNetwork: Boolean
        get() = enabled && hasApiKey && baseUrl.isNotBlank() && model.isNotBlank()
}

/** Pure URL gate used by the settings UI and by every outbound AI request. */
object AiUrlValidator {
    private const val MAX_URL_LENGTH = 2_048

    private val ipv4Pattern = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")
    private val domainLabel = Regex("""^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$""")

    /** Returns null when [raw] is safe, otherwise a short rider-readable reason. */
    fun validateBaseUrl(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return "请填写 Base URL"
        if (value.length > MAX_URL_LENGTH) return "Base URL 过长"
        if (!value.startsWith("https://", ignoreCase = true)) {
            return "Base URL 必须以 https:// 开头"
        }
        val uri = runCatching { URI(value) }.getOrNull()
            ?: return "Base URL 格式不正确"
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return "Base URL 必须以 https:// 开头"
        }
        if (uri.rawUserInfo != null) return "Base URL 不能包含账号信息"
        if (uri.rawQuery != null || uri.rawFragment != null) {
            return "Base URL 不能包含查询参数或片段"
        }
        if (uri.port !in -1..65_535) return "端口号不正确"
        val host = uri.host?.trim()?.removeSurrounding("[", "]")
            ?.lowercase(Locale.ROOT)
            ?.trimEnd('.')
            ?.takeIf { it.isNotEmpty() }
            ?: return "Base URL 缺少有效域名"

        if (host == "localhost" || host.endsWith(".localhost")) {
            return "不允许使用本机地址"
        }
        if (host == "metadata" || host == "metadata.google.internal") {
            return "不允许使用云元数据地址"
        }
        if (host.contains(':')) return validateIpv6(host)
        if (ipv4Pattern.matches(host)) return validateIpv4(host)
        return validateDomain(host)
    }

    /**
     * Appends the OpenAI-compatible endpoint once. A full `/chat/completions` URL is accepted
     * as-is so pasting the endpoint into the field does not produce a doubled path.
     */
    fun chatCompletionsUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
            trimmed
        } else {
            "$trimmed/chat/completions"
        }
    }

    private fun validateIpv4(host: String): String? {
        val parts = host.split('.')
        if (parts.any { it.length > 1 && it.startsWith('0') }) {
            return "IP 地址不能使用前导零"
        }
        val octets = parts.map { it.toIntOrNull() ?: return "IP 地址格式不正确" }
        if (octets.any { it !in 0..255 }) return "IP 地址格式不正确"
        val a = octets[0]
        val b = octets[1]
        val blocked = when {
            a == 0 -> true // "this network"
            a == 10 -> true // private
            a == 127 -> true // loopback
            a == 169 && b == 254 -> true // link-local + cloud metadata
            a == 172 && b in 16..31 -> true // private
            a == 192 && b == 168 -> true // private
            a == 100 && b in 64..127 -> true // carrier-grade NAT
            a == 198 && b in 18..19 -> true // benchmarking
            a == 192 && b == 0 -> true // IETF protocol assignments
            a == 192 && b == 0 && octets[2] == 2 -> true // TEST-NET-1
            a == 198 && b == 51 && octets[2] == 100 -> true // TEST-NET-2
            a == 203 && b == 0 && octets[2] == 113 -> true // TEST-NET-3
            a >= 224 -> true // multicast / reserved / broadcast
            else -> false
        }
        return if (blocked) "不允许使用内网、环回或保留地址" else null
    }

    private fun validateIpv6(host: String): String? {
        val value = host.lowercase(Locale.ROOT)
        if (value == "::" || value == "::1") return "不允许使用本机地址"
        if (value.startsWith("fe80:") || value.startsWith("fec0:")) {
            return "不允许使用内网或链路本地地址"
        }
        if (value.startsWith("fc") || value.startsWith("fd")) {
            return "不允许使用内网地址"
        }
        if (value.startsWith("ff")) return "不允许使用组播地址"
        if (value.startsWith("2001:db8:")) return "不允许使用保留地址"
        if (value.startsWith("64:ff9b:") || value.startsWith("2002:")) {
            return "不允许使用保留或地址转换网段"
        }
        // Parse the full literal too: compressed IPv4-mapped and less common IPv6 forms must
        // not sneak past the string prefixes above.
        val address = runCatching { InetAddress.getByName(value) }.getOrNull()
            ?: return "IPv6 地址格式不正确"
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return "不允许使用本机、内网或保留地址"
        }
        if (address is Inet4Address) {
            val ipv4 = address.hostAddress ?: return "IPv6 地址格式不正确"
            return validateIpv4(ipv4)
        }
        val bytes = address.address
        if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xff
            if ((first and 0xfe) == 0xfc) return "不允许使用内网地址"
        }
        return null
    }

    private fun validateDomain(host: String): String? {
        if (!host.contains('.')) return "请填写完整域名（例如 api.example.com）"
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { label -> !domainLabel.matches(label) }) {
            return "Base URL 域名格式不正确"
        }
        val tld = labels.last()
        if (tld.length < 2 || tld.all { it.isDigit() }) {
            return "Base URL 域名格式不正确"
        }
        return null
    }
}

/** Structured output from the model. Missing values stay null; nothing is invented here. */
data class AiExtractedRecord(
    val location: String? = null,
    val roomNo: String? = null,
    val floor: String? = null,
    val phoneTail: String? = null,
    val gender: Gender? = null,
    val noStairs: TriState? = null,
    val doorIntact: DoorStatus? = null,
    val canOpenFromAbove: DoorOpenOption? = null,
    val willComeDown: TriState? = null,
    val trustList: TrustList? = null,
    val climbNote: String? = null,
    val remark: String? = null,
    /** 小地图周边公开地标（只用于地图交叉校验，不写数据库）。 */
    val mapLandmarks: List<String> = emptyList(),
) {
    /**
     * Maps the model output into the app draft. The floor follows the room number when the model
     * omitted it; stairs default to the project's "要爬楼" rule.
     */
    fun toRecordDraft(defaultTrustList: TrustList): RecordDraft {
        val room = roomNo?.trim()?.take(24).orEmpty()
        val resolvedFloor = floor?.trim()?.take(12)?.takeIf { it.isNotEmpty() }
            ?: ClipboardOrderParser.deriveFloorFromRoom(room).orEmpty()
        return RecordDraft(
            location = location?.trim()?.take(60).orEmpty(),
            roomNo = room,
            floor = resolvedFloor,
            phoneTail = phoneTail?.filter(Char::isDigit)?.takeLast(4).orEmpty(),
            gender = gender ?: Gender.UNKNOWN,
            noStairs = noStairs ?: TriState.NO,
            doorIntact = doorIntact ?: DoorStatus.UNKNOWN,
            canOpenFromAbove = canOpenFromAbove ?: DoorOpenOption.UNKNOWN,
            willComeDown = willComeDown ?: TriState.UNKNOWN,
            trustList = trustList ?: defaultTrustList,
            climbNote = climbNote?.trim()?.take(300).orEmpty(),
            remark = remark?.trim()?.take(300).orEmpty(),
        )
    }

    /** Compatibility view for the existing local-parse fill path. */
    fun toParsedOrder(): ParsedOrder {
        val room = roomNo?.trim()?.take(24)
        val resolvedFloor = floor?.trim()?.take(12)?.takeIf { it.isNotEmpty() }
            ?: ClipboardOrderParser.deriveFloorFromRoom(room)
        return ParsedOrder(
            location = location?.trim()?.take(60)?.takeIf { it.isNotEmpty() },
            floor = resolvedFloor,
            roomNo = room?.takeIf { it.isNotEmpty() },
            phoneTail = phoneTail?.filter(Char::isDigit)?.takeLast(4)
                ?.takeIf { it.length == 4 },
            gender = gender,
            remarkHint = remark?.trim()?.take(300)?.takeIf { it.isNotEmpty() },
        )
    }

    /** True when the model returned at least one field that can guide a record. */
    fun hasUsableFields(): Boolean =
        !location.isNullOrBlank() ||
            !roomNo.isNullOrBlank() ||
            !floor.isNullOrBlank() ||
            !phoneTail.isNullOrBlank() ||
            !remark.isNullOrBlank() ||
            !climbNote.isNullOrBlank() ||
            gender != null ||
            noStairs != null ||
            doorIntact != null ||
            canOpenFromAbove != null ||
            willComeDown != null
}

sealed interface AiTestResult {
    data class Success(val latencyMs: Long) : AiTestResult
    data class Failure(val message: String) : AiTestResult
}

sealed interface AiAnalyzeOutcome {
    data object NotConfigured : AiAnalyzeOutcome
    data class Success(val extracted: AiExtractedRecord) : AiAnalyzeOutcome
    data class Failed(val reason: String) : AiAnalyzeOutcome
}

sealed interface AiTestUiState {
    data object Idle : AiTestUiState
    data object Testing : AiTestUiState
    data class Success(val latencyMs: Long) : AiTestUiState
    data class Failure(val message: String) : AiTestUiState
}

sealed interface AiIngestUiState {
    data object Idle : AiIngestUiState
    data object Analyzing : AiIngestUiState
    data class Saved(
        val recordId: Long,
        val label: String,
        val warning: String? = null,
    ) : AiIngestUiState
    data class DuplicateFound(val recordId: Long, val label: String) : AiIngestUiState
    data class Failed(val message: String) : AiIngestUiState
}
