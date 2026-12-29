package com.quabtun.louji.data

import android.net.Uri
import com.quabtun.louji.data.ai.AiExtractedRecord
import com.quabtun.louji.data.ai.LocalPrivacyRedactor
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
        var location = aiExtracted?.location?.trim()?.takeIf { it.isNotEmpty() }
            ?: resolveLocation(parsed, rawText)
        val roomNo = aiExtracted?.roomNo?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.roomNo.orEmpty().trim()
        val floor = aiExtracted?.floor?.trim()?.takeIf { it.isNotEmpty() }
            ?: parsed.floor.orEmpty().trim().ifBlank {
                ClipboardOrderParser.deriveFloorFromRoom(roomNo).orEmpty()
            }
        // 合并后的公开地标（AI 优先 + 调用方小地图地标），去重后最多 5 条；提前算好供楼栋兜底复用。
        val landmarks = (aiExtracted?.mapLandmarks.orEmpty() + referenceLandmarks)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(5)
        // 楼栋档案继承：同址订单自动带出门禁/电梯/门状态（AI 字段优先）。
        var building = if (location.isBlank() || location == UNKNOWN_LOCATION) {
            null
        } else {
            repository.findBuildingMatch(location)
        }
        // 残缺地址兜底：location 残缺且未命中楼栋时，用前 3 个公开地标逐一匹配本机已存楼栋档案。
        if (building == null && isLocationIncomplete(location)) {
            building = landmarks.take(3).firstNotNullOfOrNull { landmark ->
                repository.findBuildingMatch(landmark)
            }
            // 命中且档案名可用时，仅在 location 仍残缺时补全（不丢弃用户原有楼栋号）。
            val profileName = building?.location?.trim().orEmpty()
            if (building != null && profileName.isNotEmpty() &&
                !LocalPrivacyRedactor.stripPlaceholders(profileName).isNullOrBlank() &&
                isLocationIncomplete(location)
            ) {
                location = mergeIncompleteLocation(location, profileName)
            }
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
            runCatching {
                addressGeocoder?.resolve(location, referenceLandmarks = landmarks)
            }.getOrNull()
        } else {
            null
        }
        // 残缺地址经地理编码命中后反哺具体位置：仅在 location 明显残缺时用匹配地名补全（合并而非替换，
        // 保留用户原有楼栋号）；完整地址保留原精确楼栋号，只写坐标，避免高德宽泛 POI 名覆盖。
        resolved?.matchedName?.let { matched ->
            if (isLocationIncomplete(location)) {
                val sanitized = LocalPrivacyRedactor.sanitizeExternalDestinationName(matched)
                if (sanitized.isNotBlank() && sanitized != "目的地") {
                    location = mergeIncompleteLocation(location, sanitized)
                }
            }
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

        /** 强地址主体词：含其一即视为完整地址（可保留用户精确楼栋号，不被 POI 名覆盖）。 */
        private val STRONG_ADDRESS_BODY = Regex(
            "小区|花园|公寓|大厦|苑|路|街|道|巷|村|广场|城|府|公馆|园区",
        )

        /** 楼栋/单元片段（companion 级预编译常量）。 */
        private val BUILDING_PART_HINT = Regex("栋|号楼|单元")

        /** 单个楼栋/单元/房号词元（`3栋`、`2号楼`、`A座`、`502`），用于识别「纯楼栋片段」。 */
        private val BUILDING_FRAGMENT_TOKEN = Regex(
            """[A-Za-z]?\d{1,4}\s*(?:号楼|栋|单元|座|幢|室|房|层|楼|号)?""",
        )

        /**
         * location 明显残缺：无任何强地址主体词，且属于以下任一情况——
         * - 纯楼栋/单元/房号片段（`3栋`、`2号楼`、`3栋2单元`）：不知道是哪个小区的，必须补主体地名；
         * - 极短且不含楼栋/单元词。
         */
        fun isLocationIncomplete(location: String): Boolean {
            val text = location.trim()
            if (text.isBlank()) return true
            if (STRONG_ADDRESS_BODY.containsMatchIn(text)) return false
            if (text.any { it.isDigit() } && BUILDING_FRAGMENT_TOKEN.replace(text, "").isBlank()) {
                return true
            }
            return text.length <= 4 && !BUILDING_PART_HINT.containsMatchIn(text)
        }

        /**
         * 借用楼栋档案名补全残缺地址：
         * - 未知/空白 → 直接采用档案名；
         * - 已有用户楼栋号（如 `3栋`）→ 保留原号并前置档案名（`某花园 3栋`），不丢弃用户输入；
         * - 档案名已涵盖原串（如 `某区万科中心` ⊇ `万科中心`）→ 直接用档案名，避免重复拼接；
         * - 若原串已含档案名则原样返回（幂等）。
         */
        fun mergeIncompleteLocation(location: String, profileName: String): String {
            val original = location.trim()
            val profile = profileName.trim()
            if (profile.isEmpty()) return original
            if (original.isEmpty() || original == UNKNOWN_LOCATION) return profile
            if (original.contains(profile)) return original
            if (profile.contains(original)) return profile
            return "$profile $original".trim()
        }
    }
}
