package com.quabtun.louji.ui.edit

import com.quabtun.louji.model.RecordDraft
import com.quabtun.louji.util.ParsedOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared overwrite dialog is driven by this diff, so every import path behaves the same. */
class PendingFillDiffTest {

    @Test
    fun identicalValuesDoNotAskForConfirmation() {
        val draft = RecordDraft(location = "江景苑 2 栋", floor = "21", roomNo = "2103")
        val parsed = ParsedOrder(location = "江景苑 2 栋", floor = "21", roomNo = "2103")

        assertTrue(draft.pendingDiff(parsed).isEmpty())
    }

    @Test
    fun blankFieldsAreFilledWithoutConfirmation() {
        val draft = RecordDraft()
        val parsed = ParsedOrder(location = "江景苑 2 栋", roomNo = "2103")

        assertTrue(draft.pendingDiff(parsed).isEmpty())
    }

    @Test
    fun replacedFieldsProduceOneDiffLineEach() {
        val draft = RecordDraft(
            location = "旧小区",
            roomNo = "101",
            phoneTail = "1111",
        )
        val parsed = ParsedOrder(
            location = "江景苑 2 栋",
            roomNo = "2103",
            phoneTail = "1111",
        )

        val diff = draft.pendingDiff(parsed)

        assertEquals(2, diff.size)
        assertTrue(diff.any { it.contains("旧小区") && it.contains("江景苑 2 栋") })
        assertTrue(diff.any { it.contains("101") && it.contains("2103") })
    }

    @Test
    fun removedFieldsAreNeverDiffed() {
        // Order number, phone extension and delivery preference lost their form entry, so a parse
        // must not offer to overwrite them either.
        val draft = RecordDraft(orderNo = "OLD", phoneExt = "123", floor = "3", roomNo = "301")
        val parsed = ParsedOrder(orderNo = "NEW", phoneExt = "999", roomNo = "1804")

        val diff = draft.pendingDiff(parsed)

        assertFalse(diff.any { it.contains("订单号") })
        assertFalse(diff.any { it.contains("分机号") })
        assertEquals(1, diff.size)
        assertTrue(diff.first().contains("房号"))
    }

    @Test
    fun floorChangesAreStillReported() {
        val draft = RecordDraft(floor = "2", roomNo = "2103")
        val parsed = ParsedOrder(floor = "21", roomNo = "2103")

        val diff = draft.pendingDiff(parsed)

        assertEquals(1, diff.size)
        assertTrue(diff.first().contains("楼层"))
    }
}
