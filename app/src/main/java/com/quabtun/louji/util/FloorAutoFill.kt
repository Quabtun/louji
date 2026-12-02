package com.quabtun.louji.util

/**
 * Pure floor rules shared by manual input, OCR line picking and parsed-order filling.
 *
 * Rule: a room number's *first* digit is the floor (`302 → 3`, `1804 → 1`, `A502 → 5`). Once the
 * rider types a floor by hand it is locked against room edits until they clear it again.
 */
data class FloorDecision(
    val floor: String,
    val manuallyEdited: Boolean = false,
    val autoFilledFromRoom: Boolean = false,
)

object FloorAutoFill {

    /** Room field edited: follow the leading digit unless the rider locked a non-blank floor. */
    fun fromRoom(roomInput: String, current: FloorDecision): FloorDecision {
        val derived = ClipboardOrderParser.deriveFloorFromRoom(roomInput.take(24))
        val autoAllowed = !current.manuallyEdited || current.floor.isBlank()
        return when {
            derived != null && autoAllowed -> FloorDecision(
                floor = derived,
                manuallyEdited = false,
                autoFilledFromRoom = true,
            )
            derived == null -> current.copy(autoFilledFromRoom = false)
            else -> current
        }
    }

    /** Floor field edited: a non-blank value locks it; clearing unlocks auto-derivation. */
    fun fromFloorInput(input: String): FloorDecision {
        val floor = input.take(12)
        return FloorDecision(
            floor = floor,
            manuallyEdited = floor.isNotBlank(),
            autoFilledFromRoom = false,
        )
    }

    /** Parsed order applied: explicit floors win; otherwise derive from the parsed room. */
    fun fromParsed(
        current: FloorDecision,
        parsedFloor: String?,
        parsedRoomNo: String?,
        overwrite: Boolean,
    ): FloorDecision {
        val explicit = parsedFloor?.trim()?.takeIf { it.isNotEmpty() }
        val inferred = explicit ?: ClipboardOrderParser.deriveFloorFromRoom(parsedRoomNo)
        val locked = current.manuallyEdited && current.floor.isNotBlank() && !overwrite
        return when {
            inferred == null || locked -> current
            explicit != null -> FloorDecision(
                floor = inferred,
                manuallyEdited = true,
                autoFilledFromRoom = false,
            )
            else -> FloorDecision(
                floor = inferred,
                manuallyEdited = false,
                autoFilledFromRoom = true,
            )
        }
    }

    /** A whole OCR line parsed as the place: keep a manual floor, otherwise follow the room. */
    fun fromLocationParsed(
        current: FloorDecision,
        addressFloor: String?,
        roomNo: String?,
    ): FloorDecision {
        val explicit = addressFloor?.trim()?.takeIf { it.isNotEmpty() }
        val inferred = explicit ?: ClipboardOrderParser.deriveFloorFromRoom(roomNo)
        val locked = current.manuallyEdited && current.floor.isNotBlank()
        return when {
            inferred == null || locked -> current
            explicit != null -> FloorDecision(
                floor = inferred,
                manuallyEdited = true,
                autoFilledFromRoom = false,
            )
            else -> FloorDecision(
                floor = inferred,
                manuallyEdited = false,
                autoFilledFromRoom = true,
            )
        }
    }
}
