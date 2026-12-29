package com.quabtun.louji.data.ai

import com.quabtun.louji.model.TriState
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

    // 9. 业务句不被误脱敏成 [NAME]；真实姓名仍严格脱敏。
    @Test
    fun businessPhrasesAreNotRedactedAsNames() {
        val business = LocalPrivacyRedactor.redactForCloud("客户：会下楼拿 顾客：放门口别敲门")
        assertTrue(business.redactedText.contains("会下楼拿"))
        assertTrue(business.redactedText.contains("放门口别敲门"))
        assertFalse(business.redactedText.contains("客户：[NAME]"))
        assertFalse(business.redactedText.contains("顾客：[NAME]"))

        val names = LocalPrivacyRedactor.redactForCloud("收件人：张三先生 联系人：李四")
        assertTrue(names.redactedText.contains("收件人：[NAME]先生"))
        assertTrue(names.redactedText.contains("联系人：[NAME]"))
        assertFalse(names.redactedText.contains("张三"))
        assertFalse(names.redactedText.contains("李四"))
    }

    // 10. 外卖掩码号脱敏成 [PHONE] 的同时，本地尾号精准回填。
    @Test
    fun maskedPhoneTailIsExtractedLocally() {
        val result = LocalPrivacyRedactor.redactForCloud("联系 138****5678 请回电")
        assertEquals("5678", result.localPhoneTail)
        assertTrue(result.redactedText.contains("[PHONE]"))
        assertFalse(result.redactedText.contains("5678"))
    }

    // 12. 地址样式放行（精准寻址需要公开门牌），房号/掩码手机号/纯编号仍然拦截。
    @Test
    fun mapSearchGateAllowsRealAddressesButStillBlocksRooms() {
        listOf(
            "清风巷 43号一单元",
            "清风巷43号",
            "北一路9栋",
            "阳光花园3栋2单元",
            "某镇清风巷",
        ).forEach {
            assertFalse("地址应放行：$it", LocalPrivacyRedactor.shouldBlockExternalMapSearch(it))
        }
        listOf(
            "3302",
            "1804",
            "13812345678",
            "138****5678",
            "尾号 4624",
            "3-501",
            "清风巷43号一单元401房",
            "阳光花园3栋1804室",
            // v2.7.1：短横线房号、字母房号、裸尾房号都必须拦截。
            "阳光花园 2-301",
            "锦绣公寓 B1-105",
            "阳光花园 A502",
            "清风巷 43号 401",
        ).forEach {
            assertTrue("隐私应拦截：$it", LocalPrivacyRedactor.shouldBlockExternalMapSearch(it))
        }
    }

    // 11. enrichExtractedRecord 本地互补：拆粘连房号、补尾号/楼层/下楼决策。
    @Test
    fun enrichExtractedRecordFillsMissingFromLocalRules() {
        val cleaned = AiExtractedRecord(location = "阳光花园3栋1804")
        val enriched = enrichExtractedRecord(cleaned, "阳光花园3栋1804 尾号4821 会下楼拿")
        assertEquals("阳光花园3栋", enriched.location)
        assertEquals("1804", enriched.roomNo)
        assertEquals("18", enriched.floor)
        assertEquals("4821", enriched.phoneTail)
        assertEquals(TriState.YES, enriched.willComeDown)
    }

    // 12. 占位符替换为空格：前后词不得直接粘连出不存在的词。
    @Test
    fun sanitizeExtractedRecordPlaceholderDoesNotGlueWords() {
        val cleaned = LocalPrivacyRedactor.sanitizeExtractedRecord(
            extracted = AiExtractedRecord(location = "阳光[NAME]花园"),
            localPhoneTail = null,
        )
        assertFalse(cleaned.location?.contains("[NAME]") == true)
        // 保留两侧独立词并用空格分隔，而不是粘成「阳光花园」这种未脱敏的新词。
        assertEquals("阳光 花园", cleaned.location)
    }

    // 13. groundAndSanitizeExtraction：原文不存在的幻觉房号/地标被剔除，合法重组 location 保留。
    @Test
    fun groundingDropsHallucinatedRoomAndLandmarks() {
        val record = AiExtractedRecord(
            location = "清风巷 43号一单元",
            roomNo = "9999",
            mapLandmarks = listOf("清风巷", "不存在路"),
        )
        val grounded = groundAndSanitizeExtraction(
            record = record,
            sourceText = "清风巷 43号一单元401房 尾号4624",
            landmarks = listOf("清风巷"),
            fallbackLocation = "清风巷 43号一单元",
        )
        assertNull("原文完全没有 9999，应剔除", grounded.roomNo)
        assertEquals(listOf("清风巷"), grounded.mapLandmarks)
        assertEquals("清风巷 43号一单元", grounded.location)
    }

    // 14. groundAndSanitizeExtraction：完全无原文依据的 location 回退本地解析。
    @Test
    fun groundingFallsBackWhenLocationHasNoEvidence() {
        val record = AiExtractedRecord(location = "完全虚构的世外桃源")
        val grounded = groundAndSanitizeExtraction(
            record = record,
            sourceText = "清风巷 43号一单元401房",
            fallbackLocation = "清风巷 43号一单元",
        )
        assertEquals("清风巷 43号一单元", grounded.location)
    }

    // 15. groundAndSanitizeExtraction：带楼栋/汉字的真实房号（`3栋1804`）不能被当成幻觉误杀。
    @Test
    fun groundingKeepsRealRoomNoWithBuildingPrefix() {
        val record = AiExtractedRecord(
            location = "清风巷 43号一单元",
            roomNo = "3栋1804",
        )
        val grounded = groundAndSanitizeExtraction(
            record = record,
            sourceText = "清风巷 43号一单元 3栋1804 尾号4624",
        )
        assertEquals("原文里确有 3栋1804，必须保留", "3栋1804", grounded.roomNo)
    }

    // 16. groundAndSanitizeExtraction：数字段在原文中不存在的房号仍要剔除（幻觉防线不放松）。
    @Test
    fun groundingStillDropsRoomNoWhoseDigitsAreAbsent() {
        val record = AiExtractedRecord(location = "清风巷 43号一单元", roomNo = "3栋9999")
        val grounded = groundAndSanitizeExtraction(
            record = record,
            sourceText = "清风巷 43号一单元 3栋 尾号4624",
        )
        assertNull("9999 原文没有，应剔除", grounded.roomNo)
    }
}
