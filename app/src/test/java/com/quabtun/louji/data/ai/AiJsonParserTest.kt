package com.quabtun.louji.data.ai

import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiJsonParserTest {

    @Test
    fun parsesPlainJsonObject() {
        val result = AiJsonParser.parseExtractionResponse(
            """{"location":"阳光花园","roomNo":"1804","floor":"18","phoneTail":"1234"}""",
        )
        assertEquals("阳光花园", result?.location)
        assertEquals("1804", result?.roomNo)
        assertEquals("18", result?.floor)
        assertEquals("1234", result?.phoneTail)
    }

    @Test
    fun stripsMarkdownFenceAndSurroundingProse() {
        val raw = """
            我已经整理好了，结果如下：
            ```json
            {"location":"锦绣公寓","roomNo":"502","remark":"放门口"}
            ```
            如需补充请告诉我。
        """.trimIndent()

        val result = AiJsonParser.parseExtractionResponse(raw)
        assertEquals("锦绣公寓", result?.location)
        assertEquals("502", result?.roomNo)
        assertEquals("放门口", result?.remark)
    }

    @Test
    fun derivesFloorFromRoomWhenModelOmitsFloor() {
        val result = AiJsonParser.parseExtractionResponse(
            """{"location":"阳光花园","roomNo":"1804","floor":null}""",
        )
        assertNull(result?.floor)
        val draft = result!!.toRecordDraft(TrustList.WHITELIST)
        assertEquals("18", draft.floor)
        assertEquals(TriState.NO, draft.noStairs)
        assertEquals(TrustList.WHITELIST, draft.trustList)
        assertEquals("18", result.toParsedOrder().floor)
    }

    @Test
    fun truncatesMaliciouslyLongFieldsAndKeepsFourDigitTail() {
        val location = "阳".repeat(120)
        val roomNo = "A".repeat(40)
        val floor = "1".repeat(20)
        val remark = "备".repeat(400)
        val climbNote = "爬".repeat(400)
        val raw = """
            {"location":"$location","roomNo":"$roomNo","floor":"$floor",
             "phoneTail":"138****1234","remark":"$remark","climbNote":"$climbNote"}
        """.trimIndent()

        val result = AiJsonParser.parseExtractionResponse(raw)!!
        assertEquals(60, result.location?.length)
        assertEquals(24, result.roomNo?.length)
        assertEquals(12, result.floor?.length)
        assertEquals(300, result.remark?.length)
        assertEquals(300, result.climbNote?.length)
        assertEquals("1234", result.phoneTail)
    }

    @Test
    fun mapsChineseAndEnglishEnums() {
        val result = AiJsonParser.parseExtractionResponse(
            """
            {"noStairs":"免爬","doorIntact":"损坏","canOpenFromAbove":"YES",
             "willComeDown":"会下楼","trustList":"黑名单","gender":"女"}
            """.trimIndent(),
        )!!
        assertEquals(TriState.YES, result.noStairs)
        assertEquals(DoorStatus.DAMAGED, result.doorIntact)
        assertEquals(DoorOpenOption.CAN_OPEN, result.canOpenFromAbove)
        assertEquals(TriState.YES, result.willComeDown)
        assertEquals(TrustList.BLACKLIST, result.trustList)
        assertEquals(Gender.FEMALE, result.gender)
    }

    @Test
    fun ignoresBracesInsideStrings() {
        val result = AiJsonParser.parseExtractionResponse(
            """{"location":"阳光花园","remark":"含 { 花括号 } 的备注"}""",
        )
        assertEquals("阳光花园", result?.location)
        assertEquals("含 { 花括号 } 的备注", result?.remark)
    }

    @Test
    fun malformedJsonReturnsNullWithoutThrowing() {
        assertNull(AiJsonParser.parseExtractionResponse("这不是 JSON"))
        assertNull(AiJsonParser.parseExtractionResponse("""{"location":"阳光花园""""))
        assertNull(AiJsonParser.parseExtractionResponse("""{"location": }"""))
        assertNull(AiJsonParser.parseExtractionResponse(""))
    }

    @Test
    fun blankObjectHasNoUsableFields() {
        val result = AiJsonParser.parseExtractionResponse("""{"location":null,"remark":""}""")
        assertTrue(result != null)
        assertFalse(result!!.hasUsableFields())
    }

    @Test
    fun parsesReasoningModelOutputWithThinkFenceAndAliases() {
        val raw = """
            <think>先分析一下 {"location":"干扰"} </think>
            ```json
            {"location":"阳光花园3栋","room_no":"1804室","floor":"18楼","no_stairs":false,"will_come_down":"会下楼","remark":["放门口","别敲门"]}
            ```
        """.trimIndent()
        val result = AiJsonParser.parseExtractionResponse(raw)!!
        assertEquals("阳光花园3栋", result.location)
        assertEquals("1804", result.roomNo)
        assertEquals("18", result.floor)
        assertEquals(TriState.NO, result.noStairs)
        assertEquals(TriState.YES, result.willComeDown)
        assertEquals("放门口，别敲门", result.remark)
    }

    @Test
    fun unwrapsNestedWrapperAndInvertsReverseKeys() {
        val result = AiJsonParser.parseExtractionResponse(
            """{"data": {"位置": "万科城2栋", "房号": "601", "楼层": "六楼", "need_climb": true}}""",
        )!!
        assertEquals("万科城2栋", result.location)
        assertEquals("601", result.roomNo)
        assertEquals("6", result.floor)
        assertEquals(TriState.NO, result.noStairs)
    }

    @Test
    fun nullAndUnknownLiteralsAreTreatedAsAbsent() {
        val result = AiJsonParser.parseExtractionResponse(
            """{"location":"null","remark":"无","floor":"未知","noStairs":"未知","doorIntact":"UNKNOWN","phoneTail":"暂无"}""",
        )!!
        assertNull(result.location)
        assertNull(result.remark)
        assertNull(result.floor)
        assertNull(result.noStairs)
        assertNull(result.doorIntact)
        assertNull(result.phoneTail)
    }

    // ------------------------------------------------------------------
    // enrichExtractedRecord：商家名纠偏 + 括号粘连房号拆解
    // ------------------------------------------------------------------

    private val riderRaw = """
        某糕点店
        488 m 清风巷（43号一单元401房） 导航
        闵**** 尾号4624
    """.trimIndent()

    @Test
    fun enrichCorrectsMerchantLocationFromLocalRules() {
        // AI 误把取货商家店名当成顾客地址。
        val enriched = enrichExtractedRecord(
            AiExtractedRecord(location = "某糕点店"),
            riderRaw,
        )
        assertEquals("清风巷 43号一单元", enriched.location)
        assertEquals("401", enriched.roomNo)
        assertEquals("4", enriched.floor)
        assertEquals("4624", enriched.phoneTail)
    }

    @Test
    fun enrichSplitsBracketAttachedRoomFromAiLocation() {
        // AI 把「（43号一单元401房）」整段粘在 location 里。
        val enriched = enrichExtractedRecord(
            AiExtractedRecord(location = "清风巷（43号一单元401房）"),
            riderRaw,
        )
        assertEquals("清风巷 43号一单元", enriched.location)
        assertEquals("401", enriched.roomNo)
        assertEquals("4", enriched.floor)
    }

    @Test
    fun enrichKeepsNestedBracketNoteAsRemark() {
        // 内嵌描述性括号备注（绿色铁门）拆分后必须保留为 remark，
        // 不能因为 location 已被抹平括号而丢失（曾是回归缺陷）。
        val enriched = enrichExtractedRecord(
            AiExtractedRecord(location = "清风巷（12号（绿色铁门）401房）"),
            rawPromptText = "",
        )
        assertEquals("清风巷 12号", enriched.location)
        assertEquals("401", enriched.roomNo)
        assertEquals("绿色铁门", enriched.remark)
    }

    // ------------------------------------------------------------------
    // 新版门状态 / 开门情况解析与旧值兼容
    // ------------------------------------------------------------------

    @Test
    fun parsesNewDoorEnumsAndChineseSynonyms() {
        val intact = AiJsonParser.parseExtractionResponse(
            """{"doorIntact":"完好","canOpenFromAbove":"能开门"}""",
        )!!
        assertEquals(DoorStatus.INTACT, intact.doorIntact)
        assertEquals(DoorOpenOption.CAN_OPEN, intact.canOpenFromAbove)

        val damaged = AiJsonParser.parseExtractionResponse(
            """{"doorIntact":"门损坏","canOpenFromAbove":"不能开门"}""",
        )!!
        assertEquals(DoorStatus.DAMAGED, damaged.doorIntact)
        assertEquals(DoorOpenOption.CANNOT_OPEN, damaged.canOpenFromAbove)

        val noDoor = AiJsonParser.parseExtractionResponse(
            """{"doorIntact":"没有门","canOpenFromAbove":"门好但下来拿"}""",
        )!!
        assertEquals(DoorStatus.NO_DOOR, noDoor.doorIntact)
        assertEquals(DoorOpenOption.COME_DOWN, noDoor.canOpenFromAbove)
    }

    @Test
    fun doorEnumsStayCompatibleWithLegacyYesNo() {
        val yes = AiJsonParser.parseExtractionResponse(
            """{"doorIntact":"YES","canOpenFromAbove":"YES"}""",
        )!!
        assertEquals(DoorStatus.INTACT, yes.doorIntact)
        assertEquals(DoorOpenOption.CAN_OPEN, yes.canOpenFromAbove)

        val no = AiJsonParser.parseExtractionResponse(
            """{"doorIntact":"NO","canOpenFromAbove":"NO"}""",
        )!!
        assertEquals(DoorStatus.DAMAGED, no.doorIntact)
        assertEquals(DoorOpenOption.CANNOT_OPEN, no.canOpenFromAbove)
    }

    @Test
    fun enrichClearsOpenOptionWhenDoorIsNotIntactAndLinksComeDown() {
        val damaged = enrichExtractedRecord(
            AiExtractedRecord(
                location = "某小区",
                doorIntact = DoorStatus.DAMAGED,
                canOpenFromAbove = DoorOpenOption.CAN_OPEN,
            ),
            "某小区 3栋 801",
        )
        assertNull("门损坏时开门情况必须清空", damaged.canOpenFromAbove)

        val comeDown = enrichExtractedRecord(
            AiExtractedRecord(
                location = "某小区",
                doorIntact = DoorStatus.INTACT,
                canOpenFromAbove = DoorOpenOption.COME_DOWN,
            ),
            "某小区 3栋 801",
        )
        assertEquals(TriState.YES, comeDown.willComeDown)

        val noDoor = enrichExtractedRecord(
            AiExtractedRecord(location = "某巷", doorIntact = null),
            "某巷 12号 没有门 尾号 4821",
        )
        assertEquals(DoorStatus.NO_DOOR, noDoor.doorIntact)
    }

    @Test
    fun parsesMapLandmarksArrayAndCommaString() {
        val array = AiJsonParser.parseExtractionResponse(
            """{"location":"某小区","mapLandmarks":["某路","某小学"]}""",
        )!!
        assertEquals(listOf("某路", "某小学"), array.mapLandmarks)

        val comma = AiJsonParser.parseExtractionResponse(
            """{"location":"某小区","周边地标":"某路，某中学、某广场"}""",
        )!!
        assertEquals(listOf("某路", "某中学", "某广场"), comma.mapLandmarks)
    }

    @Test
    fun mapLandmarksDropPiiAndCapAtFive() {
        val result = AiJsonParser.parseExtractionResponse(
            """{"mapLandmarks":["某路","13812345678","某小区 3栋1804室","尾号 4821","某小学","某中学","某广场","某公园"]}""",
        )!!
        assertEquals(listOf("某路", "某小学", "某中学", "某广场", "某公园"), result.mapLandmarks)
    }

    // 未裁剪上下文块：跳过已包含于主地址的行、去重、带固定标题。
    @Test
    fun buildReferenceBlockSkipsLinesAlreadyInStructuredBaseAndDedupes() {
        val structured = "[订单核心卡片]\n某巷 43号一单元"
        val refs = listOf("某巷 43号一单元", "某小学", "某小学", "某路", "3栋2单元")
        val block = buildReferenceBlock(refs, structured)!!
        assertFalse("已在主地址中的行不应重复：$block", block.contains("43号一单元"))
        assertTrue("应保留缺口行", block.contains("某小学") && block.contains("某路"))
        assertEquals(1, Regex("某小学").findAll(block).count())
        assertTrue("应带固定标题", block.startsWith("[未裁剪上下文参考"))
    }

    // 全部已包含于主地址 → 不重复追加。
    @Test
    fun buildReferenceBlockReturnsNullWhenEverythingAlreadyPresent() {
        val structured = "某巷 43号一单元 某小学"
        assertNull(buildReferenceBlock(listOf("某巷 43号一单元", "某小学"), structured))
    }
}
