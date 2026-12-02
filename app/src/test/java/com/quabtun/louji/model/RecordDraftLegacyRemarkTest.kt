package com.quabtun.louji.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** Legacy records kept the free-form note in personalityNote; the form now shows remark only. */
class RecordDraftLegacyRemarkTest {

    @Test
    fun blankRemarkTakesLegacyPersonalityNote() {
        val draft = RecordDraft(personalityNote = "别敲门，放门口").withLegacyRemarkMigrated()

        assertEquals("别敲门，放门口", draft.remark)
        assertEquals("别敲门，放门口", draft.personalityNote)
    }

    @Test
    fun existingRemarkIsNotOverwritten() {
        val draft = RecordDraft(
            remark = "新备注",
            personalityNote = "老备注",
        ).withLegacyRemarkMigrated()

        assertEquals("新备注", draft.remark)
    }

    @Test
    fun longLegacyNoteIsTruncatedTo300() {
        val draft = RecordDraft(personalityNote = "长".repeat(400)).withLegacyRemarkMigrated()

        assertEquals(300, draft.remark.length)
    }
}
