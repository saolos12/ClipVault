package com.clipvault.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.ImageRequestMode
import com.clipvault.app.ui.MainViewModel
import com.clipvault.app.ui.components.DuplicateWarningDialog
import com.clipvault.app.ui.components.HybridLinkCard
import com.clipvault.app.ui.components.PlaylistChoiceDialog
import com.clipvault.app.ui.components.PlaylistSelectionSheet
import com.clipvault.app.ui.components.QualityPickerSheet
import com.clipvault.app.ui.theme.ClipVaultTheme

class ShareReceiverActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var pendingClipboardRead = false
    private var showSheetState by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        processIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val linkState by viewModel.linkState.collectAsStateWithLifecycle()

            ClipVaultTheme(themeMode = settings.themeMode) {
                if (showSheetState && linkState.parsed != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { finish() }
                            ),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { /* consume click inside sheet */ }
                                ),
                            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                            color = MaterialTheme.colorScheme.background,
                            tonalElevation = 6.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "ClipVault",
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.padding(start = 4.dp)
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                startActivity(
                                                    Intent(this@ShareReceiverActivity, MainActivity::class.java).apply {
                                                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                                    }
                                                )
                                                finish()
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                contentDescription = "Abrir ClipVault",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(2.dp))
                                        IconButton(onClick = { finish() }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Cerrar"
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(6.dp))

                                HybridLinkCard(
                                    linkState = linkState,
                                    settings = settings,
                                    compactThumbnail = true,
                                    showDismissButton = false,
                                    onDismiss = { finish() },
                                    onDownloadMp4 = {
                                        viewModel.onDownloadClicked(DownloadFormat.MP4) {
                                            notifyAndClose("Descargando MP4 en segundo plano…")
                                        }
                                    },
                                    onDownloadMp3 = {
                                        viewModel.onDownloadClicked(DownloadFormat.MP3) {
                                            notifyAndClose("Descargando MP3 en segundo plano…")
                                        }
                                    },
                                    onDownloadCoverHd = {
                                        viewModel.onDownloadImageClicked(ImageRequestMode.COVER_HD) {
                                            notifyAndClose("Guardando portada HD…")
                                        }
                                    },
                                    onDownloadPostPhotos = {
                                        viewModel.onDownloadImageClicked(ImageRequestMode.POST_PHOTOS) {
                                            notifyAndClose("Guardando fotos HD…")
                                        }
                                    },
                                    onOpenQualitySheet = { viewModel.openQualitySheet() },
                                    onOpenPlaylist = { viewModel.openPlaylistExplicitly(DownloadFormat.MP4) },
                                    onToggleTiktokNoWatermark = { viewModel.setTiktokNoWatermark(it) }
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }
                }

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
                        onSingleOnly = {
                            viewModel.chooseSingleFromPlaylist {
                                notifyAndClose("Descargando ${choice.format.label} en segundo plano…")
                            }
                        },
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
                        onConfirm = {
                            viewModel.confirmPlaylistDownload {
                                notifyAndClose("Playlist añadida a ClipVault.")
                            }
                        },
                        onDismiss = { viewModel.dismissPlaylistSheet() }
                    )
                }

                linkState.pendingDuplicate?.let { dup ->
                    DuplicateWarningDialog(
                        duplicate = dup,
                        onRedownload = {
                            viewModel.confirmDuplicateRedownload {
                                notifyAndClose("Descargando ${dup.format.label} otra vez…")
                            }
                        },
                        onDismiss = { viewModel.dismissDuplicateDialog() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        processIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android 10+ requires window focus before reading the clipboard.
        if (hasFocus && pendingClipboardRead) {
            pendingClipboardRead = false
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clipText = runCatching {
                if (cm?.hasPrimaryClip() == true) {
                    cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
                } else {
                    null
                }
            }.getOrNull()
            dispatchExternalText(
                rawText = clipText,
                fromClipboard = true,
                emptyMessage = "No hay un link compatible en tu portapapeles."
            )
        }
    }

    private fun processIntent(intent: Intent?) {
        showSheetState = false
        when (intent?.action) {
            ACTION_QUICK_CLIPBOARD -> {
                pendingClipboardRead = true
            }
            Intent.ACTION_SEND -> {
                pendingClipboardRead = false
                val sharedText = extractSharedText(intent)
                dispatchExternalText(
                    rawText = sharedText,
                    fromClipboard = false,
                    emptyMessage = "Enlace no compatible. Soporta 12 plataformas públicas (YT, TikTok, IG, X, FB, Reddit, Pinterest…)."
                )
            }
            else -> finish()
        }
    }

    private fun dispatchExternalText(
        rawText: String?,
        fromClipboard: Boolean,
        emptyMessage: String
    ) {
        viewModel.handleExternalLinkWithQuickMode(
            rawText = rawText,
            fromClipboard = fromClipboard,
            onInvalidLink = { notifyAndClose(emptyMessage) },
            onAutoEnqueued = { format ->
                notifyAndClose("Descargando ${format.label} en segundo plano…")
            },
            onShowSheet = {
                showSheetState = true
            }
        )
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        return listOfNotNull(text, subject).joinToString(" ").ifBlank { null }
    }

    private fun notifyAndClose(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val ACTION_QUICK_CLIPBOARD = "com.clipvault.app.ACTION_QUICK_CLIPBOARD"
    }
}
