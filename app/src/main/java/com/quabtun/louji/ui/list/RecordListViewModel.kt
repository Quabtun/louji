package com.quabtun.louji.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.quabtun.louji.data.DeleteUndoController
import com.quabtun.louji.data.PendingDelete
import com.quabtun.louji.data.RecordRepository
import com.quabtun.louji.data.SettingsStore
import com.quabtun.louji.data.db.RecordWithAttachments
import com.quabtun.louji.model.CustomerProfile
import com.quabtun.louji.model.DateRange
import com.quabtun.louji.model.RecordFilter
import com.quabtun.louji.model.RecordSort
import com.quabtun.louji.model.RecordSorter
import com.quabtun.louji.model.RecordStats
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TrustListCounts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class RecordListViewModel(
    private val repository: RecordRepository,
    private val deleteUndo: DeleteUndoController,
    settings: SettingsStore,
) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(RecordFilter.ALL)
    val filter: StateFlow<RecordFilter> = _filter.asStateFlow()

    private val _trustList = MutableStateFlow(TrustList.WHITELIST)
    val trustList: StateFlow<TrustList> = _trustList.asStateFlow()

    private val _showArchived = MutableStateFlow(false)
    val showArchived: StateFlow<Boolean> = _showArchived.asStateFlow()

    private val _showTrash = MutableStateFlow(false)
    val showTrash: StateFlow<Boolean> = _showTrash.asStateFlow()

    private val _sort = MutableStateFlow(RecordSort.UPDATED)
    val sort: StateFlow<RecordSort> = _sort.asStateFlow()

    private val _dateRange = MutableStateFlow(DateRange())
    val dateRange: StateFlow<DateRange> = _dateRange.asStateFlow()

    private val _selectionMode = MutableStateFlow(false)
    val selectionMode: StateFlow<Boolean> = _selectionMode.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedIds: StateFlow<Set<Long>> = _selectedIds.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val listScope: Flow<ListScope> = combine(
        _filter,
        _showArchived,
        _showTrash,
        _dateRange,
        _trustList,
    ) { filter, showArchived, showTrash, dateRange, trustList ->
        ListScope(filter, showArchived, showTrash, dateRange, trustList)
    }

    /**
     * 分页模式判定（与 UI 的 `usePaged = sort == UPDATED && !showTrash` 严格一致）。
     * 分页模式下 [records] 短路为空表，避免与 [recordsPaged] 并发跑两条 SQLite 主查询。
     */
    private val isPagedMode: Flow<Boolean> = combine(_sort, _showTrash) { sort, showTrash ->
        sort == RecordSort.UPDATED && !showTrash
    }

    private val rawRecords: Flow<List<RecordWithAttachments>> = combine(
        _query.debounce(220),
        listScope,
    ) { query, scope ->
        RecordsRequest(
            query = query,
            filter = scope.filter,
            showArchived = scope.showArchived,
            showTrash = scope.showTrash,
            dateRange = scope.dateRange,
            trustList = scope.trustList,
        )
    }
        .flatMapLatest { request ->
            if (request.showTrash) {
                repository.observeTrashed()
            } else {
                repository.observeRecords(
                    request.query,
                    request.filter,
                    request.showArchived,
                    request.dateRange,
                    request.trustList,
                )
            }
        }

    val records: StateFlow<List<RecordWithAttachments>> = isPagedMode
        .flatMapLatest { paged ->
            // 分页模式：完全不订阅 rawRecords，从根上杜绝与 recordsPaged 并发跑第二条主查询。
            if (paged) {
                flowOf(emptyList())
            } else {
                combine(rawRecords, _sort, _showTrash) { records, sort, showTrash ->
                    if (showTrash) records else RecordSorter.sort(records, sort)
                }
            }
        }
        .onEach { _isLoading.value = false }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    /** Keyset-paginated source for the time-ordered (最近更新) view — the default and most data-heavy path. */
    val recordsPaged: Flow<PagingData<RecordWithAttachments>> = combine(
        _query.debounce(220),
        _filter,
        _showArchived,
        _dateRange,
        _trustList,
    ) { query, filter, showArchived, dateRange, trustList ->
        PagedRequest(query, filter, showArchived, dateRange, trustList)
    }
        .flatMapLatest { (query, filter, showArchived, dateRange, trustList) ->
            Pager(
                config = PagingConfig(pageSize = 20, enablePlaceholders = false),
                pagingSourceFactory = {
                    repository.recordPagingSource(
                        query,
                        filter,
                        showArchived,
                        dateRange,
                        trustList,
                    )
                },
            ).flow
        }

    val stats: StateFlow<RecordStats> = repository.observeStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecordStats())

    val trustListCounts: StateFlow<TrustListCounts> = repository.observeTrustListCounts()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            TrustListCounts(),
        )

    val trashedCount: StateFlow<Int> = repository.observeTrashedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Records that still need a climb decision — surfaced as a filter hint on the ledger. */
    val pendingCount: StateFlow<Int> = repository.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val recentLocations: StateFlow<List<String>> = repository.observeRecentLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val undoState: StateFlow<PendingDelete?> = deleteUndo.pending

    /** Whether one-tap order parsing should commit straight to the database. */
    val autoSaveEnabled: StateFlow<Boolean> = settings.settings
        .map { it.autoSaveOrders }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /**
     * Live "second-look radar": typing a full 4-digit phone tail surfaces that customer's
     * history before the rider even reaches the door. Building guides are no longer consulted.
     */
    val radar: StateFlow<RadarHit?> = _query
        .debounce(260)
        .mapLatest { value -> buildRadar(value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun buildRadar(rawQuery: String): RadarHit? {
        val value = rawQuery.trim()
        if (!value.matches(Regex("""\d{4}"""))) return null
        val customer = repository.customerProfile(value, "", "")
        if (!customer.hasHistory) return null
        return RadarHit(customer = customer, tailLabel = value)
    }

    fun setQuery(value: String) {
        _query.value = value
    }

    fun setFilter(value: RecordFilter) {
        _filter.value = value
    }

    fun setTrustList(value: TrustList) {
        _trustList.value = value
    }

    fun setRecordTrustList(id: Long, trustList: TrustList) {
        viewModelScope.launch { repository.setTrustList(id, trustList) }
    }

    fun setShowArchived(value: Boolean) {
        _showArchived.value = value
        _showTrash.value = false
    }

    fun setShowTrash(value: Boolean) {
        _showTrash.value = value
        _showArchived.value = false
    }

    fun setSort(value: RecordSort) {
        _sort.value = value
    }

    fun setDateRange(range: DateRange) {
        _dateRange.value = range
    }

    fun clearDateRange() {
        _dateRange.value = DateRange()
    }

    fun restoreDeleted() {
        val pending = deleteUndo.pending.value ?: return
        deleteUndo.consume()
        viewModelScope.launch { repository.restore(pending.recordId) }
    }

    fun restoreOne(id: Long) {
        viewModelScope.launch { repository.restore(id) }
    }

    fun purgeOne(id: Long) {
        viewModelScope.launch { repository.deleteRecord(id) }
    }

    fun emptyTrash(onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val removed = runCatching { repository.emptyTrash() }.getOrDefault(0)
            onDone(removed)
        }
    }

    fun consumeUndo() {
        deleteUndo.consume()
    }

    fun enterSelectionMode() {
        _selectionMode.value = true
    }

    fun toggleSelection(id: Long) {
        _selectedIds.value = _selectedIds.value.let { if (id in it) it - id else it + id }
    }

    fun selectAll(records: List<RecordWithAttachments>) {
        _selectedIds.value = records.map { it.record.id }.toSet()
    }

    fun exitSelectionMode() {
        _selectionMode.value = false
        _selectedIds.value = emptySet()
    }

    fun archiveSelected(archived: Boolean) {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.setArchivedBatch(ids, archived)
            exitSelectionMode()
        }
    }

    fun trashOne(id: Long) {
        viewModelScope.launch {
            repository.softDelete(id)
            deleteUndo.announce(id)
        }
    }

    fun trashSelected() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.softDeleteBatch(ids)
            exitSelectionMode()
        }
    }

    private data class RecordsRequest(
        val query: String,
        val filter: RecordFilter,
        val showArchived: Boolean,
        val showTrash: Boolean,
        val dateRange: DateRange,
        val trustList: TrustList,
    )

    private data class PagedRequest(
        val query: String,
        val filter: RecordFilter,
        val showArchived: Boolean,
        val dateRange: DateRange,
        val trustList: TrustList,
    )

    private data class ListScope(
        val filter: RecordFilter,
        val showArchived: Boolean,
        val showTrash: Boolean,
        val dateRange: DateRange,
        val trustList: TrustList,
    )

    data class RadarHit(
        val customer: CustomerProfile,
        val tailLabel: String = "",
    )
}
