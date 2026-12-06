package com.clipvault.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clipvault.app.domain.AppSettings
import com.clipvault.app.domain.AudioQualityMode
import com.clipvault.app.domain.FilenameTemplate
import com.clipvault.app.domain.QuickShareMode
import com.clipvault.app.domain.ThemeMode
import com.clipvault.app.domain.UpdateChannelPref
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "clipvault_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val COMPATIBLE_H264 = booleanPreferencesKey("compatible_h264")
        val TIKTOK_NO_WATERMARK = booleanPreferencesKey("tiktok_no_watermark")
        val AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val SQUARE_MP3_COVER = booleanPreferencesKey("square_mp3_cover")
        val FILENAME_TEMPLATE = stringPreferencesKey("filename_template")
        val QUICK_SHARE_MODE = stringPreferencesKey("quick_share_mode")
        val AUTO_DETECT_EXTRA = booleanPreferencesKey("auto_detect_extra_platforms")
        val USE_COOKIES_FILE = booleanPreferencesKey("use_cookies_file")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val UPDATE_CHANNEL = stringPreferencesKey("update_channel")
        val AUTO_UPDATE_ENGINE = booleanPreferencesKey("auto_update_engine")
        val LAST_ENGINE_CHECK_MS = longPreferencesKey("last_engine_check_ms")
        val LAST_YTDLP_VERSION = stringPreferencesKey("last_ytdlp_version")
        val AUTO_CHECK_APP_UPDATES = booleanPreferencesKey("auto_check_app_updates")
        val LAST_APP_UPDATE_CHECK_MS = longPreferencesKey("last_app_update_check_ms")
        val SKIPPED_APP_VERSION = stringPreferencesKey("skipped_app_version")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            compatibleH264 = prefs[Keys.COMPATIBLE_H264] ?: false,
            tiktokNoWatermark = prefs[Keys.TIKTOK_NO_WATERMARK] ?: true,
            audioQualityMode = prefs[Keys.AUDIO_QUALITY]
                ?.let { runCatching { AudioQualityMode.valueOf(it) }.getOrNull() }
                ?: AudioQualityMode.MP3_320,
            squareMp3Cover = prefs[Keys.SQUARE_MP3_COVER] ?: true,
            filenameTemplate = prefs[Keys.FILENAME_TEMPLATE]
                ?.let { runCatching { FilenameTemplate.valueOf(it) }.getOrNull() }
                ?: FilenameTemplate.TITLE,
            quickShareMode = prefs[Keys.QUICK_SHARE_MODE]
                ?.let { runCatching { QuickShareMode.valueOf(it) }.getOrNull() }
                ?: QuickShareMode.ASK,
            autoDetectExtraPlatforms = prefs[Keys.AUTO_DETECT_EXTRA] ?: false,
            useCookiesFile = prefs[Keys.USE_COOKIES_FILE] ?: false,
            recentSearches = prefs[Keys.RECENT_SEARCHES]
                ?.split('\n')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.take(8)
                .orEmpty(),
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
            maxConcurrent = (prefs[Keys.MAX_CONCURRENT] ?: 1).coerceIn(1, 3),
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.DARK,
            updateChannel = prefs[Keys.UPDATE_CHANNEL]
                ?.let { runCatching { UpdateChannelPref.valueOf(it) }.getOrNull() }
                ?: UpdateChannelPref.NIGHTLY,
            autoUpdateEngine = prefs[Keys.AUTO_UPDATE_ENGINE] ?: true,
            lastEngineUpdateCheckMs = prefs[Keys.LAST_ENGINE_CHECK_MS] ?: 0L,
            lastYtDlpVersion = prefs[Keys.LAST_YTDLP_VERSION] ?: "",
            autoCheckAppUpdates = prefs[Keys.AUTO_CHECK_APP_UPDATES] ?: true,
            lastAppUpdateCheckMs = prefs[Keys.LAST_APP_UPDATE_CHECK_MS] ?: 0L,
            skippedAppVersion = prefs[Keys.SKIPPED_APP_VERSION] ?: ""
        )
    }

    suspend fun current(): AppSettings = settingsFlow.first()

    suspend fun setCompatibleH264(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.COMPATIBLE_H264] = enabled }
    }

    suspend fun setTiktokNoWatermark(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.TIKTOK_NO_WATERMARK] = enabled }
    }

    suspend fun setAudioQualityMode(mode: AudioQualityMode) {
        context.settingsDataStore.edit { it[Keys.AUDIO_QUALITY] = mode.name }
    }

    suspend fun setSquareMp3Cover(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SQUARE_MP3_COVER] = enabled }
    }

    suspend fun setFilenameTemplate(template: FilenameTemplate) {
        context.settingsDataStore.edit { it[Keys.FILENAME_TEMPLATE] = template.name }
    }

    suspend fun setQuickShareMode(mode: QuickShareMode) {
        context.settingsDataStore.edit { it[Keys.QUICK_SHARE_MODE] = mode.name }
    }

    suspend fun setAutoDetectExtraPlatforms(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_DETECT_EXTRA] = enabled }
    }

    suspend fun setUseCookiesFile(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_COOKIES_FILE] = enabled }
    }

    suspend fun addRecentSearch(query: String) {
        val clean = query.trim().replace('\n', ' ')
        if (clean.isEmpty()) return
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.RECENT_SEARCHES]
                ?.split('\n')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
                .orEmpty()
            val updated = (listOf(clean) + current).take(8)
            prefs[Keys.RECENT_SEARCHES] = updated.joinToString("\n")
        }
    }

    suspend fun removeRecentSearch(query: String) {
        context.settingsDataStore.edit { prefs ->
            val updated = prefs[Keys.RECENT_SEARCHES]
                ?.split('\n')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() && !it.equals(query.trim(), ignoreCase = true) }
                .orEmpty()
            prefs[Keys.RECENT_SEARCHES] = updated.joinToString("\n")
        }
    }

    suspend fun clearRecentSearches() {
        context.settingsDataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setMaxConcurrent(count: Int) {
        context.settingsDataStore.edit { it[Keys.MAX_CONCURRENT] = count.coerceIn(1, 3) }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUpdateChannel(channel: UpdateChannelPref) {
        context.settingsDataStore.edit { it[Keys.UPDATE_CHANNEL] = channel.name }
    }

    suspend fun setAutoUpdateEngine(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_UPDATE_ENGINE] = enabled }
    }

    suspend fun recordEngineCheck(timestampMs: Long, version: String?) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_ENGINE_CHECK_MS] = timestampMs
            if (!version.isNullOrBlank()) {
                prefs[Keys.LAST_YTDLP_VERSION] = version
            }
        }
    }

    suspend fun setAutoCheckAppUpdates(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_CHECK_APP_UPDATES] = enabled }
    }

    suspend fun recordAppUpdateCheck(timestampMs: Long) {
        context.settingsDataStore.edit { it[Keys.LAST_APP_UPDATE_CHECK_MS] = timestampMs }
    }

    suspend fun setSkippedAppVersion(tag: String) {
        context.settingsDataStore.edit { it[Keys.SKIPPED_APP_VERSION] = tag }
    }
}
