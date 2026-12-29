package com.quabtun.louji.ui.edit

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quabtun.louji.data.LocalMediaStore
import com.quabtun.louji.data.OrderTextRecognizer
import com.quabtun.louji.data.RecordRepository
import com.quabtun.louji.data.ShareIntake
import com.quabtun.louji.data.ai.AiAnalyzeOutcome
import com.quabtun.louji.data.ai.AiExtractedRecord
import com.quabtun.louji.data.ai.AiOrderAnalyzer
import com.quabtun.louji.data.ai.LocalPrivacyRedactor
import com.quabtun.louji.data.db.AttachmentEntity
import com.quabtun.louji.data.db.RecordEntity
import com.quabtun.louji.model.AttachmentCategory
import com.quabtun.louji.model.CustomerProfile
import com.quabtun.louji.model.DeliveryMethod
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.ElevatorType
import com.quabtun.louji.model.FormErrors
import com.quabtun.louji.model.Gender
import com.quabtun.louji.model.MediaDraft
import com.quabtun.louji.model.RecordDraft
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import com.quabtun.louji.model.withLegacyRemarkMigrated
import com.quabtun.louji.util.AddressGeocoder
import com.quabtun.louji.util.BuildingCategory
import com.quabtun.louji.util.BuildingCategoryClassifier
import com.quabtun.louji.util.ClipboardOrderParser
import com.quabtun.louji.util.FloorAutoFill
import com.quabtun.louji.util.FloorDecision
import com.quabtun.louji.util.OcrLayoutAnalyzer
import com.quabtun.louji.util.ParsedOrder
import com.quabtun.louji.util.StructuredOrderLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class RecordEditUiState(
    val draft: RecordDraft = RecordDraft(),
    val existingMedia: List<AttachmentEntity> = emptyList(),
    val pendingMedia: List<MediaDraft> = emptyList(),
    val removedMediaIds: Set<Long> = emptySet(),
    val errors: FormErrors = FormErrors(),
    val initialized: Boolean = false,
    val isEditing: Boolean = false,
    val saving: Boolean = false,
    val importing: Boolean = false,
    val recognizing: Boolean = false,
    val aiAnalyzing: Boolean = false,
    val message: String? = null,
    val loadFailed: Boolean = false,
    val recognizedFields: List<String> = emptyList(),
    /** True once the rider typed a floor by hand, so room edits no longer overwrite it. */
    val floorManuallyEdited: Boolean = false,
    /** True while the floor still comes from the room number's leading digit. */
    val floorAutoFilledFromRoom: Boolean = false,
    /** True while location came from a silent auto-locate, not the rider typing an order address. */
    val locationAutoFilled: Boolean = false,
    /** True while the address text is being matched to map coordinates. */
    val resolvingLocation: Boolean = false,
    /** True after the address text was successfully matched to map coordinates. */
    val locationCoordinateMatched: Boolean = false,
    /** 定位未匹配时的具体原因提示（门禁拦截 / 服务未初始化 / 查无此址等），为空时显示通用提示。 */
    val locationResolveHint: String? = null,
    /** 极端特例：识别为现代小区但确实要爬楼时，手动展开爬楼与门状态卡片。 */
    val manualShowClimbDoor: Boolean = false,
    /** 用户手动点过「要爬 / 免爬」，之后不再按地址类型自动改写。 */
    val noStairsManuallyEdited: Boolean = false,
    /** OCR 小地图周边公开地标（仅用于地图交叉校验，不写数据库）。 */
    val miniMapLandmarks: List<String> = emptyList(),
    /** Set when a save would duplicate a non-deleted record; the UI decides how to proceed. */
    val duplicateConflict: DuplicateRecordHit? = null,
)

data class DuplicateRecordHit(
    val recordId: Long,
    val location: String,
    val floor: String,
    val roomNo: String,
    val trustList: TrustList,
)

