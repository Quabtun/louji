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

class AppContainer(private val context: Context) {
    val appContext: Context get() = context

    val database: LouJiDatabase = LouJiDatabase.build(context)
    val mediaStore = LocalMediaStore(context)
    val repository = RecordRepository(database, mediaStore)
    val addressGeocoder = AddressGeocoder(context)
    val orderAutoSaver = OrderAutoSaver(repository, mediaStore, addressGeocoder)
    val settings = SettingsStore(context)
    val backup = BackupManager(context, repository, mediaStore)
    val updater = GitHubUpdater(context)
    val deleteUndo = DeleteUndoController()
    val diagnostics = DiagnosticLog(context)
    val shareIntake = ShareIntake()
    val orderTextRecognizer = OrderTextRecognizer(context, diagnostics)
    val aiConfigStore = AiConfigStore(context)
    val aiOrderAnalyzer = AiOrderAnalyzer(context, aiConfigStore, orderTextRecognizer)
}
