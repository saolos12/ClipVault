package com.clipvault.app

import android.app.Application
import com.clipvault.app.data.AppDatabase
import com.clipvault.app.data.SettingsRepository
import com.clipvault.app.engine.YoutubeDlEngine
import com.clipvault.app.service.DownloadForegroundService
import com.clipvault.app.service.DownloadQueueManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ClipVaultApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var queueManager: DownloadQueueManager
        private set

    override fun onCreate() {
        super.onCreate()
        DownloadForegroundService.ensureChannels(this)
        database = AppDatabase.getInstance(this)
        settingsRepository = SettingsRepository(this)
        queueManager = DownloadQueueManager(
            appContext = this,
            dao = database.downloadDao(),
            settingsRepo = settingsRepository
        )

        // Warm up yt-dlp/ffmpeg/QuickJS extraction off the main thread and run 24h Wi-Fi update check.
        appScope.launch {
            runCatching {
                YoutubeDlEngine.ensureInitialized(this@ClipVaultApp)
                val settings = settingsRepository.current()
                val version = YoutubeDlEngine.getVersion(this@ClipVaultApp)
                if (settings.lastYtDlpVersion.isBlank() && version.isNotBlank()) {
                    settingsRepository.recordEngineCheck(settings.lastEngineUpdateCheckMs, version)
                }
                val now = System.currentTimeMillis()
                val dayMs = 24L * 60L * 60L * 1000L
                if (settings.autoUpdateEngine &&
                    (now - settings.lastEngineUpdateCheckMs) >= dayMs &&
                    queueManager.isOnUnmeteredWifi()
                ) {
                    val res = YoutubeDlEngine.updateEngine(this@ClipVaultApp, settings.updateChannel)
                    settingsRepository.recordEngineCheck(now, res.version)
                }
            }
        }
    }
}
