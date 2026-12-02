package com.quabtun.louji.model

import com.quabtun.louji.data.db.RecordEntity

/**
 * Cross-ledger duplicate rule (pure Kotlin, no Android dependency):
 *
 * 1. The primary identity is normalized `location + roomNo`.
 * 2. Without a room number, `location + floor + phoneTail` identifies the drop.
 * 3. A bare location is the last resort.
 *
 * Deleted rows never participate; the record being edited excludes itself.
 */
object RecordDeduplicator {

    fun normalize(value: String): String =
        value.trim().replace(Regex("\\s+"), " ").lowercase()

    fun key(location: String, floor: String, roomNo: String, phoneTail: String): String? {
        val loc = normalize(location)
        if (loc.isEmpty()) return null
        val room = normalize(roomNo)
        if (room.isNotEmpty()) return "room|$loc|$room"
        val fl = normalize(floor)
        val tail = normalize(phoneTail)
        if (fl.isNotEmpty() || tail.isNotEmpty()) return "place|$loc|$fl|$tail"
        return "loc|$loc"
    }

    fun keyOf(draft: RecordDraft): String? =
        key(draft.location, draft.floor, draft.roomNo, draft.phoneTail)

    fun keyOf(entity: RecordEntity): String? =
        key(entity.location, entity.floor, entity.roomNo, entity.phoneTail)

    fun findFirstDuplicate(
        draft: RecordDraft,
        candidates: List<RecordEntity>,
        excludeRecordId: Long? = null,
    ): RecordEntity? {
        val target = keyOf(draft) ?: return null
        return candidates.firstOrNull { candidate ->
            candidate.deletedAt == 0L &&
                candidate.id != excludeRecordId &&
                keyOf(candidate) == target
        }
    }
}