/** Result of one paste attempt: AI fields when available, otherwise the local parser. */
data class AiTextParseResult(
    val parsed: ParsedOrder,
    val extracted: AiExtractedRecord?,
    val usedAi: Boolean,
    val fallbackReason: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class RecordEditViewModel(
    private val repository: RecordRepository,
    private val mediaStore: LocalMediaStore,
    private val recognizer: OrderTextRecognizer,
    private val shareIntake: ShareIntake,
    private val aiOrderAnalyzer: AiOrderAnalyzer,
    private val addressGeocoder: AddressGeocoder? = null,
) : ViewModel() {
    private val _ui = MutableStateFlow(RecordEditUiState())
    val ui: StateFlow<RecordEditUiState> = _ui.asStateFlow()

    val recentLocations: StateFlow<List<String>> = repository.observeRecentLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Returning-customer profile matched from phone tail or building + room. */
    val customerMatch: StateFlow<CustomerProfile?> = _ui
        .map { it.draft.phoneTail to (it.draft.location to it.draft.roomNo) }
        .debounce(300)
        .distinctUntilChanged()
        .flatMapLatest { (tail, place) ->
            flow {
                val (location, room) = place
                val profile = if (tail.length == 4 || (location.isNotBlank() && room.isNotBlank())) {
                    repository.customerProfile(tail, location, room)
                } else {
                    CustomerProfile()
                }
                emit(profile.takeIf { it.hasHistory })
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var recordId: Long? = null
    private var initialDraft = RecordDraft()
    private var initialized = false
    private var saved = false
    private var addressResolveJob: Job? = null

    /** AI 已明确给出爬楼决策时，地址类型自动默认不得覆盖它。 */
    private var aiNoStairsExplicit = false

    fun initialize(
        requestedRecordId: Long?,
        duplicateId: Long? = null,
        initialLocation: String? = null,
        initialLatitude: Double? = null,
        initialLongitude: Double? = null,
        initialTrustList: TrustList = TrustList.WHITELIST,
    ) {
        if (initialized) return
        initialized = true
        viewModelScope.launch {
            try {
                val existingRecord = requestedRecordId
                    ?.takeIf { duplicateId == null }
                    ?.let { repository.getRecord(it) }
                val source = when {
                    duplicateId != null -> repository.getRecord(duplicateId)
                    requestedRecordId != null -> existingRecord
                    else -> null
                }
                if (requestedRecordId != null && duplicateId == null && source == null) {
                    _ui.update { it.copy(initialized = true, loadFailed = true) }
                    return@launch
                }
                val editingExisting = requestedRecordId != null && duplicateId == null &&
                    source != null
                var draft = when {
                    duplicateId != null -> source?.let { record ->
                        record.record.toDraft().copy(orderNo = "")
                    }
                    else -> source?.record?.toDraft()
                } ?: RecordDraft()

                // Unified 备注 field: older records only had personalityNote, so bring it back
                // into view instead of silently hiding history.
                draft = draft.withLegacyRemarkMigrated()

                // Legacy rows may still carry UNKNOWN; the product decision is now "stairs" by
                // default, and the normalized draft is also what unsaved-change detection uses.
                if (draft.noStairs == TriState.UNKNOWN) {
                    draft = draft.copy(noStairs = TriState.NO)
                }

                // Shared text (ACTION_SEND) is parsed once into the blank form.
                val shared = shareIntake.payload.value
                var sharedAi: AiExtractedRecord? = null
                var sharedImageFailed = false
                var sharedRecognizedFields: List<String> = emptyList()
                if (shared != null) {
                    shareIntake.consume()
                    shared.aiExtracted?.let { extracted ->
                        sharedAi = extracted
                        draft = draft.mergedWith(extracted, onlyBlank = true)
                        sharedRecognizedFields = sharedRecognizedFields + extracted.labels()
                    }
                    shared.text?.let { text ->
                        val parsed = ClipboardOrderParser.parse(text)
                        draft = draft.mergedWith(parsed)
                        sharedRecognizedFields = sharedRecognizedFields + parsed.labels()
                    }
                    // Reuse OCR/media produced by the receiving screen: the external URI may
                    // already be revoked, and a second OCR pass would double the cost.
                    val ocr = shared.ocr
                    if (ocr != null && ocr.rawText.isNotBlank()) {
                        val parsed = ClipboardOrderParser.parse(ocr.rawText)
                        draft = draft.mergedWith(parsed)
                        sharedRecognizedFields = sharedRecognizedFields + parsed.labels()
                    }
                    if (ocr != null && ocr.errorReason != null) {
                        _ui.update { it.copy(message = "识别未完成：${ocr.errorReason}") }
                    }
                    val media = shared.imageMedia ?: shared.imageUri?.let { uri ->
                        runCatching { mediaStore.importFromUri(uri) }.getOrNull()
                    }
                    if (media != null) {
                        _ui.update {
                            it.copy(
                                pendingMedia = it.pendingMedia + media.copy(
                                    category = AttachmentCategory.ORDER_SCREENSHOT,
                                ),
                            )
                        }
                    } else if (shared.imageUri != null) {
                        sharedImageFailed = true
                    }
                }
                // Prefill from an explicit place route ("记一单" at this location / map pick).
                if (draft.location.isBlank() && !initialLocation.isNullOrBlank()) {
                    draft = draft.copy(location = initialLocation.take(60))
                }
                // A map-picked coordinate is authoritative and suppresses the auto-locate pass.
                if (requestedRecordId == null && duplicateId == null &&
                    initialLatitude != null && initialLongitude != null &&
                    initialLatitude in -90.0..90.0 && initialLongitude in -180.0..180.0
                ) {
                    draft = draft.copy(
                        latitude = initialLatitude,
                        longitude = initialLongitude,
                    )
                }
                // Brand-new records start in the list the caller asked for (ledger tab); an AI
                // classification from the shared text still wins when it found one.
                if (requestedRecordId == null && duplicateId == null) {
                    draft = draft.copy(trustList = sharedAi?.trustList ?: initialTrustList)
                }

                // A hand-written floor on an existing record stays authoritative. An explicit
                // floor returned by the model is treated the same way.
                var floorDecision = FloorDecision(
                    floor = draft.floor,
                    manuallyEdited = (editingExisting && draft.floor.isNotBlank()) ||
                        sharedAi?.floor != null,
                )
                if (draft.floor.isBlank()) {
                    floorDecision = FloorAutoFill.fromRoom(draft.roomNo, floorDecision)
                    draft = draft.copy(floor = floorDecision.floor)
                } else if (!floorDecision.manuallyEdited &&
                    ClipboardOrderParser.deriveFloorFromRoom(draft.roomNo) == draft.floor
                ) {
                    // Shared/parsed orders carry the room only; the floor was derived on the way in.
                    floorDecision = floorDecision.copy(autoFilledFromRoom = true)
                }

                // AI 明确给了爬楼决策就不再按地址类型改；新建记录按建筑类型给合理默认。
                if (sharedAi?.noStairs != null) aiNoStairsExplicit = true
                draft = applyCategoryDefault(
                    draft = draft,
                    isEditing = editingExisting,
                    noStairsManuallyEdited = false,
                    aiNoStairsExplicit = aiNoStairsExplicit,
                )

                val attachments = if (duplicateId == null) {
                    source?.attachments.orEmpty()
                } else {
                    emptyList()
                }
                recordId = requestedRecordId?.takeIf { duplicateId == null }
                initialDraft = draft
                _ui.update {
                    it.copy(
                        draft = draft,
                        existingMedia = attachments,
                        initialized = true,
                        isEditing = recordId != null,
                        loadFailed = false,
                        floorManuallyEdited = floorDecision.manuallyEdited,
                        floorAutoFilledFromRoom = floorDecision.autoFilledFromRoom,
                        recognizedFields = sharedRecognizedFields.distinct(),
                        message = when {
                            sharedImageFailed -> "分享的图片无法读取，可重新添加"
                            sharedAi != null -> "AI 已识别并填入"
                            else -> it.message
                        },
                    )
                }
                // 系统分享/自动导入的地址没有坐标时，按地址文字自动寻找地图位置（绝不用当前 GPS 代替）。
                if (shared != null && draft.location.isNotBlank() &&
                    draft.latitude == null && draft.longitude == null
                ) {
                    resolveLocationCoordinates()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                _ui.update { it.copy(initialized = true, loadFailed = true) }
            }
        }
    }

    fun setNoStairs(value: TriState) = _ui.update { state ->
        // 手动选择后，地址类型自动默认不再改写用户的决定。
        // 选「免爬」时门状态区块会被隐藏：同步清空门状态/开门情况，避免隐藏脏数据静默入库。
        val clearDoor = value == TriState.YES
        val revertComeDown = clearDoor && willComeDownAutoSynced
        if (revertComeDown) willComeDownAutoSynced = false
        state.copy(
            draft = state.draft.copy(
                noStairs = value,
                doorIntact = if (clearDoor) DoorStatus.UNKNOWN else state.draft.doorIntact,
                canOpenFromAbove = if (clearDoor) {
                    DoorOpenOption.UNKNOWN
                } else {
                    state.draft.canOpenFromAbove
                },
                willComeDown = if (revertComeDown) {
                    TriState.UNKNOWN
                } else {
                    state.draft.willComeDown
                },
            ),
            noStairsManuallyEdited = true,
        )
    }

    fun setGender(value: Gender) = updateDraft { copy(gender = value) }

    /** `willComeDown` 是否由「门好但下来拿」自动联动；用户手选或切换后应可逆回退。 */
    private var willComeDownAutoSynced = false

    fun setWillComeDown(value: TriState) {
        // 用户手选优先级最高，解除自动联动。
        willComeDownAutoSynced = false
        updateDraft { copy(willComeDown = value) }
    }

    /** 门状态：切到损坏/没有门时，开门情况立即失效，避免旧子选项残留。 */
    fun setDoorIntact(value: DoorStatus) {
        _ui.update { state ->
            val prevOpen = state.draft.canOpenFromAbove
            val revertComeDown = value != DoorStatus.INTACT &&
                prevOpen == DoorOpenOption.COME_DOWN &&
                willComeDownAutoSynced
            if (revertComeDown) willComeDownAutoSynced = false
            state.copy(
                draft = state.draft.copy(
                    doorIntact = value,
                    canOpenFromAbove = if (value == DoorStatus.INTACT) {
                        prevOpen
                    } else {
                        DoorOpenOption.UNKNOWN
                    },
                    willComeDown = if (revertComeDown) {
                        TriState.UNKNOWN
                    } else {
                        state.draft.willComeDown
                    },
                ),
            )
        }
    }

    /** 开门情况：选「门好但下来拿」联动会下楼；改选其他项时自动回退该联动。 */
    fun setCanOpenFromAbove(value: DoorOpenOption) {
        _ui.update { state ->
            var willComeDown = state.draft.willComeDown
            if (value == DoorOpenOption.COME_DOWN) {
                if (willComeDown != TriState.YES) {
                    willComeDown = TriState.YES
                    willComeDownAutoSynced = true
                }
            } else if (willComeDownAutoSynced) {
                willComeDown = TriState.UNKNOWN
                willComeDownAutoSynced = false
            }
            state.copy(
                draft = state.draft.copy(
                    canOpenFromAbove = value,
                    willComeDown = willComeDown,
                ),
            )
        }
    }

    /** 展开「爬楼与门状态」（老楼特例入口）。 */
    fun toggleManualClimbDoor() = _ui.update {
        it.copy(manualShowClimbDoor = !it.manualShowClimbDoor)
    }

    /**
     * 收起爬楼与门状态：新建单在小区下收起时清空未保存的门状态/开门情况/爬楼说明，
     * 避免脏数据被隐藏后静默入库（编辑历史记录不自动清空，交由用户显式修改）。
     */
    fun collapseClimbDoor() {
        _ui.update { state ->
            state.copy(
                manualShowClimbDoor = false,
                draft = if (!state.isEditing) {
                    state.draft.copy(
                        doorIntact = DoorStatus.UNKNOWN,
                        canOpenFromAbove = DoorOpenOption.UNKNOWN,
                        climbNote = "",
                    )
                } else {
                    state.draft
                },
            )
        }
    }

    /** Manual text edits keep a valid cached coordinate unless the rider clears the place. */
    fun setLocation(value: String) = _ui.update { state ->
        val location = value.take(60)
        val cleared = location.isBlank()
        val previous = state.draft.location
        // 手动修改位置文字：清掉旧坐标（它们不再对应该地址），并防抖触发按文字寻址。
        val textChanged = location.trim() != previous.trim()
        val draft = if (cleared || textChanged) {
            state.draft.copy(location = location, latitude = null, longitude = null)
        } else {
            state.draft.copy(location = location)
        }
        state.copy(
            locationAutoFilled = false,
            locationCoordinateMatched = if (cleared || textChanged) {
                false
            } else {
                state.locationCoordinateMatched
            },
            locationResolveHint = if (cleared || textChanged) {
                null
            } else {
                state.locationResolveHint
            },
            draft = state.withCategoryDefault(draft),
        )
    }.also {
        scheduleAddressResolve(LOCATION_INPUT_DEBOUNCE_MS)
    }

    /** Result of a successful "use current location": text plus the pin behind it. */
    fun setLocationWithCoordinates(location: String, latitude: Double?, longitude: Double?) {
        // 悬浮地图校验结果优先：取消在途防抖寻址，防止旧查询覆盖刚校验好的坐标。
        addressResolveJob?.cancel()
        addressResolveJob = null
        _ui.update { state ->
            val next = state.withCategoryDefault(
                state.draft.copy(location = location.take(60)),
            )
            state.copy(
                locationAutoFilled = false,
                locationCoordinateMatched = latitude != null && longitude != null,
                locationResolveHint = null,
                resolvingLocation = false,
                draft = next.withCoordinates(latitude, longitude),
            )
        }
    }

    /** Silent auto-locate on entry: fill location + coordinates but mark it as a placeholder. */
    fun setAutoLocatedLocation(location: String, latitude: Double?, longitude: Double?) {
        _ui.update { state ->
            val next = state.draft.copy(location = location.take(60))
            state.copy(
                locationAutoFilled = true,
                draft = next.withCoordinates(latitude, longitude),
            )
        }
    }

    /** Coordinates without a usable place name: keep the label untouched. */
    fun setCoordinates(latitude: Double?, longitude: Double?) {
        _ui.update { state -> state.copy(draft = state.draft.withCoordinates(latitude, longitude)) }
    }

    /**
     * 仅依据当前 draft.location 文字查找地图坐标（绝不调用当前 GPS 直接定位）：
     * 先复用同址精调坐标，否则经 AddressGeocoder 隐私门禁后正向地理编码；
     * 代际校验保证旧地址的慢回调不会覆盖新地址。
     */
    fun resolveLocationCoordinates(force: Boolean = false) {
        val location = _ui.value.draft.location.trim()
        if (location.isEmpty()) {
            addressResolveJob?.cancel()
            _ui.update {
                it.copy(
                    resolvingLocation = false,
                    locationCoordinateMatched = false,
                    locationResolveHint = null,
                )
            }
            return
        }
        val state = _ui.value
        // 同地址已有坐标且未在解析中时跳过，避免重复请求；force=true（按钮/地址变更）强制重来。
        if (!force && state.draft.latitude != null && state.draft.longitude != null &&
            !state.resolvingLocation
        ) {
            return
        }
        addressResolveJob?.cancel()
        addressResolveJob = viewModelScope.launch {
            performAddressResolve(location)
        }
    }

    /** 公开的工作城市/区县提示（仅省/市/区县名，绝不含精确街道/门牌/房号）；全空则 null。 */
    private fun currentWorkRegionHint(): String? = listOf(
        addressGeocoder?.currentWorkCity().orEmpty(),
        addressGeocoder?.currentWorkDistrict().orEmpty(),
    ).filter { it.isNotBlank() }.joinToString("").takeIf { it.isNotBlank() }

    /** 防抖触发按文字寻址（手动输入位置时用，避免输入中途频繁请求）。 */
    private fun scheduleAddressResolve(delayMs: Long) {
        addressResolveJob?.cancel()
        addressResolveJob = viewModelScope.launch {
            delay(delayMs)
            performAddressResolve(_ui.value.draft.location.trim())
        }
    }

    private suspend fun performAddressResolve(location: String) {
        if (location.isEmpty()) {
            _ui.update {
                it.copy(
                    resolvingLocation = false,
                    locationCoordinateMatched = false,
                    locationResolveHint = null,
                )
            }
            return
        }
        _ui.update {
            it.copy(
                resolvingLocation = true,
                locationCoordinateMatched = false,
                locationResolveHint = null,
            )
        }
        val landmarks = _ui.value.miniMapLandmarks
        val resolved = runCatching {
            repository.findReusableCoordinates(location)
                ?: addressGeocoder?.resolve(location, referenceLandmarks = landmarks)
                    ?.let { it.latitude to it.longitude }
        }.getOrNull()
        val failureHint = if (resolved == null) {
            val publicLoc = runCatching {
                ClipboardOrderParser.splitAddress(location).location
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: location
            when {
                addressGeocoder == null -> "未初始化地图解析服务，请手动点击定位按钮选点"
                LocalPrivacyRedactor.shouldBlockExternalMapSearch(publicLoc) ->
                    "地址含敏感词或纯房号，已跳过联网寻址，请手动调整"
                else -> "未按「$location」匹配到坐标，可精简到小区/路名或点定位拖动"
            }
        } else {
            null
        }
        _ui.update { state ->
            // 代际校验：查询期间地址被改过则丢弃旧结果。
            if (state.draft.location.trim() != location) {
                state
            } else if (resolved != null) {
                state.copy(
                    resolvingLocation = false,
                    locationCoordinateMatched = true,
                    locationResolveHint = null,
                    locationAutoFilled = false,
                    draft = state.draft.copy(
                        latitude = resolved.first,
                        longitude = resolved.second,
                    ),
                )
            } else {
                state.copy(
                    resolvingLocation = false,
                    locationCoordinateMatched = false,
                    locationResolveHint = failureHint,
                )
            }
        }
    }

    fun setOrderNo(value: String) = updateDraft { copy(orderNo = value.take(60)) }

    fun setPhoneTail(value: String) = updateDraft {
        copy(phoneTail = value.filter(Char::isDigit).take(4))
    }

    fun setPhoneExt(value: String) = updateDraft {
        copy(phoneExt = value.filter(Char::isDigit).take(8))
    }

    fun setAccessCode(value: String) = updateDraft { copy(accessCode = value.take(24)) }

    /**
     * Typing a floor by hand locks it: later room edits must not silently rewrite what the
     * rider just corrected. Clearing it unlocks the auto-derivation again.
     */
    fun setFloor(value: String) = _ui.update { state ->
        val decision = FloorAutoFill.fromFloorInput(value)
        state.copy(
            draft = state.withCategoryDefault(state.draft.copy(floor = decision.floor)),
            floorManuallyEdited = decision.manuallyEdited,
            floorAutoFilledFromRoom = decision.autoFilledFromRoom,
        )
    }

    /**
     * 302 → 3, 1804 → 1, A502 → 5. Auto-fills only while the floor is still derived (or blank),
     * so a manual correction survives further room edits.
     */
    fun setRoomNo(value: String) = _ui.update { state ->
        val roomNo = value.take(24)
        val decision = FloorAutoFill.fromRoom(roomNo, state.floorDecision())
        state.copy(
            draft = state.withCategoryDefault(
                state.draft.copy(roomNo = roomNo, floor = decision.floor),
            ),
            floorManuallyEdited = decision.manuallyEdited,
            floorAutoFilledFromRoom = decision.autoFilledFromRoom,
        )
    }

    fun setElevatorType(value: ElevatorType) = updateDraft { copy(elevatorType = value) }

    fun setDeliveryMethod(value: DeliveryMethod) = updateDraft { copy(deliveryMethod = value) }

    fun setWarning(value: Boolean) = updateDraft { copy(isWarning = value) }

    fun setTrustList(value: TrustList) = updateDraft { copy(trustList = value) }

    fun dismissDuplicateConflict() = _ui.update { it.copy(duplicateConflict = null) }

    fun setPersonalityNote(value: String) = updateDraft { copy(personalityNote = value.take(200)) }

    fun setRemark(value: String) = updateDraft { copy(remark = value.take(300)) }

    fun setClimbNote(value: String) = updateDraft { copy(climbNote = value.take(300)) }

    fun toggleTag(tag: String) = updateDraft {
        val tags = if (tag in personalityTags) {
            personalityTags - tag
        } else {
            (personalityTags + tag).take(12)
        }
        copy(personalityTags = tags)
    }

    fun addCaptured(media: MediaDraft) {
        if (mediaCount() >= MAX_MEDIA) {
            _ui.update { it.copy(message = "一条记录最多 $MAX_MEDIA 个附件") }
            mediaStore.deleteDraft(media)
            return
        }
        _ui.update { it.copy(pendingMedia = it.pendingMedia + media, message = null) }
    }

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _ui.update { it.copy(importing = true, message = null) }
            val added = mutableListOf<MediaDraft>()
            var failure: String? = null
            var count = mediaCount()
            var firstImageSeen = false
            for (uri in uris) {
                if (count >= MAX_MEDIA) {
                    failure = "一条记录最多 $MAX_MEDIA 个附件"
                    break
                }
                try {
                    val draft = mediaStore.importFromUri(uri)
                    // Photo Picker URIs commonly have no file extension, so the imported type —
                    // not `lastPathSegment` — decides what counts as the order screenshot.
                    val isFirstImage = !firstImageSeen &&
                        draft.type == com.quabtun.louji.model.MediaType.IMAGE
                    if (isFirstImage) firstImageSeen = true
                    added += if (isFirstImage) {
                        draft.copy(category = AttachmentCategory.ORDER_SCREENSHOT)
                    } else {
                        draft
                    }
                    count++
                } catch (error: Throwable) {
                    failure = error.message ?: "有文件导入失败"
                }
            }
            _ui.update {
                it.copy(
                    pendingMedia = it.pendingMedia + added,
                    importing = false,
                    message = failure,
                )
            }
        }
    }

    fun removePending(media: MediaDraft) {
        mediaStore.deleteDraft(media)
        _ui.update { state -> state.copy(pendingMedia = state.pendingMedia - media) }
    }

    /** Swaps a draft for its annotated version, keeping position and category. */
    fun replacePending(old: MediaDraft, annotated: MediaDraft) {
        val index = _ui.value.pendingMedia.indexOf(old)
        if (index < 0) {
            mediaStore.deleteDraft(annotated)
            return
        }
        mediaStore.deleteDraft(old)
        _ui.update { state ->
            val next = state.pendingMedia.toMutableList()
            next[index] = annotated
            state.copy(pendingMedia = next)
        }
    }

    fun removeExisting(attachmentId: Long) {
        _ui.update { it.copy(removedMediaIds = it.removedMediaIds + attachmentId) }
    }

    fun setPendingCategory(media: MediaDraft, category: AttachmentCategory) {
        _ui.update {
            it.copy(
                pendingMedia = it.pendingMedia.map { item ->
                    if (item == media) item.copy(category = category) else item
                },
            )
        }
    }

    fun setExistingCategory(attachmentId: Long, category: AttachmentCategory) {
        viewModelScope.launch { repository.setAttachmentCategory(attachmentId, category) }
        _ui.update {
            it.copy(
                existingMedia = it.existingMedia.map { item ->
                    if (item.id == attachmentId) item.copy(category = category) else item
                },
            )
        }
    }

    fun clearMessage() {
        _ui.update { it.copy(message = null) }
    }

    /**
     * Paste path: try the configured model first, then fall back to [ClipboardOrderParser].
     * The callback always runs on the main dispatcher and never throws.
     */
    fun parsePastedTextForFill(text: String, onResult: (AiTextParseResult) -> Unit) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            onResult(AiTextParseResult(ClipboardOrderParser.parse(""), null, usedAi = false))
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(aiAnalyzing = true, message = null) }
            val outcome = runCatching {
                aiOrderAnalyzer.analyze(
                    text = trimmed,
                    imageUri = null,
                    overrideTrustList = _ui.value.draft.trustList,
                    workRegionHint = currentWorkRegionHint(),
                )
            }.getOrElse {
                if (it is CancellationException) throw it
                AiAnalyzeOutcome.Failed("AI 分析失败")
            }
            _ui.update { it.copy(aiAnalyzing = false) }
            when (outcome) {
                is AiAnalyzeOutcome.Success -> onResult(
                    AiTextParseResult(
                        parsed = outcome.extracted.toParsedOrder(),
                        extracted = outcome.extracted,
                        usedAi = true,
                    ),
                )
                is AiAnalyzeOutcome.Failed -> onResult(
                    AiTextParseResult(
                        parsed = ClipboardOrderParser.parse(trimmed),
                        extracted = null,
                        usedAi = false,
                        fallbackReason = outcome.reason,
                    ),
                )
                AiAnalyzeOutcome.NotConfigured -> onResult(
                    AiTextParseResult(
                        parsed = ClipboardOrderParser.parse(trimmed),
                        extracted = null,
                        usedAi = false,
                    ),
                )
            }
        }
    }

    /** Merges every field the model returned; existing rider input is preserved unless overwrite. */
    fun applyAiExtracted(extracted: AiExtractedRecord, overwrite: Boolean = false) {
        // 先记录写入前地址，避免写入后再比较导致 changed 判断颠倒。
        val previousLocation = _ui.value.draft.location.trim()
        _ui.update { state ->
            state.withAiExtraction(extracted, overwrite).copy(message = "AI 已识别并填入")
        }
        // AI 写入新地址后清掉旧坐标并立即按文字寻找地图位置。
        val afterState = _ui.value
        val afterLocation = afterState.draft.location.trim()
        val locationChanged = afterLocation.isNotEmpty() && afterLocation != previousLocation
        val missingCoords = afterLocation.isNotEmpty() &&
            (afterState.draft.latitude == null || afterState.draft.longitude == null)
        if (locationChanged) {
            _ui.update {
                it.copy(
                    locationCoordinateMatched = false,
                    draft = it.draft.copy(latitude = null, longitude = null),
                )
            }
            resolveLocationCoordinates(force = true)
        } else if (missingCoords) {
            resolveLocationCoordinates()
        }
    }

    /**
     * OCR a screenshot, attach it as the order screenshot and fill whatever parsed cleanly.
     *
     * When [onParsed] is provided the caller owns the write (so the UI can show one shared
     * overwrite confirmation for clipboard, OCR and voice); the parsed fields are not applied
     * here.
     */
    fun recognizeImage(
        uri: Uri,
        attach: Boolean = true,
        onAiExtracted: ((AiExtractedRecord) -> Unit)? = null,
        onParsed: ((ParsedOrder) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            _ui.update { it.copy(recognizing = true, message = null) }
            // The screenshot is attached first: a failed parse must never lose the rider's image.
            var importFailure: String? = null
            if (attach && mediaCount() < MAX_MEDIA) {
                val media = runCatching { mediaStore.importFromUri(uri) }.getOrNull()
                if (media != null) {
                    val asOrder = media.copy(category = AttachmentCategory.ORDER_SCREENSHOT)
                    _ui.update { state ->
                        state.copy(pendingMedia = state.pendingMedia + asOrder)
                    }
                } else {
                    importFailure = "截图无法读取，未挂到记录上"
                }
            }

            // 若用户启用了「视觉大模型直接看图」，直接把图片发给大模型，彻底跳过离线 ML Kit OCR。
            _ui.update { it.copy(aiAnalyzing = true) }
            val useVision = runCatching { aiOrderAnalyzer.isVisionEnabled() }.getOrDefault(false)
            if (useVision) {
                val visionOutcome = runCatching {
                    aiOrderAnalyzer.analyze(
                        text = "",
                        imageUri = uri,
                        overrideTrustList = _ui.value.draft.trustList,
                        workRegionHint = currentWorkRegionHint(),
                    )
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    AiAnalyzeOutcome.Failed("视觉大模型识别失败")
                }
                _ui.update { it.copy(recognizing = false, aiAnalyzing = false) }
                when (visionOutcome) {
                    is AiAnalyzeOutcome.Success -> {
                        val extracted = visionOutcome.extracted
                        if (onAiExtracted != null) {
                            onAiExtracted(extracted)
                        } else {
                            applyAiExtracted(extracted, overwrite = false)
                            _ui.update { it.copy(message = "视觉大模型已识别并填入") }
                        }
                    }
                    is AiAnalyzeOutcome.Failed -> _ui.update {
                        it.copy(message = "视觉大模型识别失败：${visionOutcome.reason}")
                    }
                    AiAnalyzeOutcome.NotConfigured -> _ui.update {
                        it.copy(message = "请先在设置中启用并配置视觉大模型")
                    }
                }
                return@launch
            }

            // 未开启视觉模型时：跑一次本地 OCR，文本复用于 AI 与本地规则回退。
            val ocr = runCatching { recognizer.analyze(uri) }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    com.quabtun.louji.data.OcrResult(
                        errorReason = error.message ?: "识别失败",
                    )
                }

            if (ocr.rawText.isNotBlank()) {
                // analyze() 会在发起网络请求前先做一次空间布局分析，用回调接住结果供下面两条路径复用；
                // 但未配置 / 缺 key 等提前返回不会触发回调，所以取用处仍以重算兜底。
                var analyzedLayout: StructuredOrderLayout? = null
                val aiOutcome = runCatching {
                    aiOrderAnalyzer.analyze(
                        text = "",
                        imageUri = null,
                        preExtractedOcr = ocr,
                        overrideTrustList = _ui.value.draft.trustList,
                        workRegionHint = currentWorkRegionHint(),
                        onLayoutReady = { analyzedLayout = it },
                    )
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    AiAnalyzeOutcome.Failed("AI 分析失败")
                }
                if (aiOutcome is AiAnalyzeOutcome.Success &&
                    aiOutcome.extracted.hasUsableFields()
                ) {
                    val extracted = aiOutcome.extracted
                    // AI 成功也补齐小地图地标：编辑页打开「地图校验」时始终持有小地图交叉锚点。
                    val aiLayout = analyzedLayout ?: OcrLayoutAnalyzer.analyze(ocr)
                    val mergedLandmarks = (extracted.mapLandmarks + aiLayout.miniMapLandmarks)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .take(5)
                    _ui.update {
                        it.copy(
                            recognizing = false,
                            aiAnalyzing = false,
                            miniMapLandmarks = if (mergedLandmarks.isEmpty()) {
                                it.miniMapLandmarks
                            } else {
                                mergedLandmarks
                            },
                        )
                    }
                    if (onAiExtracted != null) {
                        onAiExtracted(extracted)
                    } else {
                        // 无回调路径同样走统一写入（含按地址自动寻址）。
                        applyAiExtracted(extracted, overwrite = false)
                        _ui.update { state ->
                            state.copy(
                                recognizing = false,
                                aiAnalyzing = false,
                                message = "AI 已识别并填入",
                            )
                        }
                    }
                    return@launch
                }
                _ui.update { it.copy(aiAnalyzing = false) }

                // AI 失败/未配置：复用刚才那次 OCR 文本走本地解析，不再重跑 OCR。
                // 先用空间布局分析裁出订单核心区并取小地图公开地标，纯文本也能精准取名。
                // 楼层兜底必须在 isEmpty 判断与 recognizedFields 展示之前合并，
                // 否则确认弹窗会漏掉「楼层」字段。
                val layout = analyzedLayout ?: OcrLayoutAnalyzer.analyze(ocr)
                val parsed = withMiniMapFloor(
                    parsed = ClipboardOrderParser.parse(layout.coreText.ifBlank { ocr.rawText }),
                    floorHint = layout.miniMapFloorHint,
                )
                val aiReason = (aiOutcome as? AiAnalyzeOutcome.Failed)?.reason
                if (parsed.isEmpty) {
                    _ui.update {
                        it.copy(
                            recognizing = false,
                            message = when {
                                aiReason != null ->
                                    "AI 识别失败（$aiReason），未提取到有效字段，请手动补充"
                                else -> "未识别到有效订单字段，请手动填写" +
                                    (importFailure?.let { "（$it）" } ?: "")
                            },
                        )
                    }
                    return@launch
                }
                if (onParsed != null) {
                    _ui.update {
                        it.copy(
                            recognizing = false,
                            recognizedFields = parsed.labels(),
                            miniMapLandmarks = layout.miniMapLandmarks,
                            message = aiReason?.let { "AI 暂不可用（$it），已由本地规则识别填入" }
                                ?: "已识别 ${parsed.labels().size} 项，确认后填入",
                        )
                    }
                    onParsed(parsed)
                    return@launch
                }
                applyParsedDraft(parsed, overwrite = false)
                _ui.update {
                    it.copy(
                        recognizing = false,
                        recognizedFields = parsed.labels(),
                        miniMapLandmarks = layout.miniMapLandmarks,
                        message = aiReason?.let { "AI 暂不可用（$it），已由本地规则识别填入" }
                            ?: ("已识别并填入：" + parsed.labels().joinToString("、")),
                    )
                }
                return@launch
            }

            _ui.update {
                it.copy(
                    recognizing = false,
                    aiAnalyzing = false,
                    message = listOfNotNull(ocr.errorReason, importFailure)
                        .firstOrNull()
                        ?.let { reason -> "识别未完成：$reason" }
                        ?: "没识别到文字，可手动填写",
                )
            }
        }
    }

    fun applyParsed(parsed: ParsedOrder, overwrite: Boolean) {
        // 先记录写入前地址，避免写入后再比较导致 changed 判断颠倒。
        val previousLocation = _ui.value.draft.location.trim()
        applyParsedDraft(parsed, overwrite)
        _ui.update { it.copy(recognizedFields = parsed.labels()) }
        // 剪贴板/本地 OCR 写入新地址后清掉旧坐标并立即按文字寻找地图位置。
        val afterState = _ui.value
        val afterLocation = afterState.draft.location.trim()
        val locationChanged = afterLocation.isNotEmpty() && afterLocation != previousLocation
        val missingCoords = afterLocation.isNotEmpty() &&
            (afterState.draft.latitude == null || afterState.draft.longitude == null)
        if (locationChanged) {
            _ui.update {
                it.copy(
                    locationCoordinateMatched = false,
                    draft = it.draft.copy(latitude = null, longitude = null),
                )
            }
            resolveLocationCoordinates(force = true)
        } else if (missingCoords) {
            resolveLocationCoordinates()
        }
    }

    fun applyVoiceText(text: String) {
        val parsed = ClipboardOrderParser.parse(text)
        applyParsedDraft(parsed, overwrite = true)
        applyVoiceRemarks(text)
    }

    /**
     * Voice-only extras: climb hints and the spoken text itself. Kept separate from field filling
     * so the edit screen can confirm field overwrites first and then append the remark.
     */
    fun applyVoiceRemarks(text: String) {
        updateDraft {
            var next = this
            val lower = text
            if (Regex("免爬|不用爬|电梯直达|放外卖柜").containsMatchIn(lower)) {
                next = next.copy(noStairs = TriState.YES)
            } else if (Regex("要爬|没电梯|步梯|爬楼").containsMatchIn(lower)) {
                next = next.copy(noStairs = TriState.NO)
            }
            val note = next.remark
            next.copy(
                remark = if (note.isBlank()) text.take(300) else (note + " " + text).take(300),
            ).normalizeDoorForNoStairs()
        }
    }

    fun save(onSaved: (Long) -> Unit) {
        val state = _ui.value
        if (state.saving) return
        val errors = validate(state)
        if (errors.hasAny) {
            _ui.update { it.copy(errors = errors) }
            return
        }
        _ui.update {
            it.copy(saving = true, errors = FormErrors(), message = null, duplicateConflict = null)
        }
        viewModelScope.launch {
            try {
                // 保存前兜底：有位置文字却没有坐标时，快速同步解析一次再入库
                //（先复用同址精调坐标，否则 3s 超时内按文字正向地理编码）。
                var draftToSave = state.draft.normalizeDoorForNoStairs()
                if (draftToSave.location.isNotBlank() &&
                    (draftToSave.latitude == null || draftToSave.longitude == null)
                ) {
                    val location = draftToSave.location.trim()
                    val reusable = repository.findReusableCoordinates(location)
                    val landmarks = state.miniMapLandmarks
                    val resolved = reusable ?: withTimeoutOrNull(3_000) {
                        addressGeocoder?.resolve(location, referenceLandmarks = landmarks)
                            ?.let { it.latitude to it.longitude }
                    }
                    if (resolved != null) {
                        draftToSave = draftToSave.copy(
                            latitude = resolved.first,
                            longitude = resolved.second,
                        )
                        _ui.update { it.copy(draft = draftToSave) }
                    }
                }
                val duplicate = repository.findDuplicateRecord(
                    draft = draftToSave,
                    excludeRecordId = recordId,
                )
                if (duplicate != null) {
                    _ui.update {
                        it.copy(
                            saving = false,
                            duplicateConflict = DuplicateRecordHit(
                                recordId = duplicate.id,
                                location = duplicate.location,
                                floor = duplicate.floor,
                                roomNo = duplicate.roomNo,
                                trustList = duplicate.trustList,
                            ),
                        )
                    }
                    return@launch
                }
                val id = repository.save(
                    draft = draftToSave,
                    recordId = recordId,
                    pendingMedia = state.pendingMedia,
                    removedAttachmentIds = state.removedMediaIds,
                    syncBuildingProfile = false,
                    syncProfile = false,
                )
                saved = true
                _ui.update {
                    it.copy(
                        saving = false,
                        pendingMedia = emptyList(),
                        removedMediaIds = emptySet(),
                    )
                }
                onSaved(id)
            } catch (error: Throwable) {
                _ui.update {
                    it.copy(saving = false, message = error.message ?: "保存失败，请重试")
                }
            }
        }
    }

    fun discard() {
        if (_ui.value.saving) return
        _ui.value.pendingMedia.forEach(mediaStore::deleteDraft)
        _ui.update { it.copy(pendingMedia = emptyList()) }
    }

    fun hasUnsavedChanges(): Boolean {
        val state = _ui.value
        return state.initialized &&
            (state.draft != initialDraft ||
                state.pendingMedia.isNotEmpty() ||
                state.removedMediaIds.isNotEmpty())
    }

    fun mediaCount(): Int {
        val state = _ui.value
        return state.existingMedia.count { it.id !in state.removedMediaIds } + state.pendingMedia.size
    }

    private fun updateDraft(transform: RecordDraft.() -> RecordDraft) {
        _ui.update { state ->
            state.copy(draft = state.withCategoryDefault(state.draft.transform()))
        }
    }

    private fun RecordEditUiState.withCategoryDefault(draft: RecordDraft): RecordDraft =
        applyCategoryDefault(
            draft = draft,
            isEditing = isEditing,
            noStairsManuallyEdited = noStairsManuallyEdited,
            aiNoStairsExplicit = aiNoStairsExplicit,
        )

    /**
     * 新建记录按地址类型给爬楼默认值：现代小区默认免爬、老楼/街巷默认要爬。
     * 用户手动选过、AI 明确给过、或正在编辑历史记录时一律不覆盖。
     */
    private fun applyCategoryDefault(
        draft: RecordDraft,
        isEditing: Boolean,
        noStairsManuallyEdited: Boolean,
        aiNoStairsExplicit: Boolean,
    ): RecordDraft {
        if (isEditing || noStairsManuallyEdited || aiNoStairsExplicit) return draft
        val category = BuildingCategoryClassifier.classify(
            location = draft.location,
            floor = draft.floor,
            roomNo = draft.roomNo,
            extraHint = listOf(draft.climbNote, draft.remark)
                .filter { it.isNotBlank() }
                .joinToString(" "),
        )
        val normalized = when (category) {
            BuildingCategory.RESIDENTIAL_COMPOUND ->
                if (draft.noStairs == TriState.YES) draft else draft.copy(noStairs = TriState.YES)
            BuildingCategory.OLD_WALKUP_WITH_FLOOR ->
                if (draft.noStairs == TriState.NO) draft else draft.copy(noStairs = TriState.NO)
            BuildingCategory.UNCLASSIFIED -> draft
        }
        return normalized.normalizeDoorForNoStairs()
    }

    private fun RecordEditUiState.floorDecision(): FloorDecision = FloorDecision(
        floor = draft.floor,
        manuallyEdited = floorManuallyEdited,
        autoFilledFromRoom = floorAutoFilledFromRoom,
    )

    /**
     * Single write path for every parse source. The floor follows the room's leading digit
     * unless the rider already corrected it by hand (and did not confirm an explicit overwrite).
     */
    private fun applyParsedDraft(parsed: ParsedOrder, overwrite: Boolean) {
        _ui.update { state ->
            val merged = state.draft.mergedWith(parsed, onlyBlank = !overwrite)
            val decision = FloorAutoFill.fromParsed(
                current = state.floorDecision(),
                parsedFloor = parsed.floor,
                parsedRoomNo = parsed.roomNo,
                overwrite = overwrite,
            )
            state.copy(
                draft = state.withCategoryDefault(merged.copy(floor = decision.floor)),
                floorManuallyEdited = decision.manuallyEdited,
                floorAutoFilledFromRoom = decision.autoFilledFromRoom,
            )
        }
    }

    /**
     * Single write path for AI output. String fields follow the overwrite flag (except the
     * auto-locate placeholder location, which is always replaceable); enum decisions only land
     * when the model made a definite YES/NO call so UNKNOWN never erases the form default.
     */
    private fun RecordEditUiState.withAiExtraction(
        extracted: AiExtractedRecord,
        overwrite: Boolean,
    ): RecordEditUiState {
        val aiLocation = extracted.location?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
        // 模型明确给出爬楼决策时，后续地址类型默认不得覆盖它。
        if (extracted.noStairs != null) aiNoStairsExplicit = true
        val merged = draft.mergedWith(
            ai = extracted,
            onlyBlank = !overwrite,
            locationAutoFilled = locationAutoFilled,
        )
        val decision = FloorAutoFill.fromParsed(
            current = floorDecision(),
            parsedFloor = extracted.floor,
            parsedRoomNo = extracted.roomNo,
            overwrite = overwrite,
        )
        val autoFilledReplaced = locationAutoFilled && aiLocation != null
        return copy(
            draft = withCategoryDefault(merged.copy(floor = decision.floor))
                .normalizeDoorForNoStairs(),
            floorManuallyEdited = decision.manuallyEdited,
            floorAutoFilledFromRoom = decision.autoFilledFromRoom,
            locationAutoFilled = if (autoFilledReplaced) false else locationAutoFilled,
            recognizedFields = extracted.labels(),
            miniMapLandmarks = (extracted.mapLandmarks + miniMapLandmarks)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(5),
            aiAnalyzing = false,
        )
    }

    private fun validate(state: RecordEditUiState): FormErrors =
        com.quabtun.louji.model.RecordValidator.validate(
            draft = state.draft,
            mediaCount = mediaCount(),
            maxMedia = MAX_MEDIA,
        )

    override fun onCleared() {
        addressResolveJob?.cancel()
        super.onCleared()
        if (!saved && !_ui.value.saving) {
            _ui.value.pendingMedia.forEach(mediaStore::deleteDraft)
        }
    }

    private fun RecordEntity.toDraft(): RecordDraft = RecordDraft(
        location = location,
        orderNo = orderNo,
        gender = gender,
        phoneTail = phoneTail,
        floor = floor,
        roomNo = roomNo,
        doorIntact = doorIntact,
        canOpenFromAbove = canOpenFromAbove,
        noStairs = noStairs,
        willComeDown = willComeDown,
        personalityTags = personalityTags,
        personalityNote = personalityNote,
        remark = remark,
        climbNote = climbNote,
        phoneExt = phoneExt,
        accessCode = accessCode,
        elevatorType = elevatorType,
        deliveryMethod = deliveryMethod,
        isWarning = isWarning,
        latitude = latitude,
        longitude = longitude,
        trustList = trustList,
    )

    private companion object {
        const val MAX_MEDIA = 20
        const val LOCATION_INPUT_DEBOUNCE_MS = 800L
    }
}

