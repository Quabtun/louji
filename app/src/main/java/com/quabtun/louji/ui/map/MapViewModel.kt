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
class MapViewModel(private val repository: RecordRepository) : ViewModel() {
    private val _ui = MutableStateFlow(MapUiState())
    val ui: StateFlow<MapUiState> = _ui.asStateFlow()

    private val _cameraMoveEvent = MutableSharedFlow<MapCameraTarget>(extraBufferCapacity = 1)

    /** One-shot camera move emitted after a locate or a place selection. */
    val cameraMoveEvent: SharedFlow<MapCameraTarget> = _cameraMoveEvent.asSharedFlow()

    private var geocodeJob: Job? = null
    private var locateJob: Job? = null
    private var searchJob: Job? = null
    private var syncJob: Job? = null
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
    fun focusRecordFromLedger(context: Context, recordId: Long) {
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
        val appContext = context.applicationContext
        viewModelScope.launch {
            repository.observeActiveRecords().first()
            val located = _ui.value.allMarkers.firstOrNull { it.recordId == recordId }
            if (located != null) {
                pendingFocusRecordId = null
                _ui.update { it.copy(selectedPin = located, expandedClusterId = null).withDerived() }
                _cameraMoveEvent.emit(MapCameraTarget(located.latitude, located.longitude, 17f))
                return@launch
            }
            syncUnlocatedRecords(appContext)
            val unlocated = _ui.value.unlocatedRecords.firstOrNull { it.recordId == recordId }
            if (unlocated != null) startBindingRecord(unlocated)
        }
    }

