package com.quabtun.louji.ui.map

import android.content.Context
import android.location.Geocoder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.amap.api.services.core.AMapException
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.geocoder.GeocodeQuery
import com.amap.api.services.geocoder.GeocodeResult
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeQuery
import com.amap.api.services.geocoder.RegeocodeResult
import com.amap.api.services.help.Inputtips
import com.amap.api.services.help.InputtipsQuery
import com.quabtun.louji.BuildConfig
import com.quabtun.louji.data.OrderAutoSaver
import com.quabtun.louji.data.RecordRepository
import com.quabtun.louji.data.ai.LocalPrivacyRedactor
import com.quabtun.louji.util.AddressGeocoder
import com.quabtun.louji.util.LocationHelper
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * State holder for the map tab: pins from history, live status/search filtering, overlap
 * clustering, one-shot reverse geocoding for long-pressed points, Inputtips place search and a
 * single camera-move stream for the MapView.
 */
class MapViewModel(
    private val repository: RecordRepository,
    private val addressGeocoder: AddressGeocoder? = null,
) : ViewModel() {
    private val _ui = MutableStateFlow(MapUiState())
    val ui: StateFlow<MapUiState> = _ui.asStateFlow()

    private val _cameraMoveEvent = MutableSharedFlow<MapCameraTarget>(extraBufferCapacity = 1)

    /** One-shot camera move emitted after a locate or a place selection. */
    val cameraMoveEvent: SharedFlow<MapCameraTarget> = _cameraMoveEvent.asSharedFlow()

    private var geocodeJob: Job? = null
    private var locateJob: Job? = null
    private var searchJob: Job? = null
    private var syncJob: Job? = null
    private var adjustGeocodeJob: Job? = null

    /** 按输入地址寻址的协程：取消/切换调整目标时立即终止，防止旧结果拉走相机。 */
    private var adjustSearchJob: Job? = null

    /** 调整模式逆地理请求代际号：单调递增，只有最新一次的结果会被采纳。 */
    private var adjustRequestSeq: Long = 0L

    /** 进入调整模式前的视角，退出时恢复（调整期间强制 2D 防视差）。 */
    private var perspectiveBeforeAdjust: MapPerspective? = null
    private var pendingFocusRecordId: Long? = null
    private val attemptedGeocodeLocations = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            repository.observeActiveRecords().collect { records ->
                val located = mutableListOf<MapRecordPin>()
                val unlocated = mutableListOf<MapUnlocatedRecord>()
                records.forEach { item ->
                    val record = item.record
                    val latitude = record.latitude
                    val longitude = record.longitude
                    if (latitude != null && longitude != null &&
                        MapPinFiltering.isValidCoordinate(latitude, longitude)
                    ) {
                        located += MapRecordPin(
                            recordId = record.id,
                            location = record.location,
                            floor = record.floor,
                            roomNo = record.roomNo,
                            noStairs = record.noStairs,
                            willComeDown = record.willComeDown,
                            doorIntact = record.doorIntact,
                            canOpenFromAbove = record.canOpenFromAbove,
                            remark = record.remark,
                            latitude = latitude,
                            longitude = longitude,
                            updatedAt = record.updatedAt,
                            trustList = record.trustList,
                            phoneTail = record.phoneTail,
                        )
                    } else if (record.location.isNotBlank()) {
                        unlocated += MapUnlocatedRecord(
                            recordId = record.id,
                            location = record.location,
                            floor = record.floor,
                            roomNo = record.roomNo,
                            noStairs = record.noStairs,
                            trustList = record.trustList,
                            updatedAt = record.updatedAt,
                            phoneTail = record.phoneTail,
                        )
                    }
                }
                val previousBinding = _ui.value.bindingRecord
                _ui.update { state ->
                    var next = state.copy(
                        allMarkers = located,
                        unlocatedRecords = unlocated,
                    )
                    // 正在绑定坐标的记录一旦回写进入 allMarkers，自动清除绑定态并选中新标点。
                    if (previousBinding != null) {
                        val resolved = located.firstOrNull { it.recordId == previousBinding.recordId }
                        if (resolved != null) {
                            next = next.copy(bindingRecord = null, selectedPin = resolved, expandedClusterId = null)
                        }
                    }
                    next.withDerived()
                }
                // 从记录表/详情页跳入地图聚焦：标点一旦出现就选中并移动镜头。
                val focusId = pendingFocusRecordId
                if (focusId != null) {
                    val pin = located.firstOrNull { it.recordId == focusId }
                    if (pin != null) {
                        pendingFocusRecordId = null
                        _ui.update { it.copy(selectedPin = pin, expandedClusterId = null).withDerived() }
                        _cameraMoveEvent.emit(MapCameraTarget(pin.latitude, pin.longitude, 17f))
                    }
                }
            }
        }
    }

    fun setFilter(filter: MapPinFilter) = _ui.update { state ->
        state.copy(filter = filter).withDerived()
    }

    fun setTrustFilter(filter: MapTrustFilter) = _ui.update { state ->
        state.copy(trustFilter = filter).withDerived()
    }

    fun setSearchQuery(query: String) {
        val value = query.take(40)
        if (value.isBlank()) {
            searchJob?.cancel()
        }
        _ui.update { state ->
            state.copy(
                searchQuery = value,
                placeSuggestions = if (value.isBlank()) emptyList() else state.placeSuggestions,
                searchingPlaces = if (value.isBlank()) false else state.searchingPlaces,
            ).withDerived()
        }
    }

    fun selectPin(recordId: Long?) = _ui.update { state ->
        state.copy(
            selectedPin = recordId?.let { id ->
                state.filteredMarkers.firstOrNull { it.recordId == id }
            },
            expandedClusterId = null,
        )
    }

    /** 搜索面板点选已有点位：清搜索、重置可能冲突的筛选、选中并平滑聚焦该点。 */
    fun focusSearchPin(pin: MapRecordPin) {
        val state = _ui.value
        val pinHiddenByFilter = !MapPinFiltering.matchesFilter(pin, state.filter) ||
            !MapPinFiltering.matchesTrustFilter(pin, state.trustFilter)
        val nextFilter = if (pinHiddenByFilter) MapPinFilter.ALL else state.filter
        val nextTrust = if (pinHiddenByFilter) MapTrustFilter.ALL else state.trustFilter
        _ui.update {
            it.copy(
                filter = nextFilter,
                trustFilter = nextTrust,
                searchQuery = "",
                placeSuggestions = emptyList(),
                searchingPlaces = false,
                selectedPin = pin,
                expandedClusterId = null,
                pickedPoint = null,
            ).withDerived()
        }
        viewModelScope.launch {
            _cameraMoveEvent.emit(MapCameraTarget(pin.latitude, pin.longitude, 17f))
        }
    }

    /** Select a row from the expanded cluster list, keeping the list for a back gesture. */
    fun selectPinFromCluster(recordId: Long) = _ui.update { state ->
        val pin = state.filteredMarkers.firstOrNull { it.recordId == recordId }
            ?: return@update state
        state.copy(selectedPin = pin)
    }

    fun onClusterClick(clusterId: String) {
        val cluster = _ui.value.clusters.firstOrNull { it.id == clusterId } ?: return
        geocodeJob?.cancel()
        _ui.update { state ->
            if (cluster.count == 1) {
                state.copy(
                    selectedPin = cluster.pins.first(),
                    expandedClusterId = null,
                    pickedPoint = null,
                )
            } else {
                state.copy(
                    selectedPin = null,
                    expandedClusterId = clusterId,
                    pickedPoint = null,
                )
            }
        }
    }

    fun backToExpandedCluster() = _ui.update { state ->
        if (state.expandedCluster == null) state else state.copy(selectedPin = null)
    }

    fun clearSelection() = _ui.update {
        it.copy(selectedPin = null, expandedClusterId = null)
    }

    fun setPerspective(perspective: MapPerspective) = _ui.update {
        it.copy(perspective = perspective)
    }

    fun togglePerspective() = _ui.update {
        it.copy(perspective = it.perspective.toggled())
    }

    /** 记录表/详情页跳入地图：清筛选并聚焦指定记录（无坐标则解析或进入点选绑定）。 */
    fun focusRecordFromLedger(recordId: Long) {
        _ui.update {
            it.copy(
                filter = MapPinFilter.ALL,
                trustFilter = MapTrustFilter.ALL,
                searchQuery = "",
                placeSuggestions = emptyList(),
                searchingPlaces = false,
            ).withDerived()
        }
        val existing = _ui.value.allMarkers.firstOrNull { it.recordId == recordId }
        if (existing != null) {
            _ui.update { it.copy(selectedPin = existing, expandedClusterId = null) }
            viewModelScope.launch {
                _cameraMoveEvent.emit(MapCameraTarget(existing.latitude, existing.longitude, 17f))
            }
            return
        }
        // 刚进入地图时 Room 流可能还没发出第一帧，先等首帧再判断定位/未定位，避免聚焦丢失。
        pendingFocusRecordId = recordId
        viewModelScope.launch {
            repository.observeActiveRecords().first()
            val located = _ui.value.allMarkers.firstOrNull { it.recordId == recordId }
            if (located != null) {
                pendingFocusRecordId = null
                _ui.update { it.copy(selectedPin = located, expandedClusterId = null).withDerived() }
                _cameraMoveEvent.emit(MapCameraTarget(located.latitude, located.longitude, 17f))
                return@launch
            }
            syncUnlocatedRecords()
            val unlocated = _ui.value.unlocatedRecords.firstOrNull { it.recordId == recordId }
            if (unlocated != null) startBindingRecord(unlocated)
        }
    }

    /**
     * 自动为缺坐标记录做脱敏正向地理编码并回写。同地址去重、单次最多 15 个不重复地址，
     * 已尝试过的地址不会被反复请求（forceRetry 时清空重试）。
     */
    fun syncUnlocatedRecords(forceRetry: Boolean = false) {
        if (forceRetry) attemptedGeocodeLocations.clear()
        if (_ui.value.resolvingUnlocated) return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _ui.update { it.copy(resolvingUnlocated = true) }
            try {
                val grouped = _ui.value.unlocatedRecords
                    .filter { it.location.isNotBlank() && it.location != OrderAutoSaver.UNKNOWN_LOCATION }
                    .groupBy { it.location.trim() }
                val candidates = grouped.keys
                    .filter { it !in attemptedGeocodeLocations }
                    .take(15)
                for (rawLocation in candidates) {
                    val cleanAddress = LocalPrivacyRedactor.sanitizeExternalDestinationName(rawLocation)
                    if (cleanAddress == "目的地" ||
                        LocalPrivacyRedactor.shouldBlockExternalMapSearch(cleanAddress)
                    ) {
                        attemptedGeocodeLocations += rawLocation
                        continue
                    }
                    // 统一委托 AddressGeocoder：隐私门禁 + 同城优先 + GCJ-02，杜绝重复与偏移。
                    val resolved = runCatching {
                        addressGeocoder?.resolve(rawLocation)
                    }.getOrNull()
                    attemptedGeocodeLocations += rawLocation
                    if (resolved != null) {
                        grouped[rawLocation].orEmpty().forEach { record ->
                            repository.updateRecordCoordinates(
                                record.recordId,
                                resolved.latitude,
                                resolved.longitude,
                            )
                        }
                    }
                }
            } finally {
                _ui.update { it.copy(resolvingUnlocated = false) }
            }
        }
    }

    fun startBindingRecord(record: MapUnlocatedRecord) = _ui.update {
        it.copy(
            bindingRecord = record,
            selectedPin = null,
            pickedPoint = null,
            expandedClusterId = null,
            message = "点击或长按地图为「${record.location}」设置位置",
        )
    }

    fun cancelBindingRecord() = _ui.update { it.copy(bindingRecord = null) }

    fun bindRecordToCoordinates(recordId: Long, latitude: Double, longitude: Double) {
        if (!MapPinFiltering.isValidCoordinate(latitude, longitude)) {
            _ui.update { it.copy(message = "坐标无效，请换个位置再试") }
            return
        }
        viewModelScope.launch {
            repository.updateRecordCoordinates(recordId, latitude, longitude)
            _cameraMoveEvent.emit(MapCameraTarget(latitude, longitude, 17f))
            val pin = _ui.value.allMarkers.firstOrNull { it.recordId == recordId }
            _ui.update {
                it.copy(
                    bindingRecord = null,
                    selectedPin = pin,
                    expandedClusterId = null,
                    message = "已关联到地图位置",
                ).withDerived()
            }
        }
    }

    fun bindRecordToCurrentLocation(context: Context, record: MapUnlocatedRecord) {
        val existing = _ui.value.myLocation
        if (existing != null) {
            bindRecordToCoordinates(record.recordId, existing.first, existing.second)
            return
        }
        if (!LocationHelper.hasPermission(context)) {
            _ui.update { it.copy(message = "没有定位权限，请先允许定位") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(locating = true) }
            val result = runCatching {
                LocationHelper.currentPlace(context.applicationContext)
            }.getOrNull()
            _ui.update { it.copy(locating = false) }
            val coordinates = when (result) {
                is LocationHelper.Result.Success -> result.latitude to result.longitude
                is LocationHelper.Result.CoordinatesOnly -> result.latitude to result.longitude
                else -> null
            }
            if (coordinates != null) {
                _ui.update { it.copy(myLocation = coordinates) }
                bindRecordToCoordinates(record.recordId, coordinates.first, coordinates.second)
            } else {
                _ui.update { it.copy(message = "未能获取当前位置，请改用地图选点") }
            }
        }
    }

    fun toggleTraffic() = _ui.update { it.copy(trafficEnabled = !it.trafficEnabled) }

    /** 工作区县标签（拖动模式顶部胶囊展示）；未设置时为空串。 */
    fun currentWorkDistrictName(): String = addressGeocoder?.currentWorkDistrict().orEmpty()

    // ---------------------------------------------------------------------
    // 拖动地图修改位置（中心大头针微调模式）
    // ---------------------------------------------------------------------

    /** 已定位标点进入调整模式：切 2D 防视差，镜头对准该点并立即逆地理编码。 */
    fun startAdjustingPin(context: Context, pin: MapRecordPin) {
        adjustGeocodeJob?.cancel()
        adjustSearchJob?.cancel()
        adjustSearchJob = null
        // 代际号递增：任何在途逆地理旧请求回来后都会被丢弃。
        adjustRequestSeq++
        perspectiveBeforeAdjust = _ui.value.perspective
        _ui.update {
            it.copy(
                adjustingLocation = newAdjustLocationState(
                    recordId = pin.recordId,
                    originalLocation = pin.location,
                    latitude = pin.latitude,
                    longitude = pin.longitude,
                ),
                // 3D 倾斜下针尖位置与视觉落点存在视差，调整期间强制 2D。
                perspective = MapPerspective.VIEW_2D,
                selectedPin = null,
                pickedPoint = null,
                expandedClusterId = null,
                bindingRecord = null,
            )
        }
        viewModelScope.launch {
            _cameraMoveEvent.emit(MapCameraTarget(pin.latitude, pin.longitude, 17f))
        }
        // 进入调整模式立刻解析初始中心，卡片不必等用户拖动才有地址。
        scheduleAdjustReverseGeocode(context, pin.latitude, pin.longitude, immediate = true)
    }

    /** 未定位记录进入调整模式：以当前地图中心或已有参考中心为起点，同样立刻逆地理编码。 */
    fun startAdjustingUnlocated(
        context: Context,
        record: MapUnlocatedRecord,
        fallbackCenter: Pair<Double, Double>?,
    ) {
        adjustGeocodeJob?.cancel()
        adjustSearchJob?.cancel()
        adjustSearchJob = null
        adjustRequestSeq++
        perspectiveBeforeAdjust = _ui.value.perspective
        val center = fallbackCenter?.takeIf {
            MapPinFiltering.isValidCoordinate(it.first, it.second)
        } ?: _ui.value.myLocation
        val latitude = center?.first ?: DEFAULT_CENTER.first
        val longitude = center?.second ?: DEFAULT_CENTER.second
        _ui.update {
            it.copy(
                adjustingLocation = newAdjustLocationState(
                    recordId = record.recordId,
                    originalLocation = record.location,
                    latitude = latitude,
                    longitude = longitude,
                ),
                perspective = MapPerspective.VIEW_2D,
                selectedPin = null,
                pickedPoint = null,
                expandedClusterId = null,
                bindingRecord = null,
            )
        }
        viewModelScope.launch {
            _cameraMoveEvent.emit(MapCameraTarget(latitude, longitude, 17f))
        }
        scheduleAdjustReverseGeocode(context, latitude, longitude, immediate = true)
    }

    /**
     * 相机移动时同步针尖坐标。
     * 只有 [fromUserDrag] 为 true（真实手势拖动）才解除 [MapAdjustLocationState.manualTextLocked]；
     * setPointToCenter / 缩放 / 手输地址寻址等程序化移动必须保持锁定，否则会覆盖用户输入与原记录名。
     */
    fun onAdjustCameraMoving(
        latitude: Double,
        longitude: Double,
        fromUserDrag: Boolean = false,
    ) {
        if (!MapPinFiltering.isValidCoordinate(latitude, longitude)) return
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            state.copy(
                adjustingLocation = adjust.copy(
                    latitude = latitude,
                    longitude = longitude,
                    isDragging = true,
                    manualTextLocked = if (fromUserDrag) false else adjust.manualTextLocked,
                ),
            )
        }
    }

    /** 用户真实拖动地图：解锁位置名称，恢复随针尖实时刷新（直到再次手动输入/点选候选）。 */
    fun unlockAdjustLocationByUserDrag() {
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            if (!adjust.manualTextLocked) state
            else state.copy(adjustingLocation = adjust.copy(manualTextLocked = false))
        }
    }

    /** 主动跳转目标（回到当前位置）：解锁，让新落点的逆地理自动刷新位置名称。 */
    fun unlockAdjustLocationForJump() {
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            state.copy(adjustingLocation = adjust.copy(manualTextLocked = false))
        }
    }

    fun onAdjustCameraSettled(context: Context, latitude: Double, longitude: Double) {
        if (!MapPinFiltering.isValidCoordinate(latitude, longitude)) return
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            state.copy(
                adjustingLocation = adjust.copy(
                    latitude = latitude,
                    longitude = longitude,
                    isDragging = false,
                    resolvingAddress = true,
                ),
            )
        }
        scheduleAdjustReverseGeocode(context, latitude, longitude, immediate = false)
    }

    /**
     * 逆地理编码针尖位置。用单调递增的 [adjustRequestSeq] 判定结果是否过期（不再依赖浮点相等），
     * 快速拖动时旧请求的返回一定被丢弃，卡片不会闪回上一个位置的地址。
     */
    private fun scheduleAdjustReverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double,
        immediate: Boolean,
    ) {
        adjustGeocodeJob?.cancel()
        val requestId = ++adjustRequestSeq
        val appContext = context.applicationContext
        adjustGeocodeJob = viewModelScope.launch {
            if (!immediate) delay(ADJUST_DEBOUNCE_MS)
            val detailed = runCatching {
                reverseDetailed(appContext, latitude, longitude)
            }.getOrNull() ?: ("" to emptyList())
            _ui.update { state ->
                if (requestId != adjustRequestSeq) return@update state
                val adjust = state.adjustingLocation ?: return@update state
                state.copy(
                    // 拖动未锁定时位置名称自动跟随针尖；锁定（手动输入/点选候选）时保持不变。
                    adjustingLocation = adjust.applyReverseResult(detailed.first, detailed.second),
                )
            }
        }
    }

    /** 用户编辑位置名称（确认时随坐标一起写回记录）；手动编辑后锁定，直到再次拖动地图。 */
    fun setAdjustEditedLocation(value: String) {
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            state.copy(
                adjustingLocation = adjust.copy(
                    editedLocation = value.take(60),
                    manualTextLocked = true,
                ),
            )
        }
    }

    /** 点选针尖周边候选地名：写入输入框并锁定，直到用户再次拖动地图。 */
    fun selectAdjustCandidate(name: String) {
        val value = name.trim().take(60)
        if (value.isEmpty()) return
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            state.copy(
                adjustingLocation = adjust.copy(
                    editedLocation = value,
                    manualTextLocked = true,
                ),
            )
        }
    }

    /** 底部调整卡片在「展开 / 单行极简」之间切换。 */
    fun toggleAdjustCollapsed() {
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            state.copy(adjustingLocation = adjust.copy(collapsed = !adjust.collapsed))
        }
    }

    /** 一键把针尖逆地理结果写成位置名称。 */
    fun applyResolvedAddressToEditedLocation() {
        _ui.update { state ->
            val adjust = state.adjustingLocation ?: return@update state
            val resolved = adjust.resolvedAddress.trim()
            if (resolved.isEmpty()) {
                state
            } else {
                state.copy(
                    adjustingLocation = adjust.copy(
                        editedLocation = resolved.take(60),
                        manualTextLocked = true,
                    ),
                )
            }
        }
    }

    /** 按输入框地址正向寻址：命中后镜头移到该点，由相机落定回调接手精确逆地理。 */
    fun locateAdjustEditedAddress(context: Context) {
        val adjust = _ui.value.adjustingLocation ?: return
        val query = adjust.editedLocation.trim()
        if (query.isEmpty()) {
            _ui.update { it.copy(message = "请先输入要定位的地址") }
            return
        }
        if (adjust.searchingAddress) return
        val targetRecordId = adjust.recordId
        // 代际号：取消/切点/相机落定/再次寻址都会使其失效，旧寻址结果绝不拉走相机。
        val seq = ++adjustRequestSeq
        val appContext = context.applicationContext
        _ui.update { state ->
            val current = state.adjustingLocation ?: return@update state
            state.copy(adjustingLocation = current.copy(searchingAddress = true))
        }
        adjustSearchJob?.cancel()
        adjustSearchJob = viewModelScope.launch {
            val resolved = runCatching { addressGeocoder?.resolve(query) }.getOrNull()
            val now = _ui.value.adjustingLocation
            val stillRelevant = seq == adjustRequestSeq &&
                now != null &&
                now.recordId == targetRecordId &&
                now.editedLocation.trim() == query
            if (!stillRelevant) {
                // 已取消/切点/改字：只复位 loading，绝不更新坐标、不发相机事件、不逆地理。
                if (now != null && now.recordId == targetRecordId) {
                    _ui.update { state ->
                        val current = state.adjustingLocation ?: return@update state
                        state.copy(adjustingLocation = current.copy(searchingAddress = false))
                    }
                }
                return@launch
            }
            if (resolved == null) {
                _ui.update { state ->
                    val current = state.adjustingLocation ?: return@update state
                    state.copy(
                        adjustingLocation = current.copy(searchingAddress = false),
                        message = "未找到「$query」，可尝试补全区名或直接拖动地图选点",
                    )
                }
                return@launch
            }
            _ui.update { state ->
                val current = state.adjustingLocation ?: return@update state
                state.copy(
                    adjustingLocation = current.copy(
                        latitude = resolved.latitude,
                        longitude = resolved.longitude,
                        searchingAddress = false,
                        resolvingAddress = true,
                    ),
                )
            }
            _cameraMoveEvent.emit(MapCameraTarget(resolved.latitude, resolved.longitude, 17f))
            // 相机落定回调通常会再触发一次；这里兜底，防止目标与当前中心相同而拿不到回调。
            scheduleAdjustReverseGeocode(
                appContext,
                resolved.latitude,
                resolved.longitude,
                immediate = false,
            )
        }
    }

    /**
     * 确认新位置：可传入点击确认瞬间相机的真实中心（[finalLat]/[finalLng]，防最后一帧微差）；
     * 未传或无效时回落到调整状态坐标。位置名称仅在用户改过（非空且不同于原名）时写回，
     * 未改地址就只更新坐标，避免无意义地覆盖记录名称。
     */
    fun confirmAdjustLocation(finalLat: Double? = null, finalLng: Double? = null) {
        adjustSearchJob?.cancel()
        adjustSearchJob = null
        val adjust = _ui.value.adjustingLocation ?: return
        val latitude: Double
        val longitude: Double
        if (finalLat != null && finalLng != null &&
            MapPinFiltering.isValidCoordinate(finalLat, finalLng)
        ) {
            latitude = finalLat
            longitude = finalLng
        } else {
            latitude = adjust.latitude
            longitude = adjust.longitude
        }
        val edited = adjust.editedLocation.trim()
        val locationChanged = edited.isNotEmpty() && edited != adjust.originalLocation
        val restorePerspective = perspectiveBeforeAdjust
        perspectiveBeforeAdjust = null
        // 写库前先挂聚焦请求：未定位记录刚绑上坐标、Room 流还没推回时，
        // 由 init 的 observeActiveRecords 收集到新标点后自动选中并居中。
        pendingFocusRecordId = adjust.recordId
        viewModelScope.launch {
            if (locationChanged) {
                repository.updateRecordLocationAndCoordinates(
                    adjust.recordId,
                    edited,
                    latitude,
                    longitude,
                )
            } else {
                repository.updateRecordCoordinates(
                    adjust.recordId,
                    latitude,
                    longitude,
                )
            }
            _ui.update {
                it.copy(
                    adjustingLocation = null,
                    message = "位置已更新",
                    perspective = restorePerspective ?: it.perspective,
                )
            }
            val pin = _ui.value.allMarkers.firstOrNull { it.recordId == adjust.recordId }
            if (pin != null) {
                pendingFocusRecordId = null
                _ui.update { state ->
                    state.copy(selectedPin = pin, expandedClusterId = null).withDerived()
                }
                // 镜头保持在调整后的新位置（该记录的原坐标尚未随 Flow 推回，不能用旧 pin 坐标）。
                _cameraMoveEvent.emit(MapCameraTarget(latitude, longitude, 17f))
            }
            // pin 仍为 null 时保留 pendingFocusRecordId，交给 observeActiveRecords 自动选中。
        }
    }

    fun cancelAdjustLocation() {
        adjustGeocodeJob?.cancel()
        adjustGeocodeJob = null
        adjustSearchJob?.cancel()
        adjustSearchJob = null
        adjustRequestSeq++
        val restorePerspective = perspectiveBeforeAdjust
        perspectiveBeforeAdjust = null
        _ui.update {
            it.copy(
                adjustingLocation = null,
                perspective = restorePerspective ?: it.perspective,
            )
        }
    }

    /** Long-press: keep the coordinates immediately, resolve a readable address asynchronously. */
    fun onMapLongClick(context: Context, latitude: Double, longitude: Double) {
        if (_ui.value.adjustingLocation != null) {
            // 调整模式下长按：主动跳转目标 → 解锁，让新落点的逆地理自动刷新位置名。
            unlockAdjustLocationForJump()
            viewModelScope.launch {
                _cameraMoveEvent.emit(MapCameraTarget(latitude, longitude, 17f))
            }
            return
        }
        val binding = _ui.value.bindingRecord
        if (binding != null) {
            bindRecordToCoordinates(binding.recordId, latitude, longitude)
            return
        }
        if (!MapPinFiltering.isValidCoordinate(latitude, longitude)) {
            _ui.update { it.copy(message = "坐标无效，请换个位置再试") }
            return
        }
        geocodeJob?.cancel()
        _ui.update {
            it.copy(
                selectedPin = null,
                expandedClusterId = null,
                placeSuggestions = emptyList(),
                searchingPlaces = false,
                pickedPoint = PickedMapPoint(
                    latitude = latitude,
                    longitude = longitude,
                    resolving = true,
                ),
            )
        }
        val appContext = context.applicationContext
        geocodeJob = viewModelScope.launch {
            val address = runCatching {
                reverseGeocode(appContext, latitude, longitude)
            }.getOrNull().orEmpty()
            _ui.update { state ->
                val picked = state.pickedPoint
                if (picked == null ||
                    picked.latitude != latitude ||
                    picked.longitude != longitude
                ) {
                    state
                } else {
                    state.copy(
                        pickedPoint = picked.copy(
                            address = if (picked.address.isBlank()) address else picked.address,
                            resolving = false,
                            resolveFailed = address.isBlank() && picked.address.isBlank(),
                        ),
                    )
                }
            }
        }
    }

    /** A POI tapped directly on the map opens the same "create here" card as a long press. */
    fun onPoiClick(name: String, latitude: Double, longitude: Double) {
        if (_ui.value.adjustingLocation != null) {
            // 调整模式下点 POI：把镜头移到该点，由 onCameraChangeFinish 自动更新中心点坐标。
            viewModelScope.launch {
                _cameraMoveEvent.emit(MapCameraTarget(latitude, longitude, 17f))
            }
            return
        }
        val binding = _ui.value.bindingRecord
        if (binding != null) {
            bindRecordToCoordinates(binding.recordId, latitude, longitude)
            return
        }
        val value = name.trim().take(60)
        if (value.isEmpty() || !MapPinFiltering.isValidCoordinate(latitude, longitude)) return
        geocodeJob?.cancel()
        _ui.update {
            it.copy(
                selectedPin = null,
                expandedClusterId = null,
                placeSuggestions = emptyList(),
                searchingPlaces = false,
                pickedPoint = PickedMapPoint(
                    latitude = latitude,
                    longitude = longitude,
                    address = value,
                ),
            )
        }
    }

    fun setPickedAddress(value: String) = _ui.update { state ->
        val picked = state.pickedPoint ?: return@update state
        state.copy(
            pickedPoint = picked.copy(
                address = value.take(60),
                resolveFailed = false,
            ),
        )
    }

    fun clearPickedPoint() {
        geocodeJob?.cancel()
        geocodeJob = null
        _ui.update { it.copy(pickedPoint = null) }
    }

    /**
     * 高德地图蓝点回调（与业务定位同源）：蓝点位置实时同步到 UI 的 myLocation，
     * 供「距离」文案与「绑定到当前位置」使用。位移 <20m 视为抖动不重绘，避免蓝点漂移。
     */
    fun onNativeMyLocationChanged(latitude: Double, longitude: Double) {
        if (!MapPinFiltering.isValidCoordinate(latitude, longitude)) return
        if (latitude == 0.0 && longitude == 0.0) return
        val current = _ui.value.myLocation
        if (current != null &&
            MapPinClustering.distanceMeters(
                current.first,
                current.second,
                latitude,
                longitude,
            ) < NATIVE_LOCATION_MIN_METERS
        ) {
            return
        }
        _ui.update { it.copy(myLocation = latitude to longitude) }
        // 同步锚点，让后续地址检索继续按最近位置做同城过滤与距离排序。
        addressGeocoder?.updateCityHint(null, latitude, longitude)
    }

    /** One-shot locate used on map entry (silent) and by the "回到当前位置" control. */
    fun locateMe(
        context: Context,
        moveCamera: Boolean = true,
        silent: Boolean = false,
    ) {
        if (_ui.value.locating || locateJob?.isActive == true) return
        if (!LocationHelper.hasPermission(context)) {
            if (!silent) _ui.update { it.copy(message = "没有定位权限，请先允许定位") }
            return
        }
        _ui.update { it.copy(locating = true) }
        val appContext = context.applicationContext
        locateJob = viewModelScope.launch {
            val result = try {
                LocationHelper.currentPlace(appContext)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                LocationHelper.Result.Failed(error.message)
            }
            val coordinates = when (result) {
                is LocationHelper.Result.Success -> result.latitude to result.longitude
                is LocationHelper.Result.CoordinatesOnly -> result.latitude to result.longitude
                else -> null
            }
            val placeName = (result as? LocationHelper.Result.Success)?.place
            val cityName = (result as? LocationHelper.Result.Success)?.city
            val failureMessage = when (result) {
                LocationHelper.Result.PermissionMissing -> "没有定位权限，请先允许定位"
                LocationHelper.Result.LocationDisabled -> "系统定位已关闭，请开启后重试"
                LocationHelper.Result.Timeout -> "定位超时，请稍后重试"
                is LocationHelper.Result.Failed ->
                    result.message?.let { "定位失败：$it" } ?: "定位失败，请检查系统定位后重试"
                else -> null
            }
            _ui.update { state ->
                state.copy(
                    locating = false,
                    myLocation = coordinates ?: state.myLocation,
                    currentPlaceName = placeName ?: state.currentPlaceName,
                    message = if (coordinates == null && !silent) failureMessage else null,
                )
            }
            if (coordinates != null) {
                // 只做同城检索提示与距离排序，绝不把当前锚点当作订单坐标。
                addressGeocoder?.updateCityHint(cityName, coordinates.first, coordinates.second)
            }
            if (coordinates != null && moveCamera) {
                // 调整模式下点「回到当前位置」是主动跳转目标：解锁，让新落点逆地理刷新位置名。
                if (_ui.value.adjustingLocation != null) unlockAdjustLocationForJump()
                _cameraMoveEvent.emit(MapCameraTarget(coordinates.first, coordinates.second))
            }
        }
    }

    /**
     * AMap Inputtips with a 300ms debounce. A new keystroke cancels the previous job before its
     * network call, so old suggestions can never overwrite a newer query.
     */
    fun searchPlaces(context: Context, keyword: String) {
        val value = keyword.trim().take(40)
        searchJob?.cancel()
        if (value.isEmpty() ||
            !BuildConfig.HAS_AMAP_KEY ||
            LocalPrivacyRedactor.shouldBlockExternalMapSearch(value)
        ) {
            _ui.update { it.copy(placeSuggestions = emptyList(), searchingPlaces = false) }
            return
        }
        val appContext = context.applicationContext
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            _ui.update { state ->
                if (state.searchQuery.trim() == value) {
                    state.copy(searchingPlaces = true)
                } else {
                    state
                }
            }
            val suggestions = runCatching {
                requestPlaceSuggestions(appContext, value)
            }.getOrNull().orEmpty()
            _ui.update { state ->
                if (state.searchQuery.trim() != value) {
                    state
                } else {
                    state.copy(
                        placeSuggestions = suggestions,
                        searchingPlaces = false,
                    )
                }
            }
        }
    }

    fun selectPlaceSuggestion(suggestion: MapPlaceSuggestion) {
        if (!MapPinFiltering.isValidCoordinate(suggestion.latitude, suggestion.longitude)) return
        searchJob?.cancel()
        // 调整模式下点搜索建议：只把镜头移过去，由 onCameraChangeFinish 自动更新中心点坐标。
        if (_ui.value.adjustingLocation != null) {
            _ui.update { it.copy(placeSuggestions = emptyList(), searchingPlaces = false) }
            viewModelScope.launch {
                _cameraMoveEvent.emit(
                    MapCameraTarget(suggestion.latitude, suggestion.longitude, 17f),
                )
            }
            return
        }
        geocodeJob?.cancel()
        // 不再把 searchQuery 写回（那会让周边已有点位全部消失）；改为清空搜索并聚焦。
        val nearby = _ui.value.allMarkers
            .filter {
                MapPinClustering.distanceMeters(
                    it.latitude, it.longitude,
                    suggestion.latitude, suggestion.longitude,
                ) <= 80.0
            }
            .minByOrNull {
                MapPinClustering.distanceMeters(
                    it.latitude, it.longitude,
                    suggestion.latitude, suggestion.longitude,
                )
            }
        _ui.update { state ->
            state.copy(
                selectedPin = nearby,
                expandedClusterId = null,
                pickedPoint = if (nearby == null) {
                    PickedMapPoint(
                        latitude = suggestion.latitude,
                        longitude = suggestion.longitude,
                        address = suggestion.name,
                    )
                } else {
                    null
                },
                searchQuery = "",
                placeSuggestions = emptyList(),
                searchingPlaces = false,
            ).withDerived()
        }
        viewModelScope.launch {
            _cameraMoveEvent.emit(
                MapCameraTarget(suggestion.latitude, suggestion.longitude, 17f),
            )
        }
    }

    fun clearMessage() {
        _ui.update { it.copy(message = null) }
    }

    override fun onCleared() {
        geocodeJob?.cancel()
        locateJob?.cancel()
        searchJob?.cancel()
        syncJob?.cancel()
        adjustGeocodeJob?.cancel()
        adjustSearchJob?.cancel()
        adjustSearchJob = null
        super.onCleared()
    }

    private fun MapUiState.withDerived(): MapUiState {
        val filtered = MapPinFiltering.apply(allMarkers, filter, searchQuery, trustFilter)
        val clusters = MapPinClustering.cluster(filtered)
        val selected = selectedPin?.let { old ->
            filtered.firstOrNull { it.recordId == old.recordId }
        }
        val expanded = expandedClusterId?.takeIf { id ->
            clusters.any { it.id == id && it.count > 1 }
        }
        return copy(
            filteredMarkers = filtered,
            clusters = clusters,
            selectedPin = selected,
            expandedClusterId = expanded,
            // 搜索直接面向全量已有记录，不受爬楼/名单筛选屏蔽。
            searchMatchedPins = if (searchQuery.isNotBlank()) {
                allMarkers.filter { MapPinFiltering.matchesQuery(it, searchQuery) }.take(8)
            } else {
                emptyList()
            },
            searchMatchedUnlocated = if (searchQuery.isNotBlank()) {
                unlocatedRecords.filter { MapPinFiltering.matchesUnlocatedQuery(it, searchQuery) }.take(4)
            } else {
                emptyList()
            },
        )
    }

    // ---------------------------------------------------------------------
    // AMap Inputtips
    // ---------------------------------------------------------------------

    private suspend fun requestPlaceSuggestions(
        context: Context,
        keyword: String,
    ): List<MapPlaceSuggestion> = withTimeoutOrNull(PLACE_SEARCH_TIMEOUT_MS) {
        suspendCancellableCoroutine<List<MapPlaceSuggestion>> { continuation ->
            var inputtips: Inputtips? = null
            runCatching {
                com.amap.api.services.core.ServiceSettings.updatePrivacyShow(context, true, true)
                com.amap.api.services.core.ServiceSettings.updatePrivacyAgree(context, true)
                // 工作城市/区县优先：配置了工作城市就用它，否则用最近定位城市；关键词缺区县时自动补前缀。
                val workCity = addressGeocoder?.currentWorkCity().orEmpty()
                val city = workCity.ifBlank { addressGeocoder?.currentCity().orEmpty() }
                val district = addressGeocoder?.currentWorkDistrict().orEmpty()
                val queryKeyword = if (district.isNotBlank() && !keyword.contains(district)) {
                    district + keyword
                } else {
                    keyword
                }
                val client = Inputtips(context, InputtipsQuery(queryKeyword, city))
                client.setInputtipsListener(Inputtips.InputtipsListener { tips, code ->
                        val value = if (code == AMapException.CODE_AMAP_SUCCESS) {
                            tips.orEmpty().mapNotNull { tip ->
                                runCatching {
                                    val districtText = tip.district?.trim().orEmpty()
                                    if (district.isNotBlank() && districtText.isNotEmpty() &&
                                        !AddressGeocoder.matchesWorkDistrict(
                                            districtText + " " + tip.address.orEmpty(),
                                            district,
                                        )
                                    ) {
                                        return@runCatching null
                                    }
                                    val point = tip.point
                                    val name = tip.name?.trim().orEmpty().ifBlank {
                                        tip.address?.trim().orEmpty()
                                    }
                                    if (point == null || name.isBlank() ||
                                        !MapPinFiltering.isValidCoordinate(
                                            point.latitude,
                                            point.longitude,
                                        )
                                    ) {
                                        null
                                    } else {
                                        MapPlaceSuggestion(
                                            name = name.take(60),
                                            address = listOfNotNull(tip.district, tip.address)
                                                .map { it.trim() }
                                                .filter { it.isNotEmpty() && it != name }
                                                .distinct()
                                                .joinToString(" ")
                                                .take(80),
                                            latitude = point.latitude,
                                            longitude = point.longitude,
                                        )
                                    }
                                }.getOrNull()
                            }.take(MAX_PLACE_SUGGESTIONS)
                        } else {
                            emptyList()
                        }
                        if (continuation.isActive) continuation.resume(value)
                })
                inputtips = client
                client.requestInputtipsAsyn()
            }.onFailure {
                if (continuation.isActive) continuation.resume(emptyList())
            }
            continuation.invokeOnCancellation {
                runCatching { inputtips?.setInputtipsListener(null) }
            }
        }
    }.orEmpty()

    // ---------------------------------------------------------------------
    // Reverse geocoding: unified through AddressGeocoder (AMap POI/AOI → formatAddress,
    // Android Geocoder fallback when the shared service is unavailable).
    // ---------------------------------------------------------------------

    private suspend fun reverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): String? = addressGeocoder?.reverseGeocode(latitude, longitude)
        ?: androidReverseGeocode(context, latitude, longitude)

    /** 针尖详细逆地理：主地址 + 去重候选；无 geocoder 或空结果时回退系统 Geocoder。 */
    private suspend fun reverseDetailed(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): Pair<String, List<String>> {
        val geocoder = addressGeocoder
        if (geocoder != null) {
            val detailed = runCatching {
                geocoder.reverseGeocodeDetailed(latitude, longitude)
            }.getOrNull()
            if (detailed != null &&
                (detailed.primaryAddress.isNotBlank() || detailed.candidates.isNotEmpty())
            ) {
                return detailed.primaryAddress to detailed.candidates
            }
        }
        val fallback = androidReverseGeocode(context, latitude, longitude).orEmpty()
        return fallback to listOfNotNull(fallback.takeIf { it.isNotBlank() })
    }

    private suspend fun androidReverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            if (!Geocoder.isPresent()) return@runCatching null
            Geocoder(context, Locale.CHINA)
                .getFromLocation(latitude, longitude, 1)
                ?.firstOrNull()
                ?.let { item ->
                    listOfNotNull(item.subLocality, item.thoroughfare, item.featureName)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .joinToString("")
                        .takeIf { it.isNotBlank() }
                }
        }.getOrNull()
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val PLACE_SEARCH_TIMEOUT_MS = 6_000L
        const val MAX_PLACE_SUGGESTIONS = 6
        const val ADJUST_DEBOUNCE_MS = 250L
        /** 蓝点位移阈值：小于 20m 的抖动不触发重绘与状态回流。 */
        const val NATIVE_LOCATION_MIN_METERS = 20.0
        /** 未定位记录进入调整模式时的兜底中心（上海）。 */
        val DEFAULT_CENTER = 31.2304 to 121.4737
    }
}
