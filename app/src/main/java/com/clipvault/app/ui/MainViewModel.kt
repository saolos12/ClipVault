package com.clipvault.app.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clipvault.app.BuildConfig
import com.clipvault.app.ClipVaultApp
import com.clipvault.app.data.DownloadEntity
import com.clipvault.app.domain.AppSettings
import com.clipvault.app.domain.AudioQualityMode
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.ErrorMapper
import com.clipvault.app.domain.FilenameTemplate
import com.clipvault.app.domain.ImageRequestMode
import com.clipvault.app.domain.LinkParser
import com.clipvault.app.domain.MediaPreview
import com.clipvault.app.domain.ParsedLink
import com.clipvault.app.domain.Platform
import com.clipvault.app.domain.PlaylistPreview
import com.clipvault.app.domain.QuickShareMode
import com.clipvault.app.domain.SearchResultItem
import com.clipvault.app.domain.ThemeMode
import com.clipvault.app.domain.UpdateChannelPref
import com.clipvault.app.engine.AppReleaseInfo
import com.clipvault.app.engine.AppUpdateManager
import com.clipvault.app.engine.CookiesInfo
import com.clipvault.app.engine.CookiesStore
import com.clipvault.app.engine.MediaStoreExporter
import com.clipvault.app.engine.YoutubeDlEngine
import com.clipvault.app.service.DownloadEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class HistoryFilter(val label: String) {
    ALL("Todo"),
    MP4("MP4"),
    MP3("MP3"),
    IMAGE("Fotos")
}

data class SearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val results: List<SearchResultItem> = emptyList(),
    val limit: Int = 12,
    val hasSearched: Boolean = false,
    val errorMessage: String? = null
)

data class PendingDuplicate(
    val parsed: ParsedLink,
    val format: DownloadFormat,
    val existing: DownloadEntity,
    val maxHeight: Int?,
    val compatibleH264Override: Boolean?
)

data class PendingPlaylistChoice(
    val parsed: ParsedLink,
    val format: DownloadFormat,
    val maxHeight: Int?,
    val compatibleH264Override: Boolean?
)

data class PlaylistSheetState(
    val format: DownloadFormat,
    val maxHeight: Int?,
    val compatibleH264Override: Boolean?,
    val isLoading: Boolean = true,
    val preview: PlaylistPreview? = null,
    val selectedIds: Set<String> = emptySet(),
    val errorMessage: String? = null
)

data class LinkUiState(
    val rawInput: String = "",
    val parsed: ParsedLink? = null,
    val fromClipboard: Boolean = false,
    val unsupportedInputError: Boolean = false,
    val isLoadingPreview: Boolean = false,
    val preview: MediaPreview? = null,
    val previewError: String? = null,
    val selectedMaxHeight: Int? = null,
    val compatibleOverride: Boolean? = null,
    val clipboardBanner: ParsedLink? = null,
    val showQualitySheet: Boolean = false,
    val pendingPlaylistChoice: PendingPlaylistChoice? = null,
    val playlistSheet: PlaylistSheetState? = null,
    val pendingDuplicate: PendingDuplicate? = null
)

