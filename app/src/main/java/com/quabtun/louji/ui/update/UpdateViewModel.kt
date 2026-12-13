package com.quabtun.louji.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quabtun.louji.AppContainer
import com.quabtun.louji.BuildConfig
import com.quabtun.louji.update.CachedUpdate
import com.quabtun.louji.update.UpdateInfo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface UpdateUiState {
    data object Hidden : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val manual: Boolean) : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState

    /** A newer APK is fully cached — installable without any network. */
    data class Ready(val info: UpdateInfo, val file: File) : UpdateUiState

    /**
     * Download stopped (paused / minimized / killed / transient failure) with `.part` bytes
     * kept on disk. [message] carries the human-readable reason when the stop was a failure,
     * so the sheet never shows a bare "0%" with no explanation.
     */
    data class Paused(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val message: String = "",
    ) : UpdateUiState

    data class Downloading(
        val info: UpdateInfo,
        val progress: Float,
        val downloadedBytes: Long = 0L,
        val totalBytes: Long = 0L,
    ) : UpdateUiState

    data class NeedsPermission(val info: UpdateInfo, val file: File) : UpdateUiState
    data class Error(val message: String, val manual: Boolean) : UpdateUiState
}

class UpdateViewModel(
    private val container: AppContainer,
    /**
     * Test-only seam: overrides the container's updater so instrumentation can drive the
     * download against a MockWebServer. Production always passes null (uses container's).
     */
    private val updaterOverride: com.quabtun.louji.update.GitHubUpdater? = null,
) : ViewModel() {
    private val updater get() = updaterOverride ?: container.updater
    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Hidden)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    /**
     * Sheet visibility is orthogonal to the download task: [minimize] only hides the UI while
     * the download keeps running in the background.
     */
    private val _sheetVisible = MutableStateFlow(false)
    val sheetVisible: StateFlow<Boolean> = _sheetVisible.asStateFlow()

    val currentVersion: String = BuildConfig.VERSION_NAME

    private var startupChecked = false
    private var downloadJob: Job? = null
    private var downloadGeneration = 0
    private var downloadPaused = false

    /**
     * Looks at the local cache first. A verified full APK of a newer version jumps straight to
     * [UpdateUiState.Ready] with no network; a partial download surfaces as [UpdateUiState.Paused].
     * Returns true when the cache decided the state.
     */
    fun inspectCache(): Boolean {
        return try {
            when (val cached = updater.inspectCachedUpdate(BuildConfig.VERSION_NAME)) {
                is CachedUpdate.Ready -> {
                    _state.value = UpdateUiState.Ready(cached.info, cached.file)
                    true
                }
                is CachedUpdate.Partial -> {
                    _state.value = UpdateUiState.Paused(
                        info = cached.info,
                        downloadedBytes = cached.downloadedBytes,
                        totalBytes = cached.info.apkSize,
                    )
                    true
                }
                CachedUpdate.None -> false
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun checkOnStartup() {
        if (startupChecked) return
        startupChecked = true
        // A cached full package must win over a silent network check: install first.
        if (inspectCache()) return
        viewModelScope.launch {
            val settings = container.settings.settings.first()
            if (!settings.autoCheckUpdates) return@launch
            val elapsed = System.currentTimeMillis() - settings.lastUpdateCheck
            if (settings.lastUpdateCheck > 0 && elapsed < CHECK_INTERVAL_MS) return@launch
            runCheck(manual = false)
        }
    }

    /**
     * Opens the sheet for whatever is already on disk / in flight (offline safe), or runs a
     * remote check when there is nothing cached yet. Also covers the startup-check window so
     * tapping the row always gives visible feedback.
     */
    fun openCachedOrCheck() {
        when (_state.value) {
            is UpdateUiState.Downloading,
            is UpdateUiState.Ready,
            is UpdateUiState.Paused,
            is UpdateUiState.NeedsPermission,
            -> {
                showSheet()
                return
            }
            // A startup check is already in flight: surface the sheet instead of doing nothing.
            is UpdateUiState.Checking -> {
                showSheet()
                return
            }
            else -> Unit
        }
        // A live state with an empty sheet: refresh from the cache, then fall back to network.
        if (inspectCache() && _state.value !is UpdateUiState.Hidden) {
            showSheet()
            return
        }
        checkNow()
    }

    /**
     * Always queries the remote endpoint. A local partial of an older version must never block
     * discovering a newer release: if the remote is newer than the cached version, the remote
     * wins; otherwise the local cache stays and is reused without re-downloading.
     */
    fun checkNow() {
        if (_state.value is UpdateUiState.Checking || _state.value is UpdateUiState.Downloading) return
        val manualCheck = true
        viewModelScope.launch {
            showSheet()
            _state.value = UpdateUiState.Checking
            try {
                val info = updater.check(BuildConfig.VERSION_NAME)
                container.settings.setLastUpdateCheck(System.currentTimeMillis())
                val cached = runCatching { updater.cachedInfoOrNull() }.getOrNull()
                // "绝不重复下载同一版本": a remote that is not newer than what we already
                // cached (full or partial) is superseded by the local cache.
                val remoteSupersededByCache = info != null && cached != null &&
                    !com.quabtun.louji.update.AppVersion.isNewer(info.versionName, cached.versionName)
                when {
                    remoteSupersededByCache -> {
                        inspectCache()
                        if (_state.value is UpdateUiState.Hidden && manualCheck) {
                            _state.value = UpdateUiState.UpToDate(manual = true)
                        }
                    }
                    info != null -> _state.value = UpdateUiState.Available(info)
                    else -> {
                        if (inspectCache() && _state.value !is UpdateUiState.Hidden) {
                            // Cache restored (Ready/Paused) — keep it visible.
                        } else if (manualCheck) {
                            _state.value = UpdateUiState.UpToDate(manual = true)
                        } else {
                            _state.value = UpdateUiState.Hidden
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                _state.value = UpdateUiState.Error(error.message ?: "检查更新失败", manual = true)
            }
        }
    }

    private fun cachedInfoOrInspect(): UpdateInfo? {
        return updater.cachedInfoOrNull()?.also { if (_state.value is UpdateUiState.Hidden) inspectCache() }
    }

    fun showSheet() {
        _sheetVisible.value = true
    }

    fun download(forceRestart: Boolean = false) {
        val current = _state.value
        val info = when (current) {
            is UpdateUiState.Available -> current.info
            is UpdateUiState.Paused -> current.info
            else -> return
        }
        val generation = ++downloadGeneration
        downloadPaused = false
        val startedBytes = if (forceRestart) {
            0L
        } else {
            (current as? UpdateUiState.Paused)?.downloadedBytes ?: 0L
        }
        _state.value = UpdateUiState.Downloading(info, 0f, startedBytes, info.apkSize)
        showSheet()
        downloadJob = viewModelScope.launch {
            try {
                val file = downloadWithRetry(info = info, forceRestart = forceRestart) {
                        downloaded: Long, total: Long ->
                    if (generation == downloadGeneration && !downloadPaused) {
                        val fraction = if (total > 0) {
                            (downloaded.toFloat() / total).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        _state.value = UpdateUiState.Downloading(
                            info = info,
                            progress = fraction,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        )
                    }
                }
                if (generation == downloadGeneration) {
                    _state.value = UpdateUiState.Ready(info, file)
                    // Download finished while minimized: surface it again so the rider can install.
                    _sheetVisible.value = true
                }
            } catch (error: CancellationException) {
                // Pause / minimize: the updater keeps the .part so nothing is lost.
                if (generation == downloadGeneration && downloadPaused) {
                    _state.value = UpdateUiState.Paused(
                        info = info,
                        downloadedBytes = currentPartialBytes(info),
                        totalBytes = info.apkSize,
                    )
                }
                throw error
            } catch (error: Throwable) {
                if (generation == downloadGeneration) {
                    if (error.message?.contains("校验失败") == true) {
                        _state.value = UpdateUiState.Error(
                            message = error.message ?: "下载失败，请重试",
                            manual = true,
                        )
                        _sheetVisible.value = true
                    } else {
                        // 保留 .part 以便续传；同时把真实原因告诉用户，绝不静默停在 0%。
                        _state.value = UpdateUiState.Paused(
                            info = info,
                            downloadedBytes = currentPartialBytes(info),
                            totalBytes = info.apkSize,
                            message = "下载中断：${downloadFailureReason(error)}，可点「继续下载」重试",
                        )
                        _sheetVisible.value = true
                    }
                }
            }
        }
    }

    /**
     * Runs the download once, retrying a single time for transient network errors
     * (timeouts / DNS / connection reset). The updater keeps the `.part`, so a retry resumes
     * instead of restarting. Integrity and security refusals are never retried.
     */
    private suspend fun downloadWithRetry(
        info: UpdateInfo,
        forceRestart: Boolean,
        onProgress: (Long, Long) -> Unit,
    ): File {
        var attempt = 0
        while (true) {
            try {
                return updater.download(
                    info = info,
                    forceRestart = forceRestart,
                    onProgress = onProgress,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                // 一次切网/超时不应让用户永远停在 0%；第二轮仍失败才交给 UI 提示。
                if (attempt == 0 && isTransientDownloadError(error)) {
                    attempt++
                    continue
                }
                throw error
            }
        }
    }

    /** 只对真正的网络抖动自动重试；校验失败、地址不受信任、包过大、4xx 一律不重试。 */
    private fun isTransientDownloadError(error: Throwable): Boolean {
        if (error !is java.io.IOException) return false
        val message = error.message.orEmpty()
        if (message.contains("校验") || message.contains("不受信任") || message.contains("过大")) {
            return false
        }
        if (Regex("HTTP 4\\d\\d").containsMatchIn(message)) return false
        return true
    }

    /** 把底层异常翻译成用户能看懂的原因（不放堆栈、不带 URL）。 */
    private fun downloadFailureReason(error: Throwable): String = when (error) {
        is java.net.SocketTimeoutException -> "网络超时"
        is java.net.UnknownHostException -> "无法解析服务器地址，请检查网络或代理"
        is javax.net.ssl.SSLException -> "加密连接失败，请检查网络或代理"
        is java.net.ConnectException -> "连接服务器失败"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "网络异常"
    }

    /** Pauses the running download without deleting anything on disk. */
    fun pauseDownload() {
        val downloading = _state.value as? UpdateUiState.Downloading ?: return
        downloadPaused = true
        _state.value = UpdateUiState.Paused(
            info = downloading.info,
            downloadedBytes = currentPartialBytes(downloading.info),
            totalBytes = downloading.totalBytes.takeIf { it > 0 } ?: downloading.info.apkSize,
        )
        downloadGeneration++
        downloadJob?.cancel()
    }

    private fun currentPartialBytes(info: UpdateInfo): Long = runCatching {
        val version = info.versionName.filter { it.isLetterOrDigit() || it in "._-" }.take(64)
        File(container.appContext.cacheDir, "updates")
            .resolve("louji-$version.apk.part")
            .takeIf { it.isFile }?.length() ?: 0L
    }.getOrDefault(0L)

    fun install() {
        val target = installTarget(_state.value) ?: return
        if (!updater.canInstallPackages()) {
            _state.value = UpdateUiState.NeedsPermission(target.first, target.second)
            _sheetVisible.value = true
            return
        }
        try {
            updater.install(target.second)
        } catch (error: Throwable) {
            _state.value = UpdateUiState.Error(
                message = error.message ?: "无法打开安装器",
                manual = true,
            )
            _sheetVisible.value = true
        }
    }

    fun openInstallPermissionSettings() {
        try {
            updater.openInstallPermissionSettings()
        } catch (error: Throwable) {
            _state.value = UpdateUiState.Error(
                message = error.message ?: "无法打开系统设置",
                manual = true,
            )
            _sheetVisible.value = true
        }
    }

    /**
     * Minimizes the sheet only. The download task keeps running with its live state untouched;
     * a later `onProgress` update cannot re-open the UI because it never touches
     * `sheetVisible`.
     */
    fun minimize() {
        _sheetVisible.value = false
    }

    fun consumeUpToDate(): Boolean {
        val current = _state.value
        if (current is UpdateUiState.UpToDate && current.manual) {
            _state.value = UpdateUiState.Hidden
            _sheetVisible.value = false
            return true
        }
        return false
    }

    fun consumeError(): String? {
        val current = _state.value
        if (current is UpdateUiState.Error && current.manual) {
            _state.value = UpdateUiState.Hidden
            _sheetVisible.value = false
            return current.message
        }
        return null
    }

    private suspend fun runCheck(manual: Boolean) {
        _state.value = UpdateUiState.Checking
        try {
            val info = updater.check(BuildConfig.VERSION_NAME)
            container.settings.setLastUpdateCheck(System.currentTimeMillis())
            _state.value = if (info == null) {
                if (manual) UpdateUiState.UpToDate(manual = true) else UpdateUiState.Hidden
            } else {
                UpdateUiState.Available(info)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            _state.value = if (manual) {
                UpdateUiState.Error(error.message ?: "检查更新失败", manual = true)
            } else {
                UpdateUiState.Hidden
            }
        }
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    }
}

/** The retry button lives in NeedsPermission, so both states must resolve to an install target. */
internal fun installTarget(state: UpdateUiState): Pair<UpdateInfo, File>? = when (state) {
    is UpdateUiState.Ready -> state.info to state.file
    is UpdateUiState.NeedsPermission -> state.info to state.file
    else -> null
}
