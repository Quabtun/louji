package com.quabtun.louji

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LouJiApp : Application() {
    lateinit var container: AppContainer
        private set

    private val maintenanceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // AMap compliance gate: must run before any MapView / location client is created.
        runCatching {
            com.amap.api.maps.MapsInitializer.updatePrivacyShow(this, true, true)
            com.amap.api.maps.MapsInitializer.updatePrivacyAgree(this, true)
            com.amap.api.location.AMapLocationClient.updatePrivacyShow(this, true, true)
            com.amap.api.location.AMapLocationClient.updatePrivacyAgree(this, true)
            com.amap.api.services.core.ServiceSettings.updatePrivacyShow(this, true, true)
            com.amap.api.services.core.ServiceSettings.updatePrivacyAgree(this, true)
        }
        container = AppContainer(this)
        container.diagnostics.log("app_start", "version=${com.quabtun.louji.BuildConfig.VERSION_NAME}")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { container.diagnostics.logCrash(throwable) }
            previousHandler?.uncaughtException(thread, throwable)
        }
        maintenanceScope.launch {
            runCatching {
                container.mediaStore.sweepOrphans(
                    keepPaths = container.repository.referencedMediaPaths(),
                    minAgeMs = 5 * 60 * 1000L,
                )
            }
            runCatching {
                container.repository.purgeTrashed(7 * 24 * 60 * 60 * 1000L)
            }.onFailure {
                container.diagnostics.log("purge_trashed", "failed: ${it.message.orEmpty()}")
            }
            runCatching {
                container.backup.cleanupStaleCache()
            }
        }
    }
}
