package com.clipvault.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.ImageRequestMode
import com.clipvault.app.engine.AppUpdateManager
import com.clipvault.app.ui.components.AppUpdateDialog
import com.clipvault.app.ui.components.DeleteHistoryDialog
import com.clipvault.app.ui.components.DuplicateWarningDialog
import com.clipvault.app.ui.components.PlaylistChoiceDialog
import com.clipvault.app.ui.components.PlaylistSelectionSheet
import com.clipvault.app.ui.components.QualityPickerSheet
import com.clipvault.app.ui.screens.DownloadScreen
import com.clipvault.app.ui.screens.HistoryScreen
import com.clipvault.app.ui.screens.SearchScreen
import com.clipvault.app.ui.screens.SettingsScreen
import com.clipvault.app.ui.theme.ClipVaultTheme

private enum class MainTab(val label: String, val icon: ImageVector) {
    DOWNLOAD("Descargar", Icons.Rounded.Download),
    SEARCH("Buscar", Icons.Rounded.Search),
    HISTORY("Historial", Icons.Rounded.History),
    SETTINGS("Ajustes", Icons.Rounded.Settings)
}

@Composable
fun ClipVaultRoot(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val linkState by viewModel.linkState.collectAsStateWithLifecycle()
    val queueItems by viewModel.queueItems.collectAsStateWithLifecycle()
    val filteredHistory by viewModel.filteredHistory.collectAsStateWithLifecycle()
    val allHistory by viewModel.allHistory.collectAsStateWithLifecycle()
    val historyQuery by viewModel.historyQuery.collectAsStateWithLifecycle()
    val historyFilter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val deleteTarget by viewModel.deleteTarget.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val cookiesInfo by viewModel.cookiesInfo.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val cookiesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importCookiesFromUri(uri)
    }

    var currentTab by rememberSaveable { mutableStateOf(MainTab.DOWNLOAD) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
        }
    }

    val activeQueueCount = queueItems.count { it.statusEnum.isActive }

    ClipVaultTheme(themeMode = settings.themeMode) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    MainTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = {
                                if (tab == MainTab.DOWNLOAD && activeQueueCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text(activeQueueCount.coerceAtMost(99).toString())
                                            }
                                        }
                                    ) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            when (currentTab) {
                MainTab.DOWNLOAD -> DownloadScreen(
                    linkState = linkState,
                    appUpdateState = appUpdateState,
                    settings = settings,
                    queueItems = queueItems,
                    onOpenAppUpdate = { viewModel.openAppUpdateDialog() },
                    onDismissAppUpdateBanner = { viewModel.dismissAppUpdateBanner() },
                    onInputChange = { viewModel.onInputChanged(it) },
                    onPasteClick = { viewModel.pasteFromClipboard() },
                    onClearInput = { viewModel.clearInput(markDismissed = true) },
                    onAcceptClipboardBanner = { viewModel.acceptClipboardBanner() },
                    onDismissClipboardBanner = { viewModel.dismissClipboardBanner() },
                    onDownloadMp4 = { viewModel.onDownloadClicked(DownloadFormat.MP4) },
                    onDownloadMp3 = { viewModel.onDownloadClicked(DownloadFormat.MP3) },
                    onDownloadCoverHd = { viewModel.onDownloadImageClicked(ImageRequestMode.COVER_HD) },
                    onDownloadPostPhotos = { viewModel.onDownloadImageClicked(ImageRequestMode.POST_PHOTOS) },
                    onSearchInYouTube = { query ->
                        viewModel.clearInput(markDismissed = false)
                        viewModel.onSearchQueryChanged(query)
                        viewModel.submitSearch(query)
                        currentTab = MainTab.SEARCH
                    },
                    onOpenQualitySheet = { viewModel.openQualitySheet() },
                    onOpenPlaylist = { viewModel.openPlaylistExplicitly(DownloadFormat.MP4) },
                    onToggleTiktokNoWatermark = { viewModel.setTiktokNoWatermark(it) },
                    onCancelDownload = { viewModel.cancelDownload(it) },
                    onCancelAll = { viewModel.cancelAllDownloads() },
                    onRetryDownload = { viewModel.retryDownload(it) },
                    onUpdateEngineAndRetry = { viewModel.updateEngineAndRetry(it) },
                    onDismissFailed = { viewModel.dismissFailed(it) },
                    onClearFailed = { viewModel.clearFailed() },
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.SEARCH -> SearchScreen(
                    state = searchState,
                    recentSearches = settings.recentSearches,
                    onQueryChange = { viewModel.onSearchQueryChanged(it) },
                    onSubmitSearch = { viewModel.submitSearch(it) },
                    onLoadMore = { viewModel.loadMoreSearchResults() },
                    onClearSearch = { viewModel.clearSearch() },
                    onRemoveRecent = { viewModel.removeRecentSearch(it) },
                    onClearRecents = { viewModel.clearRecentSearches() },
                    onDownloadMp4 = { viewModel.enqueueFromSearch(it, DownloadFormat.MP4) },
                    onDownloadMp3 = { viewModel.enqueueFromSearch(it, DownloadFormat.MP3) },
                    onDownloadCover = { viewModel.enqueueFromSearch(it, DownloadFormat.IMAGE, ImageRequestMode.COVER_HD) },
                    onLoadInDownloader = { item ->
                        viewModel.loadSearchItemInDownloader(item)
                        currentTab = MainTab.DOWNLOAD
                    },
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.HISTORY -> HistoryScreen(
                    items = filteredHistory,
                    totalCount = allHistory.size,
                    query = historyQuery,
                    filter = historyFilter,
                    onQueryChange = { viewModel.setHistoryQuery(it) },
                    onFilterChange = { viewModel.setHistoryFilter(it) },
                    onDeleteRequest = { viewModel.requestDeleteHistoryItem(it) },
                    onClearHistoryOnly = { viewModel.clearCompletedHistoryOnly() },
                    modifier = Modifier.padding(innerPadding)
                )

                MainTab.SETTINGS -> SettingsScreen(
                    settings = settings,
                    engineState = engineState,
                    appUpdateState = appUpdateState,
                    cookiesInfo = cookiesInfo,
                    onCompatibleH264Change = { viewModel.setCompatibleH264(it) },
                    onTiktokNoWatermarkChange = { viewModel.setTiktokNoWatermark(it) },
                    onAudioModeChange = { viewModel.setAudioQualityMode(it) },
                    onSquareMp3CoverChange = { viewModel.setSquareMp3Cover(it) },
                    onFilenameTemplateChange = { viewModel.setFilenameTemplate(it) },
                    onQuickShareModeChange = { viewModel.setQuickShareMode(it) },
                    onAutoDetectExtraChange = { viewModel.setAutoDetectExtraPlatforms(it) },
                    onWifiOnlyChange = { viewModel.setWifiOnly(it) },
                    onMaxConcurrentChange = { viewModel.setMaxConcurrent(it) },
                    onThemeModeChange = { viewModel.setThemeMode(it) },
                    onUpdateChannelChange = { viewModel.setUpdateChannel(it) },
                    onAutoUpdateChange = { viewModel.setAutoUpdateEngine(it) },
                    onUpdateEngineNow = { viewModel.updateEngineNow() },
                    onAutoCheckAppUpdatesChange = { viewModel.setAutoCheckAppUpdates(it) },
                    onCheckAppUpdateNow = {
                        if (appUpdateState.availableRelease != null) {
                            viewModel.openAppUpdateDialog()
                        } else {
                            viewModel.checkForAppUpdateNow()
                        }
                    },
                    onUseCookiesChange = { viewModel.setUseCookiesFile(it) },
                    onImportCookiesClick = { cookiesPicker.launch(arrayOf("text/plain", "*/*")) },
                    onDeleteCookiesClick = { viewModel.deleteCookiesFile() },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }

        // Modals & bottom sheets
        if (linkState.showQualitySheet) {
            QualityPickerSheet(
                options = linkState.preview?.videoOptions.orEmpty(),
                isLoadingPreview = linkState.isLoadingPreview,
                selectedMaxHeight = linkState.selectedMaxHeight,
                defaultCompatibleH264 = settings.compatibleH264,
                currentCompatibleOverride = linkState.compatibleOverride,
                onSelect = { h, compat -> viewModel.selectVideoQuality(h, compat) },
                onDismiss = { viewModel.closeQualitySheet() }
            )
        }

        linkState.pendingPlaylistChoice?.let { choice ->
            PlaylistChoiceDialog(
                choice = choice,
                onSingleOnly = { viewModel.chooseSingleFromPlaylist() },
                onWholePlaylist = { viewModel.chooseWholePlaylist() },
                onDismiss = { viewModel.dismissPlaylistChoice() }
            )
        }

        linkState.playlistSheet?.let { sheet ->
            PlaylistSelectionSheet(
                state = sheet,
                onFormatChange = { viewModel.setPlaylistFormat(it) },
                onToggleEntry = { viewModel.togglePlaylistEntry(it) },
                onSelectAll = { viewModel.selectAllPlaylistEntries(it) },
                onConfirm = { viewModel.confirmPlaylistDownload() },
                onDismiss = { viewModel.dismissPlaylistSheet() }
            )
        }

        linkState.pendingDuplicate?.let { dup ->
            DuplicateWarningDialog(
                duplicate = dup,
                onRedownload = { viewModel.confirmDuplicateRedownload() },
                onDismiss = { viewModel.dismissDuplicateDialog() }
            )
        }

        deleteTarget?.let { target ->
            DeleteHistoryDialog(
                entity = target,
                onDeleteHistoryOnly = { viewModel.confirmDeleteHistoryItem(alsoDeleteFile = false) },
                onDeleteWithFile = { viewModel.confirmDeleteHistoryItem(alsoDeleteFile = true) },
                onDismiss = { viewModel.cancelDeleteHistoryItem() }
            )
        }

        if (appUpdateState.showDialog && appUpdateState.availableRelease != null) {
            AppUpdateDialog(
                state = appUpdateState,
                onDownloadOrInstall = {
                    viewModel.startAppUpdateDownloadAndInstall { apkFile ->
                        if (AppUpdateManager.canRequestPackageInstalls(context)) {
                            viewModel.setNeedsInstallPermission(false)
                            runCatching {
                                context.startActivity(AppUpdateManager.buildInstallApkIntent(context, apkFile))
                            }.onFailure {
                                Toast.makeText(
                                    context,
                                    "No se pudo abrir el instalador del sistema.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } else {
                            viewModel.setNeedsInstallPermission(true)
                            runCatching {
                                context.startActivity(AppUpdateManager.buildUnknownSourcesSettingsIntent(context))
                            }
                        }
                    }
                },
                onCancelDownload = { viewModel.cancelAppUpdateDownload() },
                onOpenInstallSettings = {
                    runCatching {
                        context.startActivity(AppUpdateManager.buildUnknownSourcesSettingsIntent(context))
                    }
                },
                onOpenGitHub = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onSkipVersion = { viewModel.skipAvailableAppUpdate() },
                onDismiss = { viewModel.closeAppUpdateDialog() }
            )
        }
    }
}
