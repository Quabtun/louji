package com.quabtun.louji.model

import com.quabtun.louji.data.db.RecordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RecordDeduplicatorTest {

    private fun entity(
        id: Long,
        location: String,
        floor: String = "",
        roomNo: String = "",
        phoneTail: String = "",
        trustList: TrustList = TrustList.WHITELIST,
        deletedAt: Long = 0L,
    ) = RecordEntity(
        id = id,
        location = location,
        orderNo = "",
        gender = Gender.UNKNOWN,
        phoneTail = phoneTail,
        floor = floor,
        roomNo = roomNo,
        doorIntact = DoorStatus.UNKNOWN,
        canOpenFromAbove = DoorOpenOption.UNKNOWN,
        noStairs = TriState.UNKNOWN,
        willComeDown = TriState.UNKNOWN,
        personalityTags = emptyList(),
        personalityNote = "",
        createdAt = id,
        updatedAt = id,
        deletedAt = deletedAt,
        trustList = trustList,
    )

    private fun draft(
        location: String,
        floor: String = "",
        roomNo: String = "",
        phoneTail: String = "",
    ) = RecordDraft(
        location = location,
        floor = floor,
        roomNo = roomNo,
        phoneTail = phoneTail,
    )

    @Test
    fun keyPrefersRoomThenPlaceThenLocation() {
        assertEquals(
            "room|阳光花园 3 栋|1804",
            RecordDeduplicator.key(" 阳光花园   3 栋 ", "", " 1804 ", "9999"),
        )
        assertEquals(
            "place|江景苑|7|4821",
            RecordDeduplicator.key("江景苑", "7", " ", "4821"),
        )
        assertEquals("loc|江景苑", RecordDeduplicator.key("江景苑", "", "", ""))
        assertNull(RecordDeduplicator.key("   ", "7", "702", "4821"))
    }

    @Test
    fun normalizeCollapsesWhitespaceAndCase() {
        assertEquals("阳光花园 3 栋", RecordDeduplicator.normalize("  阳光花园   3 栋 "))
        assertEquals("ab12", RecordDeduplicator.normalize(" AB12 "))
        assertEquals("a b", RecordDeduplicator.normalize("A\tB"))
    }

    @Test
    fun sameLocationAndRoomIsDuplicateDespiteSpacingAndCase() {
        val candidate = entity(1, "阳光花园 3 栋", roomNo = "1804")
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft(" 阳光花园   3 栋 ", roomNo = " 1804 "),
            listOf(candidate),
        )

        assertSame(candidate, hit)
    }

    @Test
    fun roomComparisonIgnoresCase() {
        val candidate = entity(1, "江景苑", roomNo = "AB12")
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft("江景苑", roomNo = "ab12"),
            listOf(candidate),
        )

        assertSame(candidate, hit)
    }

    @Test
    fun sameRoomIgnoresFloorAndPhoneTailDifferences() {
        val candidate = entity(1, "江景苑", floor = "21", roomNo = "2103", phoneTail = "1111")
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft("江景苑", floor = "7", roomNo = "2103", phoneTail = "9999"),
            listOf(candidate),
        )

        assertSame(candidate, hit)
    }

    @Test
    fun emptyRoomFallsBackToLocationFloorAndTail() {
        val candidate = entity(1, "江景苑", floor = "7", phoneTail = "4821")
        val samePlace = RecordDeduplicator.findFirstDuplicate(
            draft(" 江景苑 ", floor = "7", phoneTail = "4821"),
            listOf(candidate),
        )
        assertSame(candidate, samePlace)

        assertNull(
            RecordDeduplicator.findFirstDuplicate(
                draft("江景苑", floor = "8", phoneTail = "4821"),
                listOf(candidate),
            ),
        )
        assertNull(
            RecordDeduplicator.findFirstDuplicate(
                draft("江景苑", floor = "7", phoneTail = "0000"),
                listOf(candidate),
            ),
        )
    }

    @Test
    fun emptyRoomAndEmptyFloorTailFallsBackToLocation() {
        val candidate = entity(1, "江景苑")
        val hit = RecordDeduplicator.findFirstDuplicate(draft(" 江景苑 "), listOf(candidate))

        assertSame(candidate, hit)
        assertNotEquals(
            RecordDeduplicator.key("江景苑", "", "", ""),
            RecordDeduplicator.key("锦绣公寓", "", "", ""),
        )
    }

    @Test
    fun differentRoomIsNotDuplicate() {
        val candidate = entity(1, "江景苑", roomNo = "2103")
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft("江景苑", roomNo = "1804"),
            listOf(candidate),
        )

        assertNull(hit)
    }

    @Test
    fun editingTheSameRecordDoesNotBlockItself() {
        val candidate = entity(7, "江景苑", roomNo = "2103")
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft("江景苑", roomNo = "2103"),
            listOf(candidate),
            excludeRecordId = 7,
        )

        assertNull(hit)
    }

    @Test
    fun duplicateAcrossTrustListsStillBlocks() {
        val blacklisted = entity(1, "江景苑", roomNo = "2103", trustList = TrustList.BLACKLIST)
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft("江景苑", roomNo = "2103"),
            listOf(blacklisted),
        )

        assertSame(blacklisted, hit)
    }

    @Test
    fun softDeletedRecordsDoNotParticipate() {
        val trashed = entity(1, "江景苑", roomNo = "2103", deletedAt = 1_700_000_000_000L)
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft("江景苑", roomNo = "2103"),
            listOf(trashed),
        )

        assertNull(hit)
    }

    @Test
    fun blankLocationNeverProducesAKey() {
        assertNull(RecordDeduplicator.findFirstDuplicate(draft("   ", roomNo = "2103"), listOf(entity(1, "江景苑", roomNo = "2103"))))
    }

    @Test
    fun firstNewestCandidateWins() {
        val newest = entity(2, "江景苑", roomNo = "2103")
        val older = entity(1, "江景苑", roomNo = "2103")
        val hit = RecordDeduplicator.findFirstDuplicate(
            draft("江景苑", roomNo = "2103"),
            listOf(newest, older),
        )

        assertSame(newest, hit)
    }
}