private fun RecordDraft.withCoordinates(latitude: Double?, longitude: Double?): RecordDraft {
    val validLat = latitude?.takeIf { it in -90.0..90.0 }
    val validLng = longitude?.takeIf { it in -180.0..180.0 }
    return if (validLat != null && validLng != null) {
        copy(latitude = validLat, longitude = validLng)
    } else {
        this
    }
}

private fun RecordDraft.mergedWith(
    parsed: ParsedOrder,
    onlyBlank: Boolean = true,
): RecordDraft {
    fun pick(current: String, incoming: String?): String =
        if (!onlyBlank || current.isBlank()) incoming ?: current else current
    val inferredFloor = parsed.floor ?: ClipboardOrderParser.deriveFloorFromRoom(parsed.roomNo)
    val resolvedDelivery = if (onlyBlank && deliveryMethod != DeliveryMethod.UNKNOWN) {
        deliveryMethod
    } else {
        parsed.deliveryMethod ?: deliveryMethod
    }
    val merged = copy(
        location = pick(location, parsed.location),
        orderNo = pick(orderNo, parsed.orderNo),
        phoneTail = pick(phoneTail, parsed.phoneTail),
        phoneExt = pick(phoneExt, parsed.phoneExt),
        floor = pick(floor, inferredFloor),
        roomNo = pick(roomNo, parsed.roomNo),
        gender = if (onlyBlank && gender != Gender.UNKNOWN) gender else parsed.gender ?: gender,
        deliveryMethod = resolvedDelivery,
        remark = when {
            parsed.remarkHint.isNullOrBlank() -> remark
            onlyBlank && remark.isNotBlank() -> remark
            else -> parsed.remarkHint
        },
    )
    // 配送方式 → 可见字段映射：
    // 「下来拿」→ 会下楼；「放柜」→ 可合理推断免爬（仅当尚未手动确定时）。
    val mappedWillComeDown = if (resolvedDelivery == DeliveryMethod.COME_DOWN &&
        merged.willComeDown == TriState.UNKNOWN
    ) {
        TriState.YES
    } else {
        merged.willComeDown
    }
    val lockerLike = resolvedDelivery == DeliveryMethod.LOCKER
    val mappedNoStairs = if (lockerLike && merged.noStairs == TriState.UNKNOWN) {
        TriState.YES
    } else {
        merged.noStairs
    }
    return merged.copy(
        willComeDown = mappedWillComeDown,
        noStairs = mappedNoStairs,
    ).normalizeDoorForNoStairs()
}

