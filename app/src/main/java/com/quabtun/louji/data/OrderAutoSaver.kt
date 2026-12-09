package com.quabtun.louji.data

import android.net.Uri
import com.quabtun.louji.data.ai.AiExtractedRecord
import com.quabtun.louji.model.AttachmentCategory
import com.quabtun.louji.model.DeliveryMethod
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.ElevatorType
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.MediaDraft
import com.quabtun.louji.model.OrderInference
import com.quabtun.louji.model.RecordDraft
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import com.quabtun.louji.util.AddressGeocoder
import com.quabtun.louji.util.BuildingCategory
import com.quabtun.louji.util.BuildingCategoryClassifier
import com.quabtun.louji.util.ClipboardOrderParser
import com.quabtun.louji.util.ParsedOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Turns parsed order text (from the clipboard, OCR or a system share) into a saved record in one
 * step. The database write is the repository's single transaction; the screenshot file is copied
 * into app-private media before it, and removed again if the write fails.
 */
class OrderAutoSaver(
    private val repository: RecordRepository,
    private val mediaStore: LocalMediaStore,
    private val addressGeocoder: AddressGeocoder? = null,
) {

    data class Saved(
        val recordId: Long,
        val draft: RecordDraft,
        val sourceLabel: String,
        /** True when an identical location/room already existed and no row was written. */
        val skippedDuplicate: Boolean = false,
    ) {
        /** "阳光花园 3 栋 · 18-1804" — used by the success feedback. */
        fun label(): String = buildString {
            append(draft.location)
            val place = listOf(draft.floor, draft.roomNo)
                .filter { it.isNotBlank() }
                .joinToString("-")
            if (place.isNotBlank()) append(" · ").append(place)
        }
    }

    suspend fun save(
        parsed: ParsedOrder,
        screenshotUri: Uri? = null,
        sourceLabel: String,
        rawText: String? = null,
        preImportedMedia: MediaDraft? = null,
        trustList: TrustList = TrustList.WHITELIST,
        aiExtracted: AiExtractedRecord? = null,
        /** 调用方（截屏秒存 / 系统分享）从 OCR 布局分析得到的小地图公开地标。 */
        referenceLandmarks: List<String> = emptyList(),
    ): Saved = withContext(Dispatchers.IO) {
        val location = aiExtracted?.location?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolveLocation(parsed, rawText)
        val roomNo = aiExtracted?.roomNo?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.roomNo.orEmpty().trim()
        val floor = aiExtracted?.floor?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.floor.orEmpty().trim().ifBlank {
                ClipboardOrderParser.deriveFloorFromRoom(roomNo).orEmpty()
            }
        // 楼栋档案继承：同址订单自动带出门禁/电梯/门状态（AI 字段优先）。
        val building = if (location.isBlank() || location == UNKNOWN_LOCATION) {
            null
        } else {
            repository.findBuildingMatch(location)
        }
        // 楼层/房号已知的现代小区默认免爬；文字里出现显式爬楼/下楼词时不覆盖。
        val buildingCategory = BuildingCategoryClassifier.classify(
            location = location,
            floor = floor,
            roomNo = roomNo,
        )
        val noStairs = aiExtracted?.noStairs ?: if (
            buildingCategory == BuildingCategory.RESIDENTIAL_COMPOUND &&
            !EXPLICIT_CLIMB_HINT.containsMatchIn(rawText.orEmpty())
        ) {
            TriState.YES
        } else {
            OrderInference.inferNoStairs(
                deliveryMethod = parsed.deliveryMethod,
                elevatorType = building?.elevatorType,
                floor = floor,
                rawText = rawText,
            )
        }
        // 按提取的 location 文字解析地图坐标（先复用同址精调坐标，否则隐私门禁后正向地理编码），
        // 绝不再把骑手当前 GPS 误当订单地址。
        val reusable = if (location.isNotBlank() && location != UNKNOWN_LOCATION) {
            repository.findReusableCoordinates(location)
        } else {
            null
        }
        val resolved = if (reusable == null &&
            location.isNotBlank() && location != UNKNOWN_LOCATION
        ) {
            // AI 地标优先，合并调用方传入的小地图地标；去重后最多 5 条。
            val landmarks = (aiExtracted?.mapLandmarks.orEmpty() + referenceLandmarks)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(5)
            runCatching {
                addressGeocoder?.resolve(location, referenceLandmarks = landmarks)
            }.getOrNull()
        } else {
            null
        }
        // 门状态一致性收口：AI 优先；现代小区不继承旧楼栋门状态；门非完好则开门情况清空。
        val resolvedDoor: DoorStatus = aiExtracted?.doorIntact
            ?: if (buildingCategory == BuildingCategory.RESIDENTIAL_COMPOUND) {
                DoorStatus.UNKNOWN
            } else {
                building?.doorIntact ?: DoorStatus.UNKNOWN
            }
        val resolvedOpen: DoorOpenOption = if (resolvedDoor == DoorStatus.INTACT) {
            aiExtracted?.canOpenFromAbove
                ?: building?.canOpenFromAbove
                ?: DoorOpenOption.UNKNOWN
        } else {
            DoorOpenOption.UNKNOWN
        }
        val resolvedComeDown = aiExtracted?.willComeDown ?: when {
            resolvedOpen == DoorOpenOption.COME_DOWN -> TriState.YES
            parsed.deliveryMethod == DeliveryMethod.COME_DOWN -> TriState.YES
            else -> TriState.UNKNOWN
        }
        // 「免爬」时门状态整体隐藏：入库前强制清空，与编辑页契约一致。
        val noStairsFinal = noStairs
        val doorFinal = if (noStairsFinal == TriState.YES) DoorStatus.UNKNOWN else resolvedDoor
        val openFinal = if (noStairsFinal == TriState.YES) DoorOpenOption.UNKNOWN else resolvedOpen
        val draft = RecordDraft(
            location = location,
            orderNo = parsed.orderNo.orEmpty().trim(),
            gender = aiExtracted?.gender ?: parsed.gender ?: Gender.UNKNOWN,
            phoneTail = aiExtracted?.phoneTail?.takeIf { it.isNotBlank() }
                ?: parsed.phoneTail.orEmpty().trim(),
            floor = floor,
            roomNo = roomNo,
            doorIntact = doorFinal,
            canOpenFromAbove = openFinal,
            noStairs = noStairsFinal,
            willComeDown = resolvedComeDown,
            remark = aiExtracted?.remark?.trim()?.take(300)
                ?: parsed.remarkHint.orEmpty().trim().ifBlank {
                    // 订单文本没有处理提示时，带出楼栋档案的固定入口提示。
                    building?.let { profile ->
                        buildList {
                            if (profile.lockerInfo.isNotBlank()) {
                                add("柜点 ${profile.lockerInfo.take(20)}")
                            }
                            profile.accessTags.take(3).forEach { add(it) }
                            if (profile.notes.isNotBlank()) add(profile.notes.take(24))
                        }.joinToString(" · ").take(300)
                    }.orEmpty()
                },
            climbNote = aiExtracted?.climbNote?.trim()?.take(300).orEmpty(),
            phoneExt = parsed.phoneExt.orEmpty().trim(),
            accessCode = building?.accessCode.orEmpty().trim(),
            elevatorType = building?.elevatorType ?: ElevatorType.UNKNOWN,
            deliveryMethod = parsed.deliveryMethod ?: DeliveryMethod.UNKNOWN,
            trustList = aiExtracted?.trustList ?: trustList,
            latitude = reusable?.first ?: resolved?.latitude,
            longitude = reusable?.second ?: resolved?.longitude,
        )

        // Cross-ledger dedup runs before any media is copied so a duplicate leaves no orphan file.
        val duplicate = repository.findDuplicateRecord(draft)
        if (duplicate != null) {
            preImportedMedia?.let(mediaStore::deleteDraft)
            return@withContext Saved(
                recordId = duplicate.id,
                draft = draft,
                sourceLabel = sourceLabel,
                skippedDuplicate = true,
            )
        }

        var media: MediaDraft? = null
        val owned = preImportedMedia == null
        try {
            media = preImportedMedia?.copy(
                category = AttachmentCategory.ORDER_SCREENSHOT,
            ) ?: screenshotUri?.let {
                mediaStore.importFromUri(it).copy(
                    category = AttachmentCategory.ORDER_SCREENSHOT,
                )
            }
            val id = repository.save(
                draft = draft,
                recordId = null,
                pendingMedia = listOfNotNull(media),
                syncBuildingProfile = false,
                syncProfile = false,
            )
            Saved(recordId = id, draft = draft, sourceLabel = sourceLabel)
        } catch (error: Throwable) {
            if (owned) media?.let(mediaStore::deleteDraft)
            throw error
        }
    }

    /**
     * Only accepts a parsed location or a raw line that actually looks like an address. The first
     * line of a screenshot is routinely "美团外卖" or an order number, so it is never used blindly;
     * without a location the record is saved as [UNKNOWN_LOCATION] for the rider to finish.
     */
    private fun resolveLocation(parsed: ParsedOrder, rawText: String?): String {
        parsed.location?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.take(60) }
        rawText?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.firstOrNull { line ->
                line.length in 2..60 &&
                    ADDRESS_HINT.containsMatchIn(line) &&
                    !NON_ADDRESS_LINE.containsMatchIn(line)
            }
            ?.let { return it.take(60) }
        return UNKNOWN_LOCATION
    }

    companion object {
        const val UNKNOWN_LOCATION = "未知位置"

        private val ADDRESS_HINT = Regex(
            "小区|花园|公寓|大厦|苑|号楼|栋|单元|路|街|道|巷|广场|城|村|居|府|公馆",
        )
        private val NON_ADDRESS_LINE = Regex(
            "^(美团|饿了么|闪送|达达|顺丰|京东|订单|流水|取货|取餐|尾号|备注|#|￥|¥|\\d+$)",
        )

        /** 显式爬楼/下楼词：出现时不再按「现代小区默认免爬」处理。 */
        private val EXPLICIT_CLIMB_HINT = Regex(
            "不用爬|免爬|电梯直达|电梯上楼|送上楼|步梯|无电梯|没有电梯|电梯坏|电梯停" +
                "|电梯维修|走楼梯|要爬楼|爬楼梯|下楼拿|下来拿|下楼取|下来取",
        )
    }
}
