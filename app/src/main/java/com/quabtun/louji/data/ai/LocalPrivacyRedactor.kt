package com.quabtun.louji.data.ai

import com.quabtun.louji.util.ClipboardOrderParser

/**
 * 本地出站脱敏引擎与出站安全门禁。纯 Kotlin（无 Android 依赖），供云端 AI 出站、日志落盘、
 * 地图搜索、外部导航等所有可能离开本机的环节统一调用。
 *
 * 铁律：本地临时提取的 [RedactionResult.localPhoneTail] 只存活于单次调用的方法栈内存中，
 * 调用结束即销毁；绝不写入日志、DataStore 或上传。
 */
object LocalPrivacyRedactor {

    data class RedactionResult(
        val redactedText: String,
        val localPhoneTail: String?,
        val redactedCount: Int,
    )

    /** 云端 AI 出站前强制调用的完整脱敏管线。 */
    fun redactForCloud(rawText: String): RedactionResult {
        // 第一步：本地提取 4 位尾号（先复用 ClipboardOrderParser，再依次回退到
        // 完整/掩码手机号后 4 位与「尾号 xxxx」标签），仅存活于本次方法栈，绝不外发。
        val parsedTail = ClipboardOrderParser.parse(rawText).phoneTail
            ?.filter(Char::isDigit)
            ?.takeLast(4)
            ?.takeIf { it.length == 4 }
        val localPhoneTail = parsedTail
            ?: PHONE_SEPARATED.find(rawText)
                ?.value
                ?.filter(Char::isDigit)
                ?.takeLast(4)
                ?.takeIf { it.length == 4 }
            ?: MASKED_PHONE.find(rawText)
                ?.value
                ?.filter(Char::isDigit)
                ?.takeLast(4)
                ?.takeIf { it.length == 4 }
            ?: PHONE_TAIL_LABEL.find(rawText)
                ?.groupValues
                ?.getOrNull(2)
                ?.filter(Char::isDigit)
                ?.takeLast(4)
                ?.takeIf { it.length == 4 }

        val counter = IntArray(1)
        val redacted = redactCore(rawText, counter)
        return RedactionResult(
            redactedText = redacted,
            localPhoneTail = localPhoneTail,
            redactedCount = counter[0],
        )
    }

    /**
     * 最终出站熔断断言：请求体发出前对整个 JSON 做二次扫描，发现任何明文敏感痕迹即返回 true。
     */
    fun containsBlockedOutboundSecret(payload: String): Boolean = BLOCKED_PATTERNS.any {
        it.containsMatchIn(payload)
    }

    /** 云端响应本地清洗 + 本地尾号安全回填。 */
    fun sanitizeExtractedRecord(
        extracted: AiExtractedRecord,
        localPhoneTail: String?,
    ): AiExtractedRecord {
        val tail = localPhoneTail
            ?.filter(Char::isDigit)
            ?.takeLast(4)
            ?.takeIf { it.length == 4 }
            ?: extracted.phoneTail
                ?.filter(Char::isDigit)
                ?.takeLast(4)
                ?.takeIf { it.length == 4 }
        return extracted.copy(
            location = cleanField(extracted.location),
            roomNo = cleanField(extracted.roomNo),
            floor = cleanField(extracted.floor),
            climbNote = cleanField(extracted.climbNote),
            remark = cleanField(extracted.remark),
            phoneTail = tail,
        )
    }

    /** 日志与异常消息脱敏：先压平换行防日志伪造，再跑完整脱敏规则。 */
    fun redactForLog(message: String): String {
        var text = message.replace('\r', ' ').replace('\n', ' ')
        // URL 中的 user:pass@ 与 ?key= / ?token= 查询参数先独立处理。
        text = URL_CREDENTIALS.replace(text) { match ->
            "${match.groupValues[1]}[REDACTED_CREDENTIALS]@"
        }
        text = URL_QUERY_SECRET.replace(text) { match ->
            "${match.groupValues[1]}[REDACTED_PARAM]"
        }
        return redactCore(text, IntArray(1))
    }

