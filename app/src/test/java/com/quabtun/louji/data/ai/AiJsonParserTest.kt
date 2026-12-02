package com.quabtun.louji.data.ai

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
        assertEquals("1", draft.floor)
        assertEquals(TriState.NO, draft.noStairs)
        assertEquals(TrustList.WHITELIST, draft.trustList)
        assertEquals("1", result.toParsedOrder().floor)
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
        assertEquals(TriState.NO, result.doorIntact)
        assertEquals(TriState.YES, result.canOpenFromAbove)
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
}
