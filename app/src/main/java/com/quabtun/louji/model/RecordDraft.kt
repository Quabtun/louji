package com.quabtun.louji.model

data class RecordDraft(
    val location: String = "",
    val orderNo: String = "",
    val gender: Gender = Gender.UNKNOWN,
    val phoneTail: String = "",
    val floor: String = "",
    val roomNo: String = "",
    val doorIntact: DoorStatus = DoorStatus.UNKNOWN,
    val canOpenFromAbove: DoorOpenOption = DoorOpenOption.UNKNOWN,
    val noStairs: TriState = TriState.NO,
    val willComeDown: TriState = TriState.UNKNOWN,
    val personalityTags: List<String> = emptyList(),
    val personalityNote: String = "",
    val remark: String = "",
    val climbNote: String = "",
    val phoneExt: String = "",
    val accessCode: String = "",
    val elevatorType: ElevatorType = ElevatorType.UNKNOWN,
    val deliveryMethod: DeliveryMethod = DeliveryMethod.UNKNOWN,
    val isWarning: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val trustList: TrustList = TrustList.WHITELIST,
) {
    fun hasMeaningfulContent(): Boolean =
        location.isNotBlank() ||
            orderNo.isNotBlank() ||
            phoneTail.isNotBlank() ||
            floor.isNotBlank() ||
            roomNo.isNotBlank() ||
            personalityNote.isNotBlank() ||
            remark.isNotBlank() ||
            climbNote.isNotBlank() ||
            accessCode.isNotBlank() ||
            phoneExt.isNotBlank() ||
            personalityTags.isNotEmpty() ||
            noStairs != TriState.NO ||
            doorIntact != DoorStatus.UNKNOWN ||
            canOpenFromAbove != DoorOpenOption.UNKNOWN ||
            willComeDown != TriState.UNKNOWN ||
            elevatorType != ElevatorType.UNKNOWN ||
            deliveryMethod != DeliveryMethod.UNKNOWN ||
            isWarning
}

/**
 * Older records kept their free-form note in [RecordDraft.personalityNote]. The simplified form
 * only shows `remark`, so surface the legacy text when the new field is still empty.
 */
fun RecordDraft.withLegacyRemarkMigrated(): RecordDraft =
    if (remark.isBlank() && personalityNote.isNotBlank()) {
        copy(remark = personalityNote.take(300))
    } else {
        this
    }