data class EngineUpdateUiState(
    val isUpdating: Boolean = false,
    val statusMessage: String? = null,
    val currentVersion: String = ""
)

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val availableRelease: AppReleaseInfo? = null,
    val bannerDismissed: Boolean = false,
    val showDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadPercent: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedApkPath: String? = null,
    val needsInstallPermission: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val showBanner: Boolean
        get() = availableRelease != null && !bannerDismissed
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ClipVaultApp
    private val dao = app.database.downloadDao()
    private val settingsRepo = app.settingsRepository
    private val queueManager = app.queueManager

    private val _linkState = MutableStateFlow(LinkUiState())
    val linkState: StateFlow<LinkUiState> = _linkState.asStateFlow()

    private val _engineState = MutableStateFlow(EngineUpdateUiState())
    val engineState: StateFlow<EngineUpdateUiState> = _engineState.asStateFlow()

    private val _appUpdateState = MutableStateFlow(AppUpdateUiState())
    val appUpdateState: StateFlow<AppUpdateUiState> = _appUpdateState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    private val _cookiesInfo = MutableStateFlow(CookiesInfo(exists = false))
    val cookiesInfo: StateFlow<CookiesInfo> = _cookiesInfo.asStateFlow()

    private val _historyQuery = MutableStateFlow("")
    val historyQuery: StateFlow<String> = _historyQuery.asStateFlow()

    private val _historyFilter = MutableStateFlow(HistoryFilter.ALL)
    val historyFilter: StateFlow<HistoryFilter> = _historyFilter.asStateFlow()

    private val _deleteTarget = MutableStateFlow<DownloadEntity?>(null)
    val deleteTarget: StateFlow<DownloadEntity?> = _deleteTarget.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val queueItems: StateFlow<List<DownloadEntity>> = dao.observeQueueAndFailed()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allHistory: StateFlow<List<DownloadEntity>> = dao.observeCompletedHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredHistory: StateFlow<List<DownloadEntity>> = combine(
        allHistory,
        _historyQuery,
        _historyFilter
    ) { items, query, filter ->
        val q = query.trim().lowercase()
        items.filter { item ->
            val formatMatch = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.MP4 -> item.formatEnum == DownloadFormat.MP4
                HistoryFilter.MP3 -> item.formatEnum == DownloadFormat.MP3
                HistoryFilter.IMAGE -> item.formatEnum == DownloadFormat.IMAGE
            }
            val queryMatch = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                (item.author?.lowercase()?.contains(q) == true) ||
                (item.playlistSubfolder?.lowercase()?.contains(q) == true) ||
                (item.fileName?.lowercase()?.contains(q) == true)
            formatMatch && queryMatch
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val dismissedClipboardKeys = HashSet<String>()
    private var lastAutoLoadedClipboardKey: String? = null
    private var previewJob: Job? = null
    private var playlistJob: Job? = null
    private var previewProcessId: String? = null
    private var playlistProcessId: String? = null
    private var searchJob: Job? = null
    private var searchProcessId: String? = null
    private var appUpdateDownloadJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            AppUpdateManager.cleanupOldCachedApks(app)
            _cookiesInfo.value = CookiesStore.info(app)
        }
        viewModelScope.launch {
            val ver = YoutubeDlEngine.getVersion(app)
            _engineState.update { it.copy(currentVersion = ver) }
        }
        viewModelScope.launch {
            maybeAutoCheckAppUpdate()
        }
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { s ->
                if (s.lastYtDlpVersion.isNotBlank()) {
                    _engineState.update { it.copy(currentVersion = s.lastYtDlpVersion) }
                }
            }
        }
        viewModelScope.launch {
            queueManager.events.collect { event ->
                when (event) {
                    is DownloadEvent.Completed ->
                        _snackbarMessages.tryEmit("Listo: ${event.entity.title}")
                    is DownloadEvent.Notice ->
                        _snackbarMessages.tryEmit(event.message)
                    is DownloadEvent.Failed -> Unit
                }
            }
        }
    }

    fun checkClipboardOnFocus() {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = runCatching {
            if (!cm.hasPrimaryClip()) null else cm.primaryClip?.getItemAt(0)?.coerceToText(app)?.toString()
        }.getOrNull() ?: return

        viewModelScope.launch {
            val allowExtra = settingsRepo.current().autoDetectExtraPlatforms
            val parsed = LinkParser.parse(clip, allowExtraPlatforms = allowExtra) ?: return@launch
            val key = parsed.canonicalKey
            if (key in dismissedClipboardKeys) return@launch

            val current = _linkState.value
            if (current.parsed?.canonicalKey == key) return@launch
            if (lastAutoLoadedClipboardKey == key && current.rawInput.isBlank()) return@launch

            val alreadyDoneMp4 = dao.findDuplicate(key, DownloadFormat.MP4.name)
            val alreadyDoneMp3 = dao.findDuplicate(key, DownloadFormat.MP3.name)
            if (parsed.isAudioOnly && alreadyDoneMp3 != null) return@launch
            if (alreadyDoneMp4 != null && alreadyDoneMp3 != null) {
                return@launch
            }
            if (_linkState.value.rawInput.isBlank()) {
                lastAutoLoadedClipboardKey = key
                applyParsedLink(parsed, rawText = parsed.rawUrl, fromClipboard = true)
            } else {
                _linkState.update { it.copy(clipboardBanner = parsed) }
            }
        }
    }

    fun pasteFromClipboard() {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = runCatching {
            cm?.primaryClip?.getItemAt(0)?.coerceToText(app)?.toString()
        }.getOrNull()?.trim().orEmpty()
        if (text.isEmpty()) {
            _snackbarMessages.tryEmit("El portapapeles está vacío.")
            return
        }
        onInputChanged(text, fromClipboard = false)
    }

    fun acceptClipboardBanner() {
        val banner = _linkState.value.clipboardBanner ?: return
        lastAutoLoadedClipboardKey = banner.canonicalKey
        applyParsedLink(banner, rawText = banner.rawUrl, fromClipboard = true)
    }

    fun dismissClipboardBanner() {
        val banner = _linkState.value.clipboardBanner ?: return
        dismissedClipboardKeys.add(banner.canonicalKey)
        _linkState.update { it.copy(clipboardBanner = null) }
    }

    fun onInputChanged(newText: String, fromClipboard: Boolean = false) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) {
            clearInput(markDismissed = false)
            return
        }
        val parsed = LinkParser.parse(trimmed)
        if (parsed != null) {
            if (_linkState.value.parsed?.canonicalKey == parsed.canonicalKey &&
                _linkState.value.parsed?.playlistId == parsed.playlistId
            ) {
                _linkState.update { it.copy(rawInput = newText, unsupportedInputError = false) }
                return
            }
            applyParsedLink(parsed, rawText = newText, fromClipboard = fromClipboard)
        } else {
            cancelPreviewFetch()
            val looksLikeUrl = trimmed.contains("http://", true) ||
                trimmed.contains("https://", true) ||
                trimmed.contains(".com", true) ||
                trimmed.contains(".be/", true)
            _linkState.update {
                it.copy(
                    rawInput = newText,
                    parsed = null,
                    fromClipboard = false,
                    unsupportedInputError = looksLikeUrl,
                    isLoadingPreview = false,
                    preview = null,
                    previewError = null,
                    selectedMaxHeight = null,
                    compatibleOverride = null
                )
            }
        }
    }

    fun loadExternalSharedText(sharedText: String?, fromClipboard: Boolean = false): Boolean {
        val parsed = LinkParser.parse(sharedText, allowExtraPlatforms = true) ?: return false
        applyParsedLink(parsed, rawText = parsed.rawUrl, fromClipboard = fromClipboard)
        return true
    }

    /**
     * Used by ShareReceiverActivity and QuickClipboardTileService to support 1-tap auto-download
     * when QuickShareMode is AUTO_MP4 or AUTO_MP3 (reads real persisted DataStore preferences).
     */
    fun handleExternalLinkWithQuickMode(
        rawText: String?,
        fromClipboard: Boolean,
        onInvalidLink: () -> Unit,
        onAutoEnqueued: (DownloadFormat) -> Unit,
        onShowSheet: () -> Unit
    ) {
        val parsed = LinkParser.parse(rawText, allowExtraPlatforms = true)
        if (parsed == null) {
            onInvalidLink()
            return
        }
        viewModelScope.launch {
            val currentSettings = settingsRepo.current()
            val targetFormat = when (currentSettings.quickShareMode) {
                QuickShareMode.ASK -> null
                QuickShareMode.AUTO_MP4 -> DownloadFormat.MP4
                QuickShareMode.AUTO_MP3 -> DownloadFormat.MP3
            }

            if (targetFormat != null &&
                !parsed.isPurePlaylist &&
                !parsed.isDirectImage &&
                !(targetFormat == DownloadFormat.MP4 && (parsed.isTikTokPhoto || parsed.isAudioOnly))
            ) {
                val existing = queueManager.findDuplicate(parsed.canonicalKey, targetFormat)
                val stillValid = existing != null && (
                    existing.statusEnum.isActive ||
                        withContext(Dispatchers.IO) {
                            MediaStoreExporter.exists(app, existing.contentUri, existing.legacyFilePath)
                        }
                    )
                if (existing != null && stillValid) {
                    applyParsedLink(parsed, rawText = parsed.rawUrl, fromClipboard = fromClipboard)
                    _linkState.update {
                        it.copy(
                            pendingDuplicate = PendingDuplicate(
                                parsed = parsed,
                                format = targetFormat,
                                existing = existing,
                                maxHeight = null,
                                compatibleH264Override = null
                            )
                        )
                    }
                    onShowSheet()
                } else {
                    queueManager.enqueueSingle(
                        parsed = parsed,
                        format = targetFormat,
                        preview = null,
                        maxHeight = null,
                        compatibleH264Override = null
                    )
                    dismissedClipboardKeys.add(parsed.canonicalKey)
                    onAutoEnqueued(targetFormat)
                }
            } else {
                applyParsedLink(parsed, rawText = parsed.rawUrl, fromClipboard = fromClipboard)
                onShowSheet()
            }
        }
    }

    fun clearInput(markDismissed: Boolean = true) {
        if (markDismissed) {
            _linkState.value.parsed?.canonicalKey?.let { dismissedClipboardKeys.add(it) }
        }
        cancelPreviewFetch()
        _linkState.update {
            it.copy(
                rawInput = "",
                parsed = null,
                fromClipboard = false,
                unsupportedInputError = false,
                isLoadingPreview = false,
                preview = null,
                previewError = null,
                selectedMaxHeight = null,
                compatibleOverride = null,
                showQualitySheet = false
            )
        }
    }

    private fun applyParsedLink(parsed: ParsedLink, rawText: String, fromClipboard: Boolean) {
        cancelPreviewFetch()
        _linkState.update {
            it.copy(
                rawInput = rawText,
                parsed = parsed,
                fromClipboard = fromClipboard,
                unsupportedInputError = false,
                clipboardBanner = if (it.clipboardBanner?.canonicalKey == parsed.canonicalKey) null else it.clipboardBanner,
                isLoadingPreview = !parsed.isPurePlaylist && !parsed.isDirectImage,
                preview = null,
                previewError = null,
                selectedMaxHeight = null,
                compatibleOverride = null
            )
        }
        if (!parsed.isPurePlaylist && !parsed.isDirectImage) {
            fetchPreviewAsync(parsed)
        }
    }

    private fun fetchPreviewAsync(parsed: ParsedLink) {
        val procId = "preview_${System.currentTimeMillis()}"
        previewProcessId = procId
        previewJob = viewModelScope.launch {
            val useCookies = settingsRepo.current().useCookiesFile
            val cookiesPath = CookiesStore.activeFilePath(app, useCookies)
            val result = runCatching {
                YoutubeDlEngine.fetchVideoPreview(
                    context = app,
                    url = parsed.singleVideoUrl,
                    cookiesPath = cookiesPath,
                    processId = procId
                )
            }
            if (_linkState.value.parsed?.canonicalKey != parsed.canonicalKey) return@launch
            result.onSuccess { preview ->
                _linkState.update {
                    it.copy(
                        isLoadingPreview = false,
                        preview = preview,
                        previewError = null
                    )
                }
            }.onFailure { err ->
                val friendly = ErrorMapper.map(err.message, isTikTokPhoto = parsed.isTikTokPhoto)
                _linkState.update {
                    it.copy(
                        isLoadingPreview = false,
                        previewError = friendly.message
                    )
                }
            }
        }
    }

    private fun cancelPreviewFetch() {
        previewProcessId?.let { YoutubeDlEngine.cancelProcess(it) }
        previewProcessId = null
        previewJob?.cancel()
        previewJob = null
    }

    fun openQualitySheet() {
        _linkState.update { it.copy(showQualitySheet = true) }
    }

    fun closeQualitySheet() {
        _linkState.update { it.copy(showQualitySheet = false) }
    }

    fun selectVideoQuality(maxHeight: Int?, compatibleH264Override: Boolean?) {
        _linkState.update {
            it.copy(
                selectedMaxHeight = maxHeight,
                compatibleOverride = compatibleH264Override,
                showQualitySheet = false
            )
        }
    }

    fun onDownloadClicked(
        format: DownloadFormat,
        onEnqueued: (() -> Unit)? = null
    ) {
        val state = _linkState.value
        val parsed = state.parsed ?: return

        if ((parsed.isTikTokPhoto || state.preview?.isTikTokPhotoOnly == true) && format == DownloadFormat.MP4) {
            _snackbarMessages.tryEmit("Este link de TikTok es un carrusel de fotos. Descarga el audio en MP3.")
            return
        }

        if (parsed.isAudioOnly && format == DownloadFormat.MP4) {
            _snackbarMessages.tryEmit("${parsed.platform.displayName} es solo audio. Descárgalo en MP3.")
            return
        }

        if (state.preview?.isLive == true) {
            _snackbarMessages.tryEmit("Transmisión en vivo activa. Espera a que termine para descargarla.")
            return
        }

        if (parsed.isPurePlaylist) {
            openPlaylistSelection(
                parsed = parsed,
                format = format,
                maxHeight = state.selectedMaxHeight,
                compatibleOverride = state.compatibleOverride
            )
            return
        }

        if (parsed.hasDownloadablePlaylist) {
            _linkState.update {
                it.copy(
                    pendingPlaylistChoice = PendingPlaylistChoice(
                        parsed = parsed,
                        format = format,
                        maxHeight = state.selectedMaxHeight,
                        compatibleH264Override = state.compatibleOverride
                    )
                )
            }
            return
        }

        checkDuplicateAndEnqueueSingle(
            parsed = parsed,
            format = format,
            maxHeight = state.selectedMaxHeight,
            compatibleOverride = state.compatibleOverride,
            onEnqueued = onEnqueued
        )
    }

    fun onDownloadImageClicked(
        mode: ImageRequestMode,
        onEnqueued: (() -> Unit)? = null
    ) {
        val state = _linkState.value
        val parsed = state.parsed ?: return
        viewModelScope.launch {
            queueManager.enqueueSingle(
                parsed = parsed,
                format = DownloadFormat.IMAGE,
                preview = state.preview?.takeIf { state.parsed.canonicalKey == parsed.canonicalKey },
                imageMode = mode
            )
            dismissedClipboardKeys.add(parsed.canonicalKey)
            clearInput(markDismissed = true)
            val msg = if (mode == ImageRequestMode.POST_PHOTOS) {
                "Descargando fotos HD en Pictures/ClipVault…"
            } else {
                "Descargando portada HD en Pictures/ClipVault…"
            }
            _snackbarMessages.tryEmit(msg)
            onEnqueued?.invoke()
        }
    }

    // YouTube integrated search (ytsearch:)
    fun onSearchQueryChanged(query: String) {
        _searchState.update { it.copy(query = query, errorMessage = null) }
    }

    fun submitSearch(rawQuery: String = _searchState.value.query, limit: Int = 12) {
        val q = rawQuery.trim()
        if (q.isEmpty()) return
        searchProcessId?.let { YoutubeDlEngine.cancelProcess(it) }
        searchJob?.cancel()

        val procId = "search_${System.currentTimeMillis()}"
        searchProcessId = procId
        val keepExisting = limit > 12 && _searchState.value.query.trim().equals(q, ignoreCase = true)
        _searchState.update {
            it.copy(
                query = q,
                isLoading = true,
                limit = limit,
                results = if (keepExisting) it.results else emptyList(),
                errorMessage = null
            )
        }
        viewModelScope.launch {
            settingsRepo.addRecentSearch(q)
        }
        searchJob = viewModelScope.launch {
            val res = runCatching {
                YoutubeDlEngine.searchYouTube(app, query = q, limit = limit, processId = procId)
            }
            res.onSuccess { items ->
                _searchState.update {
                    it.copy(
                        isLoading = false,
                        results = items,
                        hasSearched = true,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                if (err is CancellationException) return@onFailure
                val friendly = ErrorMapper.map(err.message)
                _searchState.update {
                    it.copy(
                        isLoading = false,
                        hasSearched = true,
                        errorMessage = friendly.message
                    )
                }
            }
        }
    }

    fun loadMoreSearchResults() {
        val state = _searchState.value
        if (state.isLoading || state.query.isBlank()) return
        val nextLimit = (state.limit + 12).coerceAtMost(24)
        submitSearch(state.query, limit = nextLimit)
    }

    fun clearSearch() {
        searchProcessId?.let { YoutubeDlEngine.cancelProcess(it) }
        searchProcessId = null
        searchJob?.cancel()
        searchJob = null
        _searchState.value = SearchUiState()
    }

    fun removeRecentSearch(term: String) {
        viewModelScope.launch { settingsRepo.removeRecentSearch(term) }
    }

    fun clearRecentSearches() {
        viewModelScope.launch { settingsRepo.clearRecentSearches() }
    }

    fun enqueueFromSearch(
        item: SearchResultItem,
        format: DownloadFormat,
        imageMode: ImageRequestMode = ImageRequestMode.COVER_HD
    ) {
        val parsed = ParsedLink(
            rawUrl = item.url,
            platform = Platform.YOUTUBE,
            videoId = item.id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            singleVideoUrl = item.url,
            playlistUrl = null,
            canonicalKey = "yt:${item.id}"
        )
        val preview = MediaPreview(
            url = item.url,
            sourceId = item.id,
            title = item.title,
            author = item.channel,
            durationSec = item.durationSec,
            thumbnailUrl = item.thumbnailUrl,
            isLive = false,
            isTikTokPhotoOnly = false,
            videoOptions = emptyList()
        )
        viewModelScope.launch {
            if (format != DownloadFormat.IMAGE) {
                val existing = queueManager.findDuplicate(parsed.canonicalKey, format)
                val stillValid = existing != null && (
                    existing.statusEnum.isActive ||
                        withContext(Dispatchers.IO) {
                            MediaStoreExporter.exists(app, existing.contentUri, existing.legacyFilePath)
                        }
                    )
                if (existing != null && stillValid) {
                    _linkState.update {
                        it.copy(
                            pendingDuplicate = PendingDuplicate(
                                parsed = parsed,
                                format = format,
                                existing = existing,
                                maxHeight = null,
                                compatibleH264Override = null
                            )
                        )
                    }
                    return@launch
                }
            }
            queueManager.enqueueSingle(
                parsed = parsed,
                format = format,
                preview = preview,
                imageMode = imageMode
            )
            val label = when (format) {
                DownloadFormat.MP4 -> "MP4"
                DownloadFormat.MP3 -> "MP3"
                DownloadFormat.IMAGE -> "Portada HD"
            }
            _snackbarMessages.tryEmit("$label encolado: ${item.title}")
        }
    }

    fun loadSearchItemInDownloader(item: SearchResultItem) {
        onInputChanged(item.url, fromClipboard = false)
    }

    // Optional local cookies.txt (Instagram / yt-dlp --cookies)
    fun setUseCookiesFile(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setUseCookiesFile(enabled) }
    }

    fun importCookiesFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { CookiesStore.importFromUri(app, uri) }
            }
            res.onSuccess { info ->
                _cookiesInfo.value = info
                settingsRepo.setUseCookiesFile(true)
                _snackbarMessages.tryEmit("cookies.txt importado (${info.lineCount} entradas, solo en tu celular).")
            }.onFailure { err ->
                _snackbarMessages.tryEmit(err.message ?: "No se pudo importar cookies.txt.")
            }
        }
    }

    fun deleteCookiesFile() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { CookiesStore.delete(app) }
            _cookiesInfo.value = CookiesInfo(exists = false)
            settingsRepo.setUseCookiesFile(false)
            _snackbarMessages.tryEmit("Archivo cookies.txt eliminado.")
        }
    }

    fun openPlaylistExplicitly(format: DownloadFormat = DownloadFormat.MP4) {
        val state = _linkState.value
        val parsed = state.parsed ?: return
        if (!parsed.hasDownloadablePlaylist) return
        openPlaylistSelection(
            parsed = parsed,
            format = format,
            maxHeight = state.selectedMaxHeight,
            compatibleOverride = state.compatibleOverride
        )
    }

    fun dismissPlaylistChoice() {
        _linkState.update { it.copy(pendingPlaylistChoice = null) }
    }

    fun chooseSingleFromPlaylist(onEnqueued: (() -> Unit)? = null) {
        val choice = _linkState.value.pendingPlaylistChoice ?: return
        _linkState.update { it.copy(pendingPlaylistChoice = null) }
        checkDuplicateAndEnqueueSingle(
            parsed = choice.parsed,
            format = choice.format,
            maxHeight = choice.maxHeight,
            compatibleOverride = choice.compatibleH264Override,
            onEnqueued = onEnqueued
        )
    }

    fun chooseWholePlaylist() {
        val choice = _linkState.value.pendingPlaylistChoice ?: return
        _linkState.update { it.copy(pendingPlaylistChoice = null) }
        openPlaylistSelection(
            parsed = choice.parsed,
            format = choice.format,
            maxHeight = choice.maxHeight,
            compatibleOverride = choice.compatibleH264Override
        )
    }

    private fun openPlaylistSelection(
        parsed: ParsedLink,
        format: DownloadFormat,
        maxHeight: Int?,
        compatibleOverride: Boolean?
    ) {
        val playlistUrl = parsed.playlistUrl ?: return
        playlistProcessId?.let { YoutubeDlEngine.cancelProcess(it) }
        playlistJob?.cancel()

        _linkState.update {
            it.copy(
                playlistSheet = PlaylistSheetState(
                    format = format,
                    maxHeight = maxHeight,
                    compatibleH264Override = compatibleOverride,
                    isLoading = true
                )
            )
        }

        val procId = "pl_${System.currentTimeMillis()}"
        playlistProcessId = procId
        playlistJob = viewModelScope.launch {
            val result = runCatching {
                YoutubeDlEngine.fetchPlaylistPreview(app, playlistUrl, parsed.playlistId, processId = procId)
            }
            result.onSuccess { preview ->
                _linkState.update { state ->
                    state.copy(
                        playlistSheet = state.playlistSheet?.copy(
                            isLoading = false,
                            preview = preview,
                            selectedIds = preview.entries.map { it.id }.toSet(),
                            errorMessage = if (preview.entries.isEmpty()) "No se encontraron videos públicos en esta playlist." else null
                        )
                    )
                }
            }.onFailure { err ->
                val friendly = ErrorMapper.map(err.message)
                _linkState.update { state ->
                    state.copy(
                        playlistSheet = state.playlistSheet?.copy(
                            isLoading = false,
                            errorMessage = friendly.message
                        )
                    )
                }
            }
        }
    }

    fun setPlaylistFormat(format: DownloadFormat) {
        _linkState.update { state ->
            state.copy(playlistSheet = state.playlistSheet?.copy(format = format))
        }
    }

    fun togglePlaylistEntry(id: String) {
        _linkState.update { state ->
            val sheet = state.playlistSheet ?: return@update state
            val next = if (id in sheet.selectedIds) sheet.selectedIds - id else sheet.selectedIds + id
            state.copy(playlistSheet = sheet.copy(selectedIds = next))
        }
    }

    fun selectAllPlaylistEntries(selectAll: Boolean) {
        _linkState.update { state ->
            val sheet = state.playlistSheet ?: return@update state
            val allIds = if (selectAll) sheet.preview?.entries?.map { it.id }?.toSet().orEmpty() else emptySet()
            state.copy(playlistSheet = sheet.copy(selectedIds = allIds))
        }
    }

    fun dismissPlaylistSheet() {
        playlistProcessId?.let { YoutubeDlEngine.cancelProcess(it) }
        playlistProcessId = null
        playlistJob?.cancel()
        playlistJob = null
        _linkState.update { it.copy(playlistSheet = null) }
    }

    fun confirmPlaylistDownload(onEnqueued: (() -> Unit)? = null) {
        val sheet = _linkState.value.playlistSheet ?: return
        val preview = sheet.preview ?: return
        val chosen = preview.entries.filter { it.id in sheet.selectedIds }
        if (chosen.isEmpty()) {
            _snackbarMessages.tryEmit("Selecciona al menos un video.")
            return
        }
        viewModelScope.launch {
            val count = queueManager.enqueuePlaylist(
                playlistTitle = preview.title,
                entries = chosen,
                format = sheet.format,
                maxHeight = sheet.maxHeight,
                compatibleH264Override = sheet.compatibleH264Override
            )
            _linkState.value.parsed?.canonicalKey?.let { dismissedClipboardKeys.add(it) }
            _linkState.update { it.copy(playlistSheet = null) }
            clearInput(markDismissed = true)
            _snackbarMessages.tryEmit("$count videos añadidos a la cola (${sheet.format.label}).")
            onEnqueued?.invoke()
        }
    }

    private fun checkDuplicateAndEnqueueSingle(
        parsed: ParsedLink,
        format: DownloadFormat,
        maxHeight: Int?,
        compatibleOverride: Boolean?,
        onEnqueued: (() -> Unit)?
    ) {
        viewModelScope.launch {
            val existing = queueManager.findDuplicate(parsed.canonicalKey, format)
            if (existing != null) {
                val stillValid = existing.statusEnum.isActive ||
                    withContext(Dispatchers.IO) {
                        MediaStoreExporter.exists(app, existing.contentUri, existing.legacyFilePath)
                    }
                if (stillValid) {
                    _linkState.update {
                        it.copy(
                            pendingDuplicate = PendingDuplicate(
                                parsed = parsed,
                                format = format,
                                existing = existing,
                                maxHeight = maxHeight,
                                compatibleH264Override = compatibleOverride
                            )
                        )
                    }
                    return@launch
                }
            }
            enqueueSingleInternal(parsed, format, maxHeight, compatibleOverride, onEnqueued)
        }
    }

    fun dismissDuplicateDialog() {
        _linkState.update { it.copy(pendingDuplicate = null) }
    }

    fun confirmDuplicateRedownload(onEnqueued: (() -> Unit)? = null) {
        val dup = _linkState.value.pendingDuplicate ?: return
        _linkState.update { it.copy(pendingDuplicate = null) }
        viewModelScope.launch {
            enqueueSingleInternal(
                parsed = dup.parsed,
                format = dup.format,
                maxHeight = dup.maxHeight,
                compatibleOverride = dup.compatibleH264Override,
                onEnqueued = onEnqueued
            )
        }
    }

    private suspend fun enqueueSingleInternal(
        parsed: ParsedLink,
        format: DownloadFormat,
        maxHeight: Int?,
        compatibleOverride: Boolean?,
        onEnqueued: (() -> Unit)?
    ) {
        val preview = _linkState.value.preview?.takeIf {
            _linkState.value.parsed?.canonicalKey == parsed.canonicalKey
        }
        queueManager.enqueueSingle(
            parsed = parsed,
            format = format,
            preview = preview,
            maxHeight = maxHeight,
            compatibleH264Override = compatibleOverride
        )
        dismissedClipboardKeys.add(parsed.canonicalKey)
        clearInput(markDismissed = true)
        _snackbarMessages.tryEmit("Descarga ${format.label} añadida a la cola.")
        onEnqueued?.invoke()
    }

    // Queue actions
    fun cancelDownload(id: Long) = queueManager.cancel(id)
    fun cancelAllDownloads() = queueManager.cancelAll()
    fun retryDownload(id: Long) = queueManager.retry(id)
    fun updateEngineAndRetry(id: Long) = queueManager.updateEngineAndRetry(id)
    fun dismissFailed(id: Long) = queueManager.dismissFailed(id)
    fun clearFailed() = queueManager.clearFailed()

    // History actions
    fun setHistoryQuery(query: String) {
        _historyQuery.value = query
    }

    fun setHistoryFilter(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    fun requestDeleteHistoryItem(entity: DownloadEntity) {
        _deleteTarget.value = entity
    }

    fun cancelDeleteHistoryItem() {
        _deleteTarget.value = null
    }

    fun confirmDeleteHistoryItem(alsoDeleteFile: Boolean) {
        val target = _deleteTarget.value ?: return
        _deleteTarget.value = null
        viewModelScope.launch {
            if (alsoDeleteFile) {
                val deleted = withContext(Dispatchers.IO) {
                    MediaStoreExporter.deleteFile(app, target.contentUri, target.legacyFilePath)
                }
                dao.deleteById(target.id)
                _snackbarMessages.tryEmit(
                    if (deleted) "Archivo y registro eliminados."
                    else "Registro eliminado (el archivo ya no existía)."
                )
            } else {
                dao.deleteById(target.id)
                _snackbarMessages.tryEmit("Quitado del historial.")
            }
        }
    }

    fun clearCompletedHistoryOnly() {
        viewModelScope.launch {
            dao.clearCompletedHistory()
            _snackbarMessages.tryEmit("Historial limpiado (los archivos siguen en tu celular).")
        }
    }

    // Settings actions
    fun setCompatibleH264(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setCompatibleH264(enabled) }
    }

    fun setTiktokNoWatermark(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setTiktokNoWatermark(enabled) }
    }

    fun setAudioQualityMode(mode: AudioQualityMode) {
        viewModelScope.launch { settingsRepo.setAudioQualityMode(mode) }
    }

    fun setSquareMp3Cover(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSquareMp3Cover(enabled) }
    }

    fun setFilenameTemplate(template: FilenameTemplate) {
        viewModelScope.launch { settingsRepo.setFilenameTemplate(template) }
    }

    fun setQuickShareMode(mode: QuickShareMode) {
        viewModelScope.launch { settingsRepo.setQuickShareMode(mode) }
    }

    fun setAutoDetectExtraPlatforms(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoDetectExtraPlatforms(enabled) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setWifiOnly(enabled) }
    }

    fun setMaxConcurrent(count: Int) {
        viewModelScope.launch { settingsRepo.setMaxConcurrent(count) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    }

    fun setUpdateChannel(channel: UpdateChannelPref) {
        viewModelScope.launch { settingsRepo.setUpdateChannel(channel) }
    }

    fun setAutoUpdateEngine(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoUpdateEngine(enabled) }
    }

    fun updateEngineNow() {
        if (_engineState.value.isUpdating) return
        viewModelScope.launch {
            _engineState.update { it.copy(isUpdating = true, statusMessage = "Buscando actualización…") }
            val channel = settings.value.updateChannel
            val result = runCatching {
                YoutubeDlEngine.updateEngine(app, channel)
            }
            result.onSuccess { res ->
                settingsRepo.recordEngineCheck(System.currentTimeMillis(), res.version)
                val msg = if (res.updated) {
                    "Actualizado a ${res.version} (${channel.label})."
                } else {
                    "Ya estás al día (${res.version})."
                }
                _engineState.update {
                    it.copy(isUpdating = false, statusMessage = msg, currentVersion = res.version)
                }
                _snackbarMessages.tryEmit(msg)
            }.onFailure { err ->
                val root = generateSequence(err) { it.cause }.last()
                val detail = listOfNotNull(
                    root::class.java.simpleName.takeIf { it.isNotBlank() },
                    (root.message ?: err.message)?.takeIf { it.isNotBlank() }?.take(140)
                ).joinToString(": ").ifBlank { "sin conexión" }
                val msg = "No se pudo actualizar: $detail"
                _engineState.update { it.copy(isUpdating = false, statusMessage = msg) }
                _snackbarMessages.tryEmit(msg)
            }
        }
    }

    fun setAutoCheckAppUpdates(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoCheckAppUpdates(enabled) }
    }

    private suspend fun maybeAutoCheckAppUpdate() {
        val current = settingsRepo.current()
        if (!current.autoCheckAppUpdates) return
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L
        if (now - current.lastAppUpdateCheckMs < dayMs) return
        runCatching {
            val release = AppUpdateManager.checkForUpdate(BuildConfig.VERSION_NAME)
            settingsRepo.recordAppUpdateCheck(now)
            if (release != null && !release.tagName.equals(current.skippedAppVersion, ignoreCase = true)) {
                val cached = AppUpdateManager.findCachedApk(app, release)
                _appUpdateState.update {
                    it.copy(
                        availableRelease = release,
                        bannerDismissed = false,
                        downloadedApkPath = cached?.absolutePath,
                        downloadPercent = if (cached != null) 100f else 0f
                    )
                }
            }
        }
    }

    fun checkForAppUpdateNow() {
        if (_appUpdateState.value.isChecking) return
        viewModelScope.launch {
            _appUpdateState.update {
                it.copy(
                    isChecking = true,
                    statusMessage = "Buscando nueva versión en GitHub…",
                    errorMessage = null
                )
            }
            val result = runCatching {
                AppUpdateManager.checkForUpdate(BuildConfig.VERSION_NAME)
            }
            result.onSuccess { release ->
                settingsRepo.recordAppUpdateCheck(System.currentTimeMillis())
                if (release != null) {
                    val cached = AppUpdateManager.findCachedApk(app, release)
                    _appUpdateState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = release,
                            bannerDismissed = false,
                            showDialog = true,
                            downloadedApkPath = cached?.absolutePath,
                            downloadPercent = if (cached != null) 100f else 0f,
                            statusMessage = "Disponible: ${release.versionDisplay}",
                            errorMessage = null
                        )
                    }
                } else {
                    val msg = "Ya tienes la última versión (v${BuildConfig.VERSION_NAME})."
                    _appUpdateState.update {
                        it.copy(
                            isChecking = false,
                            availableRelease = null,
                            showDialog = false,
                            statusMessage = msg,
                            errorMessage = null
                        )
                    }
                    _snackbarMessages.tryEmit(msg)
                }
            }.onFailure { err ->
                val detail = err.message?.take(120)?.takeIf { it.isNotBlank() } ?: "sin conexión"
                val msg = "No se pudo revisar GitHub: $detail"
                _appUpdateState.update {
                    it.copy(isChecking = false, statusMessage = msg)
                }
                _snackbarMessages.tryEmit(msg)
            }
        }
    }

    fun openAppUpdateDialog() {
        val state = _appUpdateState.value
        if (state.availableRelease == null) return
        val hasPerm = AppUpdateManager.canRequestPackageInstalls(app)
        _appUpdateState.update {
            it.copy(
                showDialog = true,
                errorMessage = null,
                needsInstallPermission = it.needsInstallPermission && !hasPerm
            )
        }
    }

    fun closeAppUpdateDialog() {
        _appUpdateState.update { it.copy(showDialog = false) }
    }

    fun dismissAppUpdateBanner() {
        _appUpdateState.update { it.copy(bannerDismissed = true) }
    }

    fun skipAvailableAppUpdate() {
        val tag = _appUpdateState.value.availableRelease?.tagName ?: return
        cancelAppUpdateDownload()
        viewModelScope.launch {
            settingsRepo.setSkippedAppVersion(tag)
            _appUpdateState.update {
                it.copy(showDialog = false, bannerDismissed = true)
            }
            _snackbarMessages.tryEmit("Versión $tag omitida. Puedes instalarla desde Ajustes.")
        }
    }

    fun startAppUpdateDownloadAndInstall(onReadyToInstall: (File) -> Unit) {
        val release = _appUpdateState.value.availableRelease ?: return
        if (_appUpdateState.value.isDownloading) return

        val existingPath = _appUpdateState.value.downloadedApkPath
        if (!existingPath.isNullOrBlank()) {
            val file = File(existingPath)
            if (file.isFile && (release.apkSizeBytes <= 0L || file.length() == release.apkSizeBytes)) {
                onReadyToInstall(file)
                return
            }
        }

        appUpdateDownloadJob = viewModelScope.launch {
            _appUpdateState.update {
                it.copy(
                    isDownloading = true,
                    downloadPercent = 0f,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes,
                    errorMessage = null,
                    needsInstallPermission = false
                )
            }
            try {
                val apkFile = AppUpdateManager.downloadApk(app, release) { progress ->
                    _appUpdateState.update {
                        it.copy(
                            downloadPercent = progress.percent,
                            downloadedBytes = progress.downloadedBytes,
                            totalBytes = progress.totalBytes
                        )
                    }
                }
                _appUpdateState.update {
                    it.copy(
                        isDownloading = false,
                        downloadPercent = 100f,
                        downloadedApkPath = apkFile.absolutePath,
                        errorMessage = null
                    )
                }
                onReadyToInstall(apkFile)
            } catch (_: CancellationException) {
                _appUpdateState.update {
                    it.copy(
                        isDownloading = false,
                        downloadPercent = 0f,
                        downloadedBytes = 0L
                    )
                }
            } catch (t: Throwable) {
                val msg = t.message?.take(160)?.takeIf { it.isNotBlank() } ?: "Error al descargar el APK."
                _appUpdateState.update {
                    it.copy(isDownloading = false, errorMessage = msg)
                }
            }
        }
    }

    fun cancelAppUpdateDownload() {
        appUpdateDownloadJob?.cancel()
        appUpdateDownloadJob = null
        _appUpdateState.update {
            it.copy(isDownloading = false, downloadPercent = 0f, downloadedBytes = 0L)
        }
    }

    fun setNeedsInstallPermission(needs: Boolean) {
        _appUpdateState.update { it.copy(needsInstallPermission = needs) }
    }

    fun refreshInstallPermissionState() {
        if (_appUpdateState.value.needsInstallPermission && AppUpdateManager.canRequestPackageInstalls(app)) {
            _appUpdateState.update { it.copy(needsInstallPermission = false) }
        }
    }

    override fun onCleared() {
        cancelPreviewFetch()
        cancelAppUpdateDownload()
        searchProcessId?.let { YoutubeDlEngine.cancelProcess(it) }
        searchJob?.cancel()
        playlistProcessId?.let { YoutubeDlEngine.cancelProcess(it) }
        playlistJob?.cancel()
        super.onCleared()
    }
}
