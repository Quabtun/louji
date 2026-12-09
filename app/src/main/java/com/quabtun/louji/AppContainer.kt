package com.quabtun.louji

import android.content.Context
import com.quabtun.louji.data.BackupManager
import com.quabtun.louji.data.DeleteUndoController
import com.quabtun.louji.data.DiagnosticLog
import com.quabtun.louji.data.ShareIntake
import com.quabtun.louji.data.LocalMediaStore
import com.quabtun.louji.data.OrderAutoSaver
import com.quabtun.louji.data.OrderTextRecognizer
import com.quabtun.louji.data.RecordRepository
import com.quabtun.louji.data.SettingsStore
import com.quabtun.louji.data.ai.AiConfigStore
import com.quabtun.louji.data.ai.AiOrderAnalyzer
import com.quabtun.louji.data.db.LouJiDatabase
import com.quabtun.louji.update.GitHubUpdater
import com.quabtun.louji.util.AddressGeocoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class AppContainer(private val context: Context) {
    val appContext: Context get() = context

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: LouJiDatabase = LouJiDatabase.build(context)
    val mediaStore = LocalMediaStore(context)
    val repository = RecordRepository(database, mediaStore)
    val settings = SettingsStore(context)
    val addressGeocoder = AddressGeocoder(context)
    val orderAutoSaver = OrderAutoSaver(repository, mediaStore, addressGeocoder)
    val backup = BackupManager(context, repository, mediaStore)
    val updater = GitHubUpdater(context)
    val deleteUndo = DeleteUndoController()
    val diagnostics = DiagnosticLog(context)
    val shareIntake = ShareIntake()
    val orderTextRecognizer = OrderTextRecognizer(context, diagnostics)
    val aiConfigStore = AiConfigStore(context)
    val aiOrderAnalyzer = AiOrderAnalyzer(context, aiConfigStore, orderTextRecognizer)

    init {
        // 启动即把持久化的工作城市/区县同步给地址解析器（AddressGeocoder 自身也已落盘，冷启动零延迟）。
        appScope.launch {
            settings.settings.collect { value ->
                addressGeocoder.setWorkRegion(value.workCity, value.workDistrict)
            }
        }
    }
}
