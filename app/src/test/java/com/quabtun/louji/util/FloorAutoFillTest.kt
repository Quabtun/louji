package com.quabtun.louji.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Room → floor derivation and the manual lock that protects a corrected floor from later room
 * edits. Pure enough to run on the JVM without the Android ViewModel.
 */
class FloorAutoFillTest {

    @Test
    fun roomLeadingDigitFillsFloor() {
        assertEquals("3", FloorAutoFill.fromRoom("302", FloorDecision("")).floor)
        assertEquals("18", FloorAutoFill.fromRoom("1804", FloorDecision("")).floor)
        assertEquals("5", FloorAutoFill.fromRoom("A502", FloorDecision("")).floor)
        assertEquals("3", FloorAutoFill.fromRoom("2-301", FloorDecision("")).floor)
    }

    @Test
    fun roomWithoutDigitsLeavesFloorAlone() {
        val current = FloorDecision("5", manuallyEdited = true)
        val decision = FloorAutoFill.fromRoom("无数字", current)

        assertEquals("5", decision.floor)
        assertTrue(decision.manuallyEdited)
        assertFalse(decision.autoFilledFromRoom)
    }

    @Test
    fun manualFloorSurvivesRoomEdits() {
        val manual = FloorAutoFill.fromFloorInput("5")
        assertTrue(manual.manuallyEdited)

        val decision = FloorAutoFill.fromRoom("1804", manual)

        assertEquals("5", decision.floor)
        assertTrue(decision.manuallyEdited)
        assertFalse(decision.autoFilledFromRoom)
    }

    @Test
    fun clearingFloorUnlocksAutoFillAgain() {
        val cleared = FloorAutoFill.fromFloorInput("")
        assertFalse(cleared.manuallyEdited)
        assertFalse(cleared.autoFilledFromRoom)

        val decision = FloorAutoFill.fromRoom("1804", cleared)

        assertEquals("18", decision.floor)
        assertFalse(decision.manuallyEdited)
        assertTrue(decision.autoFilledFromRoom)
    }

    @Test
    fun parsedExplicitFloorWinsAndLocks() {
        val decision = FloorAutoFill.fromParsed(
            current = FloorDecision(""),
            parsedFloor = "21",
            parsedRoomNo = "2103",
            overwrite = false,
        )

        assertEquals("21", decision.floor)
        assertTrue(decision.manuallyEdited)
        assertFalse(decision.autoFilledFromRoom)
    }

    @Test
    fun parsedRoomWithoutFloorDerivesLeadingDigit() {
        val decision = FloorAutoFill.fromParsed(
            current = FloorDecision(""),
            parsedFloor = null,
            parsedRoomNo = "1804",
            overwrite = false,
        )

        assertEquals("18", decision.floor)
        assertFalse(decision.manuallyEdited)
        assertTrue(decision.autoFilledFromRoom)
    }

    @Test
    fun overwriteConfirmationMayReplaceManualFloor() {
        val manual = FloorDecision("5", manuallyEdited = true)

        val kept = FloorAutoFill.fromParsed(manual, null, "1804", overwrite = false)
        assertEquals("5", kept.floor)
        assertTrue(kept.manuallyEdited)

        val replaced = FloorAutoFill.fromParsed(manual, null, "1804", overwrite = true)
        assertEquals("18", replaced.floor)
        assertFalse(replaced.manuallyEdited)
        assertTrue(replaced.autoFilledFromRoom)
    }

    @Test
    fun ocrLocationLineRespectsManualFloor() {
        val manual = FloorDecision("9", manuallyEdited = true)

        val locked = FloorAutoFill.fromLocationParsed(manual, addressFloor = null, roomNo = "1804")
        assertEquals("9", locked.floor)

        val unlocked = FloorAutoFill.fromLocationParsed(
            FloorDecision(""),
            addressFloor = null,
            roomNo = "1804",
        )
        assertEquals("18", unlocked.floor)
        assertTrue(unlocked.autoFilledFromRoom)
    }
}