    /**
     * 高德 Inputtips 隐私门禁：包含手机号/尾号/房号/证件/凭据或个人台账关键词时禁止发往云端，
     * 本地记录筛选不受影响。
     *
     * 地址样式（小区/路名 + 楼栋/门牌）必须放行：精确寻址依赖这些公开地名，过度拦截会让
     * 「清风巷 43号」只能命中街道中心。房号结构（401房/1804室/3栋1804）仍一律拦截。
     */
    fun shouldBlockExternalMapSearch(keyword: String): Boolean {
        val value = keyword.trim()
        if (value.length < 2) return true
        // 1) 显式凭据/联系方式结构：一律拦截。
        if (PLAIN_PHONE_ONLY.containsMatchIn(value) ||
            PHONE_SEPARATED.containsMatchIn(value) ||
            MASKED_PHONE.containsMatchIn(value) ||
            PHONE_TAIL_LABEL.containsMatchIn(value) ||
            ID_CARD.containsMatchIn(value) ||
            EMAIL.containsMatchIn(value) ||
            KEY_PREFIX.containsMatchIn(value) ||
            SERVICE_PHONE.containsMatchIn(value)
        ) {
            return true
        }
        // 2) 台账业务词（尾号/房号/备注/黑名单/门坏…）与独立性别称呼一票否决。
        if (PRIVACY_KEYWORDS.any { value.contains(it) }) return true
        if (GENDER_LABEL_KEYWORD.containsMatchIn(value)) return true
        // 3) 房号结构（401房 / 1804室 / 3栋1804）属于隐私，即使带小区名也不外发。
        if (ROOM_NO_STRUCTURE.containsMatchIn(value)) return true
        // 4) 地址样式放行：公开路名/小区名 + 楼栋/门牌，是精准寻址的必要输入。
        if (looksLikeAddressQuery(value)) return false
        // 5) 其余按原严格规则：纯数字或数字占比过高（疑似房号/编号）一律拦截。
        if (value.all { it.isDigit() }) return true
        val digits = value.count { it.isDigit() }
        val digitRatio = digits.toFloat() / value.length.toFloat()
        return digitRatio > 0.6f && THREE_PLUS_DIGITS.containsMatchIn(value)
    }

    /** 地址样式判定：强地名特征（路/街/巷/小区…）或「≥2 个汉字 + 弱门牌特征」。 */
    private fun looksLikeAddressQuery(value: String): Boolean {
        if (STRONG_ADDRESS_TOKENS.any { value.contains(it) }) return true
        val cjkCount = value.count { it in '\u4e00'..'\u9fa5' }
        return cjkCount >= 2 && WEAK_ADDRESS_TOKENS.any { value.contains(it) }
    }

    /** 外部导航目的地清洗：去除手机号/尾号/门禁密码/脱敏标记；清洗后为空则回退「目的地」。 */
    fun sanitizeExternalDestinationName(name: String?): String {
        if (name.isNullOrBlank()) return FALLBACK_DESTINATION
        var text = redactCore(name, IntArray(1))
        text = PLACEHOLDER_TOKEN.replace(text, "")
        text = text.replace(MULTI_SPACE, " ")
            .trim()
            .trim('，', ',', '。', '；', ';', '：', ':')
        return text.ifBlank { FALLBACK_DESTINATION }.take(60)
    }

