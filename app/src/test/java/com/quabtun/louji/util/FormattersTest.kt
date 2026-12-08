package com.quabtun.louji.util

import com.quabtun.louji.data.db.AttachmentEntity
import com.quabtun.louji.data.db.RecordEntity
import com.quabtun.louji.data.db.RecordWithAttachments
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.MediaType
import com.quabtun.louji.model.TriState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {
    @Test
    fun floorDisplayAddsFOnlyForNumbers() {
        assertEquals("7F", floorDisplay("7"))
        assertEquals("B1", floorDisplay("B1"))
        assertEquals("3A", floorDisplay("3A"))
        assertEquals("", floorDisplay(""))
    }

    @Test
    fun placeDisplayUsesDashWhenEmpty() {
        assertEquals("7F · 2-301", placeDisplay("7", "2-301"))
        assertEquals("7F", placeDisplay("7", ""))
        assertEquals("未填", placeDisplay("", ""))
    }

    @Test
    fun durationIsMinuteColonSecond() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("0:04", formatDuration(4_000))
        assertEquals("1:05", formatDuration(65_000))
    }

    @Test
    fun shareTextIncludesAllImportantFields() {
        val record = RecordEntity(
            id = 1,
            location = "阳光花园",
            orderNo = "A1",
            gender = Gender.FEMALE,
            phoneTail = "4821",
            floor = "7",
            roomNo = "301",
            doorIntact = DoorStatus.INTACT,
            canOpenFromAbove = DoorOpenOption.CANNOT_OPEN,
            noStairs = TriState.YES,
            willComeDown = TriState.YES,
            personalityTags = listOf("爽快"),
            personalityNote = "放门口",
            remark = "门禁在左手边",
            climbNote = "客户会下楼拿",
            createdAt = 1L,
            updatedAt = 1L,
        )
        val attachment = AttachmentEntity(
            id = 1,
            recordId = 1,
            type = MediaType.IMAGE,
            filePath = "/tmp/a.jpg",
            thumbPath = null,
            mimeType = "image/jpeg",
            sizeBytes = 1,
            durationMs = 0,
            createdAt = 1,
        )
        val text = RecordWithAttachments(record, listOf(attachment)).shareText()
        assertTrue(text.contains("用户记录表 · 阳光花园"))
        assertTrue(text.contains("阳光花园"))
        assertTrue(text.contains("4821"))
        assertTrue(text.contains("7F · 301"))
        assertTrue(text.contains("不用爬楼：是"))
        assertTrue(text.contains("爬楼说明：客户会下楼拿"))
        assertTrue(text.contains("门状态：完好 · 不能开门"))
        assertTrue(text.contains("备注：门禁在左手边"))
        assertTrue(text.contains("1 个附件"))
        // Order number, access code and personality tags no longer exist in the form.
        assertFalse(text.contains("A1"))
        assertFalse(text.contains("爽快"))
    }

    @Test
    fun backupFileNameUsesNewBrand() {
        val name = backupFileName(0L)
        assertTrue(name.startsWith("用户记录表备份-"))
        assertTrue(name.endsWith(".zip"))
        assertFalse(name.contains("楼记"))
    }

    @Test
    fun shareTextFallsBackToLegacyPersonalityNote() {
        val record = RecordEntity(
            id = 2,
            location = "锦绣公寓",
            orderNo = "",
            gender = Gender.UNKNOWN,
            phoneTail = "",
            floor = "",
            roomNo = "",
            doorIntact = DoorStatus.UNKNOWN,
            canOpenFromAbove = DoorOpenOption.UNKNOWN,
            noStairs = TriState.UNKNOWN,
            willComeDown = TriState.UNKNOWN,
            personalityTags = emptyList(),
            personalityNote = "老备注内容",
            remark = "",
            climbNote = "",
            createdAt = 1L,
            updatedAt = 1L,
        )

        val text = RecordWithAttachments(record, emptyList()).shareText()

        assertTrue(text.contains("备注：老备注内容"))
        assertTrue(text.contains("不用爬楼：否"))
        assertFalse("未知门状态不进入分享文本", text.contains("门状态"))
        assertEquals("要爬楼", TriState.UNKNOWN.climbLabel())
    }

    @Test
    fun doorEnumsKeepLegacyStorageCompatibility() {
        assertEquals(DoorStatus.INTACT, DoorStatus.fromStorage("YES"))
        assertEquals(DoorStatus.DAMAGED, DoorStatus.fromStorage("NO"))
        assertEquals(DoorStatus.UNKNOWN, DoorStatus.fromStorage("UNKNOWN"))
        assertEquals(DoorStatus.NO_DOOR, DoorStatus.fromStorage("NO_DOOR"))
        assertEquals(DoorStatus.UNKNOWN, DoorStatus.fromStorage(null))

        assertEquals(DoorOpenOption.CAN_OPEN, DoorOpenOption.fromStorage("YES"))
        assertEquals(DoorOpenOption.CANNOT_OPEN, DoorOpenOption.fromStorage("NO"))
        assertEquals(DoorOpenOption.UNKNOWN, DoorOpenOption.fromStorage("UNKNOWN"))
        assertEquals(DoorOpenOption.COME_DOWN, DoorOpenOption.fromStorage("COME_DOWN"))
        assertEquals(DoorOpenOption.UNKNOWN, DoorOpenOption.fromStorage(null))
    }

    @Test
    fun doorLabelsMatchNewWording() {
        assertEquals("完好", DoorStatus.INTACT.doorLabel())
        assertEquals("损坏", DoorStatus.DAMAGED.doorLabel())
        assertEquals("没有门", DoorStatus.NO_DOOR.doorLabel())
        assertEquals("未知", DoorStatus.UNKNOWN.doorLabel())
        assertEquals("能开门", DoorOpenOption.CAN_OPEN.canOpenLabel())
        assertEquals("不能开门", DoorOpenOption.CANNOT_OPEN.canOpenLabel())
        assertEquals("门好但下来拿", DoorOpenOption.COME_DOWN.canOpenLabel())
        assertEquals("未知", DoorOpenOption.UNKNOWN.canOpenLabel())
    }
}
