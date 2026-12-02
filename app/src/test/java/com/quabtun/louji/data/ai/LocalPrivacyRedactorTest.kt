package com.quabtun.louji.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPrivacyRedactorTest {

    // 1. 手机号（无分隔 / 空格 / 短横线 / +86）全部脱敏，本地尾号精准保留。
    @Test
    fun phoneNumbersAreRedactedWithLocalTailKept() {
        val plain = LocalPrivacyRedactor.redactForCloud("联系 13812345678 请回电")
        assertEquals("5678", plain.localPhoneTail)
        assertFalse(plain.redactedText.contains("13812345678"))
        assertTrue(plain.redactedText.contains("[PHONE]"))

        val spaced = LocalPrivacyRedactor.redactForCloud("138 1234 5678")
        assertEquals("5678", spaced.localPhoneTail)
        assertTrue(spaced.redactedText.contains("[PHONE]"))

        val dashed = LocalPrivacyRedactor.redactForCloud("138-1234-5678")
        assertEquals("5678", dashed.localPhoneTail)
        assertTrue(dashed.redactedText.contains("[PHONE]"))

        val intl = LocalPrivacyRedactor.redactForCloud("+86 13812345678")
        assertEquals("5678", intl.localPhoneTail)
        assertFalse(intl.redactedText.contains("13812345678"))
        assertTrue(intl.redactedText.contains("[PHONE]"))
    }

    // 2. 身份证 / 银行卡 / 邮箱 / 完整订单号 / 门禁密码全部脱敏。
    @Test
    fun piiFieldsAreFullyRedacted() {
        val raw = "身份证 110101199001011234 银行卡 6222021234567890123 " +
            "邮箱 abc@example.com 运单 SF1234567890123 数字单 1234567890123456 门禁密码 1234"
        val result = LocalPrivacyRedactor.redactForCloud(raw)

        assertFalse(result.redactedText.contains("110101199001011234"))
        assertFalse(result.redactedText.contains("6222021234567890123"))
        assertFalse(result.redactedText.contains("abc@example.com"))
        assertFalse(result.redactedText.contains("SF1234567890123"))
        assertFalse(result.redactedText.contains("1234567890123456"))
        assertFalse(result.redactedText.contains("门禁密码 1234"))
        assertTrue(result.redactedText.contains("[ID_CARD]"))
        assertTrue(result.redactedText.contains("[BANK_CARD]"))
        assertTrue(result.redactedText.contains("[EMAIL]"))
        assertTrue(result.redactedText.contains("[ORDER_NO]"))
        assertTrue(result.redactedText.contains("[ACCESS_CODE]"))
        assertTrue(result.redactedCount >= 5)
    }

    // 3. 客户姓名脱敏但保留称谓语义。
    @Test
    fun customerNamesKeepSalutationOnly() {
        val result = LocalPrivacyRedactor.redactForCloud("收件人：张三先生 联系人：李四")

        assertFalse(result.redactedText.contains("张三"))
        assertFalse(result.redactedText.contains("李四"))
        assertTrue(result.redactedText.contains("收件人：[NAME]先生"))
        assertTrue(result.redactedText.contains("联系人：[NAME]"))
    }

    // 4. 高危技术凭据与内网/本机路径不可逆脱敏。
    @Test
    fun credentialsAndLocalAddressesAreIrreversiblyRedacted() {
        val raw = "sk-proj-abcdef1234567890 ghp_1234567890abcdef1234 " +
            "Bearer abcDEF1234567890ghij " +
            "-----BEGIN RSA PRIVATE KEY-----\nMIIEowIBAAKCAQEA\n-----END RSA PRIVATE KEY----- " +
            "192.168.1.10 /data/user/0/com.example/files"
        val result = LocalPrivacyRedactor.redactForCloud(raw)

        assertFalse(result.redactedText.contains("sk-proj-abcdef"))
        assertFalse(result.redactedText.contains("ghp_1234567890abcdef"))
        assertFalse(result.redactedText.contains("abcDEF1234567890ghij"))
        assertFalse(result.redactedText.contains("PRIVATE KEY"))
        assertFalse(result.redactedText.contains("192.168.1.10"))
        assertFalse(result.redactedText.contains("/data/user/0/"))
        assertTrue(result.redactedText.contains("[REDACTED_KEY]"))
        assertTrue(result.redactedText.contains("Bearer [REDACTED_TOKEN]"))
        assertTrue(result.redactedText.contains("[REDACTED_PRIVATE_KEY]"))
        assertTrue(result.redactedText.contains("[LOCAL_IP]"))
        assertTrue(result.redactedText.contains("[LOCAL_PATH]"))
    }

    // 5. 出站熔断断言：拦截明文敏感 payload，放行已脱敏 JSON。
    @Test
    fun outboundFuseBlocksOnlyLeakingPayloads() {
        assertTrue(
            LocalPrivacyRedactor.containsBlockedOutboundSecret(
                """{"image":"data:image/jpeg;base64,AAAA"}""",
            ),
        )
        assertTrue(
            LocalPrivacyRedactor.containsBlockedOutboundSecret("""{"phone":"13812345678"}"""),
        )
        assertTrue(
            LocalPrivacyRedactor.containsBlockedOutboundSecret("""{"id":"110101199001011234"}"""),
        )
        assertTrue(
            LocalPrivacyRedactor.containsBlockedOutboundSecret("""{"key":"sk-abcdefghijklmnop"}"""),
        )
        assertFalse(
            LocalPrivacyRedactor.containsBlockedOutboundSecret(
                """{"location":"阳光花园","phoneTail":"[PHONE]","remark":"[NAME]"}""",
            ),
        )
    }

    // 6. 云端响应清洗：占位符回显清除 + 本地 4 位尾号回填。
    @Test
    fun extractedRecordIsSanitizedAndTailRefilledLocally() {
        val extracted = AiExtractedRecord(
            location = "阳光花园 [PHONE]",
            roomNo = "1804",
            climbNote = "[ACCESS_CODE] 要爬楼",
            remark = "备注 [NAME] [ORDER_NO]",
            phoneTail = null,
        )
        val cleaned = LocalPrivacyRedactor.sanitizeExtractedRecord(extracted, "5678")

        assertEquals("阳光花园", cleaned.location)
        assertEquals("1804", cleaned.roomNo)
        assertEquals("要爬楼", cleaned.climbNote)
        assertEquals("备注", cleaned.remark)
        assertEquals("5678", cleaned.phoneTail)

        // 无本地尾号时，云端 4 位数字尾号仍可用；否则为 null。
        val cloudTail = LocalPrivacyRedactor.sanitizeExtractedRecord(
            AiExtractedRecord(phoneTail = "1234"),
            null,
        )
        assertEquals("1234", cloudTail.phoneTail)
        assertNull(
            LocalPrivacyRedactor.sanitizeExtractedRecord(
                AiExtractedRecord(phoneTail = null),
                null,
            ).phoneTail,
        )
    }

    // 7. 高德搜索隐私门禁：隐私词拦截，正常地名放行。
    @Test
    fun mapSearchGateBlocksPrivacyKeywords() {
        listOf("3302", "1804", "13812345678", "尾号 4821", "黑名单", "门坏").forEach {
            assertTrue("应拦截：$it", LocalPrivacyRedactor.shouldBlockExternalMapSearch(it))
        }
        listOf("阳光花园", "人民广场", "陆家嘴金融中心").forEach {
            assertFalse("应放行：$it", LocalPrivacyRedactor.shouldBlockExternalMapSearch(it))
        }
    }

    // 8. 日志脱敏与外部导航目的地清洗。
    @Test
    fun logsAndExternalDestinationsAreSanitized() {
        val log = LocalPrivacyRedactor.redactForLog(
            "call ok\nhttps://api.example.com/x?key=sk-abcdefghijklmnop&token=abc123 手机 13812345678",
        )
        assertFalse(log.contains('\n'))
        assertFalse(log.contains("sk-abcdefghijklmnop"))
        assertFalse(log.contains("13812345678"))
        assertTrue(log.contains("[REDACTED_PARAM]"))
        assertTrue(log.contains("[PHONE]"))

        assertEquals("目的地", LocalPrivacyRedactor.sanitizeExternalDestinationName("13812345678"))
        assertEquals("目的地", LocalPrivacyRedactor.sanitizeExternalDestinationName("   "))
        assertEquals(
            "阳光花园 尾号",
            LocalPrivacyRedactor.sanitizeExternalDestinationName("阳光花园 尾号1234"),
        )
        assertEquals("阳光花园 3 栋", LocalPrivacyRedactor.sanitizeExternalDestinationName("阳光花园 3 栋"))
    }
}