    /**
     * 剥离地标文本中的脱敏占位符（`[NAME]`/`[TAIL]` 等），避免标记残留到小地图参照。
     * 占位符替换为空格再收敛空白，防止两侧文字硬拼接。
     */
    fun stripPlaceholders(value: String?): String? {
        if (value == null) return null
        val stripped = PLACEHOLDER_TOKEN.replace(value, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
        return stripped.takeIf { it.isNotEmpty() }
    }

    // ---------------------------------------------------------------------------------------------
    // 核心脱敏管线：先高危凭据/技术敏感项，再客户 PII（长数字结构优先，避免子串误伤）。
    // ---------------------------------------------------------------------------------------------
    private fun redactCore(input: String, counter: IntArray): String {
        var text = input
        text = redact(text, PRIVATE_KEY_BLOCK, counter) { "[REDACTED_PRIVATE_KEY]" }
        text = redact(text, BEARER_TOKEN, counter) { "Bearer [REDACTED_TOKEN]" }
        text = redact(text, KEY_PREFIX, counter) { "[REDACTED_KEY]" }
        text = redact(text, DATABASE_URI, counter) { "[REDACTED_URI]" }
        text = redact(text, KEY_VALUE_SECRET, counter) { "[REDACTED_SECRET]" }
        text = redact(text, LOCAL_ABSOLUTE_PATH, counter) { "[LOCAL_PATH]" }
        text = redact(text, LOCAL_IP, counter) { "[LOCAL_IP]" }
        text = redact(text, ID_CARD, counter) { "[ID_CARD]" }
        text = redact(text, BANK_CARD, counter) { match ->
            if (match.value.count { it.isDigit() } in 16..19) {
                "[BANK_CARD]"
            } else {
                counter[0]--
                match.value
            }
        }
        text = redact(text, EMAIL, counter) { "[EMAIL]" }
        text = redact(text, PHONE_SEPARATED, counter) { "[PHONE]" }
        text = redact(text, MASKED_PHONE, counter) { "[PHONE]" }
        text = redact(text, SERVICE_PHONE, counter) { "[PHONE]" }
        text = redact(text, LANDLINE, counter) { "[PHONE]" }
        text = redact(text, PHONE_TAIL_LABEL, counter) { match ->
            "${match.groupValues[1]}[TAIL]"
        }
        text = redact(text, COURIER_ORDER_NO, counter) { "[ORDER_NO]" }
        text = redact(text, ORDER_LABEL, counter) { "[ORDER_NO]" }
        text = redact(text, LONG_DIGIT_RUN, counter) { "[ORDER_NO]" }
        text = redact(text, ACCESS_CODE_LABEL, counter) { match ->
            "${match.groupValues[1]} [ACCESS_CODE]"
        }
        text = redact(text, CUSTOMER_NAME_WITH_SALUTATION, counter) { match ->
            "${match.groupValues[1]}：[NAME]${match.groupValues[3]}"
        }
        text = redact(text, CUSTOMER_NAME_PLAIN, counter) { match ->
            val candidate = match.groupValues[2]
            if (looksLikeInstruction(candidate)) {
                // 非人名配送/状态/指令词（如「客户：会下楼拿」「顾客：放门口别敲门」）保持原文，
                // 以便 AI 后续正确提取 willComeDown / remark。
                counter[0]--
                match.value
            } else {
                "${match.groupValues[1]}：[NAME]"
            }
        }
        return text
    }

    /**
     * 语义保护：候选词含明显非人名的配送/状态/指令字时视为业务句，不做姓名脱敏。
     */
    private fun looksLikeInstruction(candidate: String): Boolean =
        candidate.any { it in NON_NAME_CHARS }

    private fun redact(
        text: String,
        regex: Regex,
        counter: IntArray,
        replacement: (MatchResult) -> String,
    ): String = regex.replace(text) { match ->
        counter[0]++
        replacement(match)
    }

    private fun cleanField(raw: String?): String? {
        if (raw == null) return null
        // 占位符替换为空格而非空串，避免占位符两侧字符直接粘连出不存在的词。
        var cleaned = PLACEHOLDER_TOKEN.replace(raw, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
        // 修剪脱敏残留的孤立标点（开头/结尾的 ：,、 等）。
        cleaned = cleaned.trim('：', ':', '，', ',', '、', '。', '；', ';', '·', '|', '-')
        // 去除尾部悬挂的标签（如脱敏后只剩「收件人：」「尾号：」）。
        cleaned = DANGLING_LABEL.replace(cleaned, " ")
        cleaned = cleaned.trim('：', ':', '，', ',', '、', '。', '；', ';', '·', '|', '-')
        return cleaned.trim().takeIf { it.isNotEmpty() }
    }

    // ---------------------------------------------------------------------------------------------
    // 规则表
    // ---------------------------------------------------------------------------------------------
    private val PRIVATE_KEY_BLOCK = Regex(
        """-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----""",
    )
    private val BEARER_TOKEN = Regex(
        """(?i)\bBearer\s+[A-Za-z0-9._\-+/=]{8,}""",
    )
    private val KEY_PREFIX = Regex(
        """(?i)\b(?:sk-[A-Za-z0-9_\-]{12,}|gh[pousr]_[A-Za-z0-9]{16,}|AIza[0-9A-Za-z\-_]{20,}|AKIA[0-9A-Z]{16}|xox[baprs]-[A-Za-z0-9\-]{10,})""",
    )
    private val DATABASE_URI = Regex(
        """(?i)\b(?:jdbc:|mongodb(?:\+srv)?://|postgres(?:ql)?://|mysql://|redis://)\S+""",
    )
    private val KEY_VALUE_SECRET = Regex(
        """(?i)\b(?:api[_-]?key|secret|token|password|passwd|access[_-]?key)\s*[:=]\s*["']?(?!\[)[^\s"'，,。;；]{4,}["']?""",
    )
    private val LOCAL_ABSOLUTE_PATH = Regex(
        """(?:/(?:data|storage|sdcard|Users|home)/[^\s，,。;；"']+|[A-Za-z]:\\[^\s，,。;；"']+)""",
    )
    private val LOCAL_IP = Regex(
        """(?<!\d)(?:10(?:\.\d{1,3}){3}|127(?:\.\d{1,3}){3}|192\.168(?:\.\d{1,3}){2}|172\.(?:1[6-9]|2\d|3[01])(?:\.\d{1,3}){2}|169\.254(?:\.\d{1,3}){2})(?!\d)""",
    )
    private val ID_CARD = Regex(
        """(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[0-9Xx](?!\d)""",
    )
    private val BANK_CARD = Regex(
        """(?<!\d)(?:\d{4}[\s-]?){3,4}\d{1,4}(?!\d)""",
    )
    private val EMAIL = Regex(
        """[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""",
    )
    private val PLAIN_PHONE_ONLY = Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")
    private val PHONE_SEPARATED = Regex(
        """(?<!\d)(?:\+86[\s-]*)?1[3-9]\d(?:[\s-]?)\d{4}(?:[\s-]?)\d{4}(?!\d)""",
    )
    private val MASKED_PHONE = Regex(
        """(?<!\d)1[3-9]\d{0,2}[*＊×xX•·]{2,8}\d{4}(?!\d)""",
    )
    private val SERVICE_PHONE = Regex("""(?<!\d)400-?\d{7,8}(?!\d)""")
    private val LANDLINE = Regex("""(?<![\d-])0\d{2,3}-?\d{7,8}(?!\d)""")
    private val PHONE_TAIL_LABEL = Regex(
        """(尾号|后四位|尾数)\s*[:：]?\s*(\d{3,4})""",
    )
    private val COURIER_ORDER_NO = Regex(
        """(?i)\b(?:SF|YT|YD|ZT|STO|JD|JT|EMS|DB)\d{10,20}\b""",
    )
    private val ORDER_LABEL = Regex(
        """(订单号|运单号|单号|流水号)\s*[:：]?\s*[A-Za-z0-9\-]{8,}""",
    )
    private val LONG_DIGIT_RUN = Regex("""(?<!\d)\d{12,}(?!\d)""")
    private val ACCESS_CODE_LABEL = Regex(
        """(门禁|密码|开锁码|大门密码|取件码|取餐码)\s*[:：#]?\s*[0-9*#]{3,12}""",
    )
    private val CUSTOMER_NAME_WITH_SALUTATION = Regex(
        """(收件人|收货人|联系人|顾客|客户|下单人)\s*[:：]\s*([\u4e00-\u9fa5]{1,4})(先生|女士|小姐|太太|帅哥|美女)""",
    )
    private val CUSTOMER_NAME_PLAIN = Regex(
        """(收件人|收货人|联系人|顾客|客户|下单人)\s*[:：]\s*([\u4e00-\u9fa5]{1,4})""",
    )

    private val URL_CREDENTIALS = Regex("""(?i)(://)[^\s/@:]+:[^\s/@]+@""")
    private val URL_QUERY_SECRET = Regex(
        """(?i)([?&](?:key|token|apikey|api_key|access_token)=)[^&\s"'，,。;；]+""",
    )

    /** 连续空白收敛（对象级预编译，热路径复用）。 */
    private val MULTI_SPACE = Regex("""\s+""")

    /** 连续 3 位以上数字（电话号码高危判定）。 */
    private val THREE_PLUS_DIGITS = Regex("""\d{3,}""")

    private val PLACEHOLDER_TOKEN = Regex(
        """\[(?:PHONE|NAME|ORDER_NO|TAIL|ACCESS_CODE|REDACTED[A-Z_]*)\]""",
    )

    private val BLOCKED_PATTERNS = listOf(
        Regex("""data:image/"""),
        PLAIN_PHONE_ONLY,
        ID_CARD,
        Regex("""-----BEGIN"""),
        Regex("""(?i)\b(?:sk-|ghp_|AKIA)"""),
    )

    private val PRIVACY_KEYWORDS = listOf(
        "尾号", "手机", "电话", "联系", "房号", "门牌", "黑名单", "白名单", "备注",
        "客户", "顾客", "会下楼", "门坏", "门损", "密码", "差评", "投诉",
    )

    /** 仅拦截独立性别词/称呼（如「男」「女」「性别：女」），避免误伤含单字的正规地名。 */
    private val GENDER_LABEL_KEYWORD = Regex("""(?:^|[\s，,:：])(?:男|女)(?:$|[\s，,:：])|性别""")

    /**
     * 房号结构：401房 / 1804室 / 3栋1804 / 2-301 / B1-105 / A502 / 43号 401，
     * 带小区名也不能外发（隐私铁律：房号不出本机）。
     */
    private val ROOM_NO_STRUCTURE = Regex(
        """(?<![\dA-Za-z])[A-Za-z]?\d{2,4}\s*(?:室|房|号房)""" +
            """|(?:栋|号楼|幢|座|单元|梯)\s*[A-Za-z]?\d{3,4}(?!\d)""" +
            """|(?:^|[\s，,])(?:[Bb]?\d{1,3}-\d{3,4}|[A-Za-z]\d{3,4})(?![\dA-Za-z])""" +
            """|号\s+\d{3,4}(?!\d|号|栋|米|m)""",
    )

    /** 强地名特征：出现即可判定为公开地址。 */
    private val STRONG_ADDRESS_TOKENS = listOf(
        "路", "街", "巷", "弄", "大道", "小区", "花园", "大厦", "公寓", "广场",
        "村", "城", "苑", "园", "湾", "镇", "里", "院", "府", "庭", "中心",
        "学校", "大学", "医院", "市场", "商城",
    )

    /** 弱门牌特征：需要同时有 ≥2 个汉字（路名/小区名）才按地址放行。 */
    private val WEAK_ADDRESS_TOKENS = listOf("号", "栋", "号楼", "幢", "座", "单元", "梯", "层")

    private const val FALLBACK_DESTINATION = "目的地"

    /** 明显非人名的配送/状态/指令字；命中即视为业务句，不做姓名脱敏。 */
    private val NON_NAME_CHARS = setOf(
        '会', '不', '下', '上', '楼', '别', '放', '门', '敲', '电', '梯', '爬',
        '黑', '白', '男', '女', '好', '差', '坏', '说', '要', '让', '在', '已',
        '未', '无', '有', '送', '拿', '取', '打', '联', '系', '备', '注', '需',
    )

    /** 脱敏后尾部悬挂的字段标签（如只剩「收件人：」「尾号：」）。 */
    private val DANGLING_LABEL = Regex(
        """(?:收件人|收货人|联系人|顾客|客户|下单人|尾号|后四位|尾数)\s*[:：]?\s*$""",
    )
}
