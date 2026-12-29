package com.quabtun.louji.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quabtun.louji.AppContainer
import com.quabtun.louji.data.AppSettings
import com.quabtun.louji.data.ImportMode
import com.quabtun.louji.data.LocalMediaStore
import com.quabtun.louji.data.OrderAutoSaver
import com.quabtun.louji.data.ai.AiAnalyzeOutcome
import com.quabtun.louji.data.ai.AiIngestUiState
import com.quabtun.louji.data.ai.AiLlmConfig
import com.quabtun.louji.data.ai.AiTestResult
import com.quabtun.louji.data.ai.AiTestUiState
import com.quabtun.louji.data.ai.AiUrlValidator
import com.quabtun.louji.data.db.RecordWithAttachments
import com.quabtun.louji.model.AttachmentCategory
import com.quabtun.louji.model.MediaDraft
import com.quabtun.louji.model.RecordDraft
import com.quabtun.louji.model.ThemeMode
import com.quabtun.louji.model.TrustList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BackupUiState(
    val running: Boolean = false,
    val progress: Float? = null,
    val message: String? = null,
    val isError: Boolean = false,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val _storage = MutableStateFlow<LocalMediaStore.StorageUsage?>(null)
    val storage: StateFlow<LocalMediaStore.StorageUsage?> = _storage.asStateFlow()

    private val _backup = MutableStateFlow(BackupUiState())
    val backup: StateFlow<BackupUiState> = _backup.asStateFlow()

    private val _duplicates = MutableStateFlow<List<List<RecordWithAttachments>>?>(null)
    val duplicates: StateFlow<List<List<RecordWithAttachments>>?> = _duplicates.asStateFlow()

    val trashedCount: StateFlow<Int> = container.repository.observeTrashedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val aiConfig: StateFlow<AiLlmConfig> = container.aiConfigStore.config
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiLlmConfig())

    private val _aiTest = MutableStateFlow<AiTestUiState>(AiTestUiState.Idle)
    val aiTestState: StateFlow<AiTestUiState> = _aiTest.asStateFlow()

    private val _aiIngest = MutableStateFlow<AiIngestUiState>(AiIngestUiState.Idle)
    val aiIngestState: StateFlow<AiIngestUiState> = _aiIngest.asStateFlow()

    private var aiTestJob: Job? = null
    private var aiIngestJob: Job? = null

    /** 工作区域「从当前定位自动识别」的进行中状态。 */
    private val _workRegionDetecting = MutableStateFlow(false)
    val workRegionDetecting: StateFlow<Boolean> = _workRegionDetecting.asStateFlow()

    /** Running export/import, so the progress sheet can offer cancel. */
    private var backupJob: Job? = null

    fun cancelBackup() {
        backupJob?.cancel()
        backupJob = null
        _backup.value = BackupUiState(message = "已取消", isError = true)
    }

    /** Removes media files no record or building cover references any more. */
    fun cleanOrphans() {
        viewModelScope.launch {
            val removed = runCatching {
                val before = container.mediaStore.storageUsage().itemCount
                container.mediaStore.sweepOrphans(container.repository.referencedMediaPaths())
                before - container.mediaStore.storageUsage().itemCount
            }.getOrDefault(0)
            refreshStorage()
            _backup.value = BackupUiState(
                message = if (removed > 0) "已清理 $removed 个无引用文件" else "没有需要清理的文件",
            )
        }
    }

    init {
        refreshStorage()
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.settings.setThemeMode(mode) }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { container.settings.setAutoCheckUpdates(enabled) }
    }

    fun setBackupReminderEnabled(enabled: Boolean) {
        viewModelScope.launch { container.settings.setBackupReminderEnabled(enabled) }
    }

    fun setAutoSaveOrders(enabled: Boolean) {
        viewModelScope.launch { container.settings.setAutoSaveOrders(enabled) }
    }

    /** 保存工作城市/区县：DataStore 与 AddressGeocoder（落盘）双写，冷启动立即生效。 */
    fun setWorkRegion(city: String, district: String) {
        container.addressGeocoder.setWorkRegion(city, district)
        viewModelScope.launch { container.settings.setWorkRegion(city, district) }
    }

    /**
     * 从当前定位自动识别 (city, district) 并回填弹窗输入框；不直接保存，交给用户确认。
     */
    fun detectWorkRegionFromLocation(
        context: android.content.Context,
        onResult: (city: String?, district: String?, error: String?) -> Unit,
    ) {
        if (_workRegionDetecting.value) return
        if (!com.quabtun.louji.util.LocationHelper.hasPermission(context)) {
            onResult(null, null, "没有定位权限，请先允许定位")
            return
        }
        _workRegionDetecting.value = true
        viewModelScope.launch {
            try {
                val location = runCatching {
                    com.quabtun.louji.util.LocationHelper.currentPlace(context.applicationContext)
                }.getOrNull()
                val coordinates = when (location) {
                    is com.quabtun.louji.util.LocationHelper.Result.Success ->
                        location.latitude to location.longitude
                    is com.quabtun.louji.util.LocationHelper.Result.CoordinatesOnly ->
                        location.latitude to location.longitude
                    else -> null
                }
                if (coordinates == null) {
                    onResult(null, null, "未能获取当前位置，请手动填写")
                    return@launch
                }
                val (city, district) = container.addressGeocoder.reverseGeocodeRegion(
                    coordinates.first,
                    coordinates.second,
                )
                if (city.isNullOrBlank() && district.isNullOrBlank()) {
                    onResult(null, null, "未能识别所在城市，请手动填写")
                } else {
                    onResult(city, district, null)
                }
            } finally {
                _workRegionDetecting.value = false
            }
        }
    }

    fun setShowInsightsTab(enabled: Boolean) {
        viewModelScope.launch { container.settings.setShowInsightsTab(enabled) }
    }

    fun setEnableBatchAndArchive(enabled: Boolean) {
        viewModelScope.launch { container.settings.setEnableBatchAndArchive(enabled) }
    }

    fun setEnableMediaProTools(enabled: Boolean) {
        viewModelScope.launch { container.settings.setEnableMediaProTools(enabled) }
    }

    fun setShowEmptyDetailFields(enabled: Boolean) {
        viewModelScope.launch { container.settings.setShowEmptyDetailFields(enabled) }
    }

    fun setAiEnabled(enabled: Boolean) {
        viewModelScope.launch { container.aiConfigStore.setEnabled(enabled) }
    }

    fun saveAiConfig(
        providerId: String,
        baseUrl: String,
        model: String,
        supportsVision: Boolean,
        newApiKey: String?,
        onResult: (Boolean, String?) -> Unit = { _, _ -> },
    ) {
        val urlError = AiUrlValidator.validateBaseUrl(baseUrl)
        if (urlError != null) {
            onResult(false, urlError)
            return
        }
        if (model.isBlank()) {
            onResult(false, "请填写模型名称")
            return
        }
        viewModelScope.launch {
            // 首次填入有效 API Key 时自动开启 AI，填完保存即可立即生效；之后尊重用户手动开关。
            val shouldEnable = aiConfig.value.enabled || !newApiKey.isNullOrBlank()
            val result = container.aiConfigStore.saveConfig(
                enabled = shouldEnable,
                providerId = providerId,
                baseUrl = baseUrl,
                model = model,
                supportsVision = supportsVision,
                newApiKey = newApiKey,
            )
            result.fold(
                onSuccess = { onResult(true, null) },
                onFailure = {
                    onResult(false, "配置保存失败：API Key 加密未完成，原有密钥未改动")
                },
            )
        }
    }

    fun clearAiApiKey() {
        viewModelScope.launch {
            container.aiConfigStore.clearApiKey()
            _aiTest.value = AiTestUiState.Idle
        }
    }

    fun testAiConnection(baseUrl: String, model: String, inputApiKey: String?) {
        if (_aiTest.value is AiTestUiState.Testing) return
        val urlError = AiUrlValidator.validateBaseUrl(baseUrl)
        if (urlError != null) {
            _aiTest.value = AiTestUiState.Failure(urlError)
            return
        }
        aiTestJob?.cancel()
        _aiTest.value = AiTestUiState.Testing
        aiTestJob = viewModelScope.launch {
            val apiKey = withContext(Dispatchers.IO) {
                inputApiKey?.takeIf { it.isNotBlank() }
                    ?: container.aiConfigStore.readApiKey()
            }
            if (apiKey.isNullOrBlank()) {
                _aiTest.value = AiTestUiState.Failure("请填写 API Key")
                return@launch
            }
            when (val result = container.aiOrderAnalyzer.testConnection(baseUrl, model, apiKey)) {
                is AiTestResult.Success ->
                    _aiTest.value = AiTestUiState.Success(result.latencyMs)
                is AiTestResult.Failure ->
                    _aiTest.value = AiTestUiState.Failure(result.message)
            }
        }
    }

    fun resetAiTestState() {
        aiTestJob?.cancel()
        aiTestJob = null
        _aiTest.value = AiTestUiState.Idle
    }

    fun runAiQuickIngest(text: String, imageUri: Uri?, trustList: TrustList) {
        if (_aiIngest.value is AiIngestUiState.Analyzing) return
        if (text.isBlank() && imageUri == null) {
            _aiIngest.value = AiIngestUiState.Failed("请先粘贴文字或选择一张图片")
            return
        }
        _aiIngest.value = AiIngestUiState.Analyzing
        aiIngestJob?.cancel()
        aiIngestJob = viewModelScope.launch {
            val outcome = try {
                container.aiOrderAnalyzer.analyze(
                    text = text,
                    imageUri = imageUri,
                    overrideTrustList = trustList,
                    workRegionHint = listOf(
                        container.addressGeocoder.currentWorkCity(),
                        container.addressGeocoder.currentWorkDistrict(),
                    ).filter { it.isNotBlank() }.joinToString("").takeIf { it.isNotBlank() },
                )
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Throwable) {
                AiAnalyzeOutcome.Failed("AI 分析失败，请稍后重试")
            }
            when (outcome) {
                AiAnalyzeOutcome.NotConfigured -> {
                    _aiIngest.value = AiIngestUiState.Failed(
                        "请先在「AI 大模型配置」中启用并保存 API Key",
                    )
                }
                is AiAnalyzeOutcome.Failed -> {
                    _aiIngest.value = AiIngestUiState.Failed(outcome.reason)
                }
                is AiAnalyzeOutcome.Success -> {
                    val draft = outcome.extracted.toRecordDraft(trustList).let { record ->
                        record.copy(
                            // The rider's explicit ledger choice wins for quick ingest.
                            trustList = trustList,
                            location = record.location.ifBlank {
                                OrderAutoSaver.UNKNOWN_LOCATION
                            },
                        )
                    }
                    val duplicate = runCatching {
                        container.repository.findDuplicateRecord(draft)
                    }.getOrNull()
                    if (duplicate != null) {
                        _aiIngest.value = AiIngestUiState.DuplicateFound(
                            recordId = duplicate.id,
                            label = recordLabel(
                                duplicate.location,
                                duplicate.floor,
                                duplicate.roomNo,
                            ),
                        )
                        return@launch
                    }
                    var media: MediaDraft? = null
                    var imageWarning: String? = null
                    if (imageUri != null) {
                        media = runCatching { container.mediaStore.importFromUri(imageUri) }
                            .getOrNull()
                            ?.copy(category = AttachmentCategory.ORDER_SCREENSHOT)
                        if (media == null) {
                            imageWarning = "图片未能读取，记录仅保存了文字"
                        }
                    }
                    try {
                        // 保存前按提取的 location 文字解析地图坐标（复用同址精调坐标优先，
                        // 否则隐私门禁后正向地理编码），确保 AI 快速入库一保存就精准落在地图上。
                        val locatedDraft = resolveDraftCoordinates(draft)
                        val id = container.repository.save(
                            draft = locatedDraft,
                            recordId = null,
                            pendingMedia = listOfNotNull(media),
                            syncBuildingProfile = false,
                            syncProfile = false,
                        )
                        _aiIngest.value = AiIngestUiState.Saved(
                            recordId = id,
                            label = recordLabel(draft.location, draft.floor, draft.roomNo),
                            warning = imageWarning,
                        )
                    } catch (error: Throwable) {
                        media?.let(container.mediaStore::deleteDraft)
                        _aiIngest.value = AiIngestUiState.Failed("保存失败，请稍后重试")
                    }
                }
            }
        }
    }

    fun dismissAiIngest() {
        aiIngestJob?.cancel()
        aiIngestJob = null
        _aiIngest.value = AiIngestUiState.Idle
    }

    /** 保存前按提取的 location 文字解析地图坐标：同址精调坐标优先，否则隐私门禁后正向地理编码。 */
    private suspend fun resolveDraftCoordinates(draft: RecordDraft): RecordDraft {
        val location = draft.location.trim()
        if (location.isBlank() || location == OrderAutoSaver.UNKNOWN_LOCATION) return draft
        val reusable = runCatching {
            container.repository.findReusableCoordinates(location)
        }.getOrNull()
        if (reusable != null) {
            return draft.copy(latitude = reusable.first, longitude = reusable.second)
        }
        val resolved = runCatching {
            container.addressGeocoder.resolve(location)
        }.getOrNull()
        return if (resolved != null) {
            draft.copy(latitude = resolved.latitude, longitude = resolved.longitude)
        } else {
            draft
        }
    }

    private fun recordLabel(location: String, floor: String, roomNo: String): String = buildString {
        append(location)
        val place = listOf(floor, roomNo).filter { it.isNotBlank() }.joinToString("-")
        if (place.isNotBlank()) append(" · ").append(place)
    }

    fun refreshStorage() {
        viewModelScope.launch {
            _storage.value = container.mediaStore.storageUsage()
        }
    }

    fun export(uri: Uri, password: String?) {
        backupJob = viewModelScope.launch {
            _backup.value = BackupUiState(running = true, progress = 0f)
            try {
                val manifest = container.backup.exportBackup(uri, password) { done, total ->
                    _backup.value = BackupUiState(
                        running = true,
                        progress = (done.toFloat() / maxOf(total, 1)).coerceIn(0f, 1f),
                    )
                }
                _backup.value = BackupUiState(
                    message = "已导出 ${manifest.recordCount} 条记录、${manifest.mediaCount} 个附件",
                )
                container.diagnostics.log(
                    "backup_export",
                    "records=${manifest.recordCount} media=${manifest.mediaCount}",
                )
                container.settings.setLastBackupAt(System.currentTimeMillis())
                refreshStorage()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                _backup.value = BackupUiState(
                    message = error.message ?: "导出失败",
                    isError = true,
                )
            }
        }
    }

    fun import(uri: Uri, mode: ImportMode, password: String? = null) {
        backupJob = viewModelScope.launch {
            _backup.value = BackupUiState(running = true, progress = 0f)
            try {
                val summary = container.backup.importBackup(uri, mode, password) { done, total ->
                    _backup.value = BackupUiState(
                        running = true,
                        progress = (done.toFloat() / maxOf(total, 1)).coerceIn(0f, 1f),
                    )
                }
                val skipped = if (summary.skipped > 0) "，跳过 ${summary.skipped} 条重复" else ""
                _backup.value = BackupUiState(
                    message = "已导入 ${summary.imported} 条记录、${summary.media} 个附件$skipped",
                )
                container.diagnostics.log(
                    "backup_import",
                    "imported=${summary.imported} skipped=${summary.skipped} media=${summary.media}",
                )
                refreshStorage()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                _backup.value = BackupUiState(
                    message = error.message ?: "导入失败",
                    isError = true,
                )
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            _backup.value = BackupUiState(running = true, progress = null)
            try {
                container.repository.clearAll()
                container.mediaStore.sweepOrphans(emptySet())
                _backup.value = BackupUiState(message = "所有记录已清除")
                refreshStorage()
            } catch (error: Throwable) {
                _backup.value = BackupUiState(
                    message = error.message ?: "清除失败",
                    isError = true,
                )
            }
        }
    }

    fun dismissBackupMessage() {
        _backup.value = _backup.value.copy(message = null, isError = false)
    }

    fun checkDuplicates() {
        viewModelScope.launch {
            _duplicates.value = container.repository.findDuplicateGroups()
        }
    }

    fun mergeDuplicates() {
        viewModelScope.launch {
            val groups = _duplicates.value ?: return@launch
            var merged = 0
            groups.forEach {
                merged += it.size - 1
                container.repository.mergeGroup(it)
            }
            _duplicates.value = null
            _backup.value = BackupUiState(message = "已合并 $merged 条重复记录")
            refreshStorage()
        }
    }

    fun dismissDuplicates() {
        _duplicates.value = null
    }

    fun exportDiagnostics(uri: Uri) {
        viewModelScope.launch {
            val ok = container.diagnostics.exportTo(uri)
            _backup.value = BackupUiState(
                message = if (ok) "诊断日志已导出" else "导出诊断日志失败",
                isError = !ok,
            )
        }
    }

    fun exportCsv(uri: android.net.Uri, desensitised: Boolean) {
        viewModelScope.launch {
            _backup.value = BackupUiState(running = true, progress = null)
            try {
                val count = container.backup.exportCsv(uri, desensitised)
                _backup.value = BackupUiState(message = "已导出 $count 条记录（CSV）")
                container.diagnostics.log(
                    "csv_export",
                    "records=$count desensitised=$desensitised",
                )
            } catch (error: Throwable) {
                _backup.value = BackupUiState(
                    message = error.message ?: "导出 CSV 失败",
                    isError = true,
                )
            }
        }
    }
}