private fun RecordDraft.mergedWith(
    ai: AiExtractedRecord,
    onlyBlank: Boolean = true,
    locationAutoFilled: Boolean = false,
): RecordDraft {
    fun pick(current: String, incoming: String?, force: Boolean = false): String =
        if (force || !onlyBlank || current.isBlank()) incoming ?: current else current
    val tail = ai.phoneTail?.filter(Char::isDigit)?.takeLast(4)?.takeIf { it.length == 4 }
    val aiLocation = ai.location?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
    val replacedAutoLocation = locationAutoFilled && aiLocation != null
    val merged = copy(
        location = pick(location, aiLocation, force = locationAutoFilled),
        latitude = if (replacedAutoLocation) null else latitude,
        longitude = if (replacedAutoLocation) null else longitude,
        roomNo = pick(roomNo, ai.roomNo?.trim()?.take(24)?.takeIf { it.isNotEmpty() }),
        floor = pick(floor, ai.floor?.trim()?.take(12)?.takeIf { it.isNotEmpty() }),
        phoneTail = pick(phoneTail, tail),
        gender = when {
            (ai.gender == Gender.MALE || ai.gender == Gender.FEMALE) &&
                (!onlyBlank || gender == Gender.UNKNOWN) -> ai.gender
            else -> gender
        },
        noStairs = when (ai.noStairs) {
            TriState.YES, TriState.NO -> ai.noStairs
            else -> noStairs
        },
        doorIntact = when {
            ai.doorIntact != null &&
                (!onlyBlank || doorIntact == DoorStatus.UNKNOWN) -> ai.doorIntact
            else -> doorIntact
        },
        canOpenFromAbove = when {
            ai.canOpenFromAbove != null &&
                (!onlyBlank || canOpenFromAbove == DoorOpenOption.UNKNOWN) ->
                ai.canOpenFromAbove
            else -> canOpenFromAbove
        },
        willComeDown = when {
            (ai.willComeDown == TriState.YES || ai.willComeDown == TriState.NO) &&
                (!onlyBlank || willComeDown == TriState.UNKNOWN) -> ai.willComeDown
            else -> willComeDown
        },
        trustList = ai.trustList ?: trustList,
        climbNote = pick(climbNote, ai.climbNote?.trim()?.take(300)?.takeIf { it.isNotEmpty() }),
        remark = pick(remark, ai.remark?.trim()?.take(300)?.takeIf { it.isNotEmpty() }),
    )
    // 合并后统一收口：门非完好时开门情况无效；门好但下来拿时同步会下楼。
    val open = if (merged.doorIntact == DoorStatus.INTACT) {
        merged.canOpenFromAbove
    } else {
        DoorOpenOption.UNKNOWN
    }
    return merged.copy(
        canOpenFromAbove = open,
        willComeDown = if (open == DoorOpenOption.COME_DOWN &&
            merged.willComeDown == TriState.UNKNOWN
        ) {
            TriState.YES
        } else {
            merged.willComeDown
        },
    ).normalizeDoorForNoStairs()
}