    /**
     * 自动为缺坐标记录做脱敏正向地理编码并回写。同地址去重、单次最多 15 个不重复地址，
     * 已尝试过的地址不会被反复请求（forceRetry 时清空重试）。
     */
    fun syncUnlocatedRecords(context: Context, forceRetry: Boolean = false) {
        if (forceRetry) attemptedGeocodeLocations.clear()
        if (_ui.value.resolvingUnlocated) return
        val appContext = context.applicationContext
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
                    val coordinates = runCatching { forwardGeocode(appContext, cleanAddress) }.getOrNull()
                    attemptedGeocodeLocations += rawLocation
                    if (coordinates != null) {
                        grouped[rawLocation].orEmpty().forEach { record ->
                            repository.updateRecordCoordinates(
                                record.recordId,
                                coordinates.first,
                                coordinates.second,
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

    /** Long-press: keep the coordinates immediately, resolve a readable address asynchronously. */
    fun onMapLongClick(context: Context, latitude: Double, longitude: Double) {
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
            if (coordinates != null && moveCamera) {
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
        geocodeJob?.cancel()
        _ui.update { state ->
            state.copy(
                selectedPin = null,
                expandedClusterId = null,
                pickedPoint = PickedMapPoint(
                    latitude = suggestion.latitude,
                    longitude = suggestion.longitude,
                    address = suggestion.name,
                ),
                searchQuery = suggestion.name,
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
                val client = Inputtips(context, InputtipsQuery(keyword, ""))
                client.setInputtipsListener(Inputtips.InputtipsListener { tips, code ->
                        val value = if (code == AMapException.CODE_AMAP_SUCCESS) {
                            tips.orEmpty().mapNotNull { tip ->
                                runCatching {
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
    // AMap geocoder with an Android Geocoder fallback
    // ---------------------------------------------------------------------

    private suspend fun reverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): String? = amapReverseGeocode(context, latitude, longitude)
        ?: androidReverseGeocode(context, latitude, longitude)

    private suspend fun amapReverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): String? = withTimeoutOrNull(6_000) {
        suspendCancellableCoroutine { continuation ->
            var search: GeocodeSearch? = null
            runCatching {
                com.amap.api.services.core.ServiceSettings.updatePrivacyShow(context, true, true)
                com.amap.api.services.core.ServiceSettings.updatePrivacyAgree(context, true)
                val client = GeocodeSearch(context)
                search = client
                client.setOnGeocodeSearchListener(
                    object : GeocodeSearch.OnGeocodeSearchListener {
                        override fun onRegeocodeSearched(result: RegeocodeResult?, code: Int) {
                            val address = if (code == AMapException.CODE_AMAP_SUCCESS) {
                                result?.regeocodeAddress?.formatAddress
                                    ?.takeIf { it.isNotBlank() }
                            } else {
                                null
                            }
                            if (continuation.isActive) continuation.resume(address)
                        }

                        override fun onGeocodeSearched(result: GeocodeResult?, code: Int) = Unit
                    },
                )
                client.getFromLocationAsyn(
                    RegeocodeQuery(LatLonPoint(latitude, longitude), 200f, GeocodeSearch.AMAP),
                )
            }.onFailure {
                if (continuation.isActive) continuation.resume(null)
            }
            continuation.invokeOnCancellation {
                runCatching { search?.setOnGeocodeSearchListener(null) }
            }
        }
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

    // ---------------------------------------------------------------------
    // Forward geocoding: AMap geocode → AMap Inputtips → Android Geocoder
    // ---------------------------------------------------------------------

    /** Resolve an address to a coordinate for a record missing one (privacy-redacted upstream). */
    private suspend fun forwardGeocode(
        context: Context,
        address: String,
    ): Pair<Double, Double>? = amapForwardGeocode(context, address)
        ?: amapForwardInputtips(context, address)
        ?: androidForwardGeocode(context, address)

    private suspend fun amapForwardGeocode(
        context: Context,
        address: String,
    ): Pair<Double, Double>? {
        if (!BuildConfig.HAS_AMAP_KEY) return null
        return withTimeoutOrNull(FORWARD_GEOCODE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                var search: GeocodeSearch? = null
                runCatching {
                    com.amap.api.services.core.ServiceSettings.updatePrivacyShow(context, true, true)
                    com.amap.api.services.core.ServiceSettings.updatePrivacyAgree(context, true)
                    val client = GeocodeSearch(context)
                    search = client
                    client.setOnGeocodeSearchListener(
                        object : GeocodeSearch.OnGeocodeSearchListener {
                            override fun onRegeocodeSearched(result: RegeocodeResult?, code: Int) = Unit

                            override fun onGeocodeSearched(result: GeocodeResult?, code: Int) {
                                val point = if (code == AMapException.CODE_AMAP_SUCCESS) {
                                    result?.geocodeAddressList
                                        .orEmpty()
                                        .mapNotNull { it.latLonPoint }
                                        .firstOrNull { p ->
                                            MapPinFiltering.isValidCoordinate(p.latitude, p.longitude)
                                        }
                                } else {
                                    null
                                }
                                if (continuation.isActive) {
                                    continuation.resume(point?.let { it.latitude to it.longitude })
                                }
                            }
                        },
                    )
                    client.getFromLocationNameAsyn(GeocodeQuery(address, ""))
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
                continuation.invokeOnCancellation {
                    runCatching { search?.setOnGeocodeSearchListener(null) }
                }
            }
        }
    }

    private suspend fun amapForwardInputtips(
        context: Context,
        address: String,
    ): Pair<Double, Double>? {
        if (!BuildConfig.HAS_AMAP_KEY) return null
        return withTimeoutOrNull(FORWARD_GEOCODE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                var inputtips: Inputtips? = null
                runCatching {
                    com.amap.api.services.core.ServiceSettings.updatePrivacyShow(context, true, true)
                    com.amap.api.services.core.ServiceSettings.updatePrivacyAgree(context, true)
                    val client = Inputtips(context, InputtipsQuery(address, ""))
                    client.setInputtipsListener(Inputtips.InputtipsListener { tips, code ->
                        val point = if (code == AMapException.CODE_AMAP_SUCCESS) {
                            tips.orEmpty()
                                .mapNotNull { it.point }
                                .firstOrNull { p ->
                                    MapPinFiltering.isValidCoordinate(p.latitude, p.longitude)
                                }
                        } else {
                            null
                        }
                        if (continuation.isActive) {
                            continuation.resume(point?.let { it.latitude to it.longitude })
                        }
                    })
                    inputtips = client
                    client.requestInputtipsAsyn()
                }.onFailure {
                    if (continuation.isActive) continuation.resume(null)
                }
                continuation.invokeOnCancellation {
                    runCatching { inputtips?.setInputtipsListener(null) }
                }
            }
        }
    }

    private suspend fun androidForwardGeocode(
        context: Context,
        address: String,
    ): Pair<Double, Double>? = withContext(Dispatchers.IO) {
        runCatching {
            if (!Geocoder.isPresent()) return@runCatching null
            Geocoder(context, Locale.CHINA)
                .getFromLocationName(address, 1)
                ?.firstOrNull()
                ?.let { item ->
                    if (MapPinFiltering.isValidCoordinate(item.latitude, item.longitude)) {
                        item.latitude to item.longitude
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val PLACE_SEARCH_TIMEOUT_MS = 6_000L
        const val FORWARD_GEOCODE_TIMEOUT_MS = 5_000L
        const val MAX_PLACE_SUGGESTIONS = 6
    }
}