/**
 * 「免爬」时门状态整体隐藏，必须先清空门状态与开门情况再入库，
 * 杜绝任何隐式路径（分类默认 / 语音 / AI 合并 / 保存）把隐藏脏数据写进数据库。
 */
/** 订单卡漏楼层时，用小地图「送」图标下方标注兜底补齐（不改动已有楼层）。 */
private fun withMiniMapFloor(
    parsed: com.quabtun.louji.util.ParsedOrder,
    floorHint: String?,
): com.quabtun.louji.util.ParsedOrder =
    if (parsed.floor.isNullOrBlank() && !floorHint.isNullOrBlank()) {
        parsed.copy(floor = floorHint)
    } else {
        parsed
    }

private fun RecordDraft.normalizeDoorForNoStairs(): RecordDraft =
    if (noStairs == TriState.YES &&
        (doorIntact != DoorStatus.UNKNOWN || canOpenFromAbove != DoorOpenOption.UNKNOWN)
    ) {
        copy(doorIntact = DoorStatus.UNKNOWN, canOpenFromAbove = DoorOpenOption.UNKNOWN)
    } else {
        this
    }

internal fun AiExtractedRecord.labels(): List<String> = buildList {
    if (!location.isNullOrBlank()) add("位置")
    if (!roomNo.isNullOrBlank()) add("房号")
    if (!floor.isNullOrBlank()) add("楼层")
    if (!phoneTail.isNullOrBlank()) add("尾号")
    if (gender != null && gender != Gender.UNKNOWN) add("性别")
    if (noStairs != null) add("爬楼决策")
    if (doorIntact != null) add("门状态")
    if (canOpenFromAbove != null) add("开门情况")
    if (willComeDown != null) add("会下楼")
    if (trustList != null) add("名单")
    if (!climbNote.isNullOrBlank()) add("爬楼说明")
    if (!remark.isNullOrBlank()) add("备注")
}.distinct()
