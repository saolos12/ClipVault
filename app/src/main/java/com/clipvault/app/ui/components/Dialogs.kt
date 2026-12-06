package com.clipvault.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.clipvault.app.data.DownloadEntity
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.FilenameUtils
import com.clipvault.app.domain.VideoFormatOption
import com.clipvault.app.ui.PendingDuplicate
import com.clipvault.app.ui.PendingPlaylistChoice
import com.clipvault.app.ui.PlaylistSheetState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualityPickerSheet(
    options: List<VideoFormatOption>,
    isLoadingPreview: Boolean,
    selectedMaxHeight: Int?,
    defaultCompatibleH264: Boolean,
    currentCompatibleOverride: Boolean?,
    onSelect: (maxHeight: Int?, compatibleOverride: Boolean?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var compatChecked by remember(currentCompatibleOverride, defaultCompatibleH264) {
        mutableStateOf(currentCompatibleOverride ?: defaultCompatibleH264)
    }

    val fallbackHeights = listOf(
        2160 to "2160p (4K)",
        1440 to "1440p (2K)",
        1080 to "1080p (Full HD)",
        720 to "720p (HD)",
        480 to "480p",
        360 to "360p"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "Calidad de video (MP4)",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "El audio se une automáticamente en la mejor calidad compatible.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { compatChecked = !compatChecked }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Modo compatible (H.264)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Ideal para WhatsApp y editores (tope 1080p en YouTube).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = compatChecked,
                    onCheckedChange = { compatChecked = it }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            val overrideValue = if (compatChecked == defaultCompatibleH264) null else compatChecked

            QualityOptionRow(
                title = if (compatChecked) "Máxima compatible (H.264)" else "Máxima disponible (hasta 4K)",
                subtitle = if (compatChecked) "Remux rápido AVC + AAC" else "Sin recodificar video (VP9/AV1 + AAC)",
                selected = selectedMaxHeight == null,
                onClick = { onSelect(null, overrideValue) }
            )

            if (isLoadingPreview && options.isEmpty()) {
                Row(
                    modifier = Modifier.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Cargando resoluciones exactas… puedes elegir un tope rápido:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
            ) {
                if (options.isNotEmpty()) {
                    val filtered = if (compatChecked) {
                        options.filter { it.hasH264 || it.height <= 1080 }
                    } else {
                        options
                    }
                    items(filtered, key = { it.height }) { opt ->
                        val sizeStr = FilenameUtils.formatBytes(opt.estimatedBytes)
                        val sub = listOfNotNull(
                            if (compatChecked && opt.hasH264) "H.264" else opt.codecLabel,
                            sizeStr.takeIf { it.isNotBlank() }?.let { "~$it" }
                        ).joinToString(" · ")
                        QualityOptionRow(
                            title = opt.label,
                            subtitle = sub,
                            selected = selectedMaxHeight == opt.height,
                            onClick = { onSelect(opt.height, overrideValue) }
                        )
                    }
                } else {
                    val presets = if (compatChecked) fallbackHeights.filter { it.first <= 1080 } else fallbackHeights
                    items(presets, key = { it.first }) { (h, label) ->
                        QualityOptionRow(
                            title = "Hasta $label",
                            subtitle = "Tope de resolución",
                            selected = selectedMaxHeight == h,
                            onClick = { onSelect(h, overrideValue) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun PlaylistChoiceDialog(
    choice: PendingPlaylistChoice,
    onSingleOnly: () -> Unit,
    onWholePlaylist: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = { Text("Este link pertenece a una playlist") },
        text = {
            Text(
                "¿Quieres descargar solo este video en ${choice.format.label} o abrir la lista para elegir varios videos? Los de la playlist se guardarán en una subcarpeta propia."
            )
        },
        confirmButton = {
            Button(onClick = onSingleOnly) {
                Text("Solo este video")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onWholePlaylist) {
                Text("Toda la playlist")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistSelectionSheet(
    state: PlaylistSheetState,
    onFormatChange: (DownloadFormat) -> Unit,
    onToggleEntry: (String) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = state.preview?.title ?: "Cargando playlist…",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val preview = state.preview
            if (preview != null) {
                val info = buildString {
                    append("${preview.entries.size} disponibles")
                    if (preview.skippedUnavailableCount > 0) {
                        append(" · ${preview.skippedUnavailableCount} privados/borrados omitidos")
                    }
                }
                Text(
                    text = info,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = state.format == DownloadFormat.MP4,
                    onClick = { onFormatChange(DownloadFormat.MP4) },
                    label = { Text("MP4 (Video)") }
                )
                FilterChip(
                    selected = state.format == DownloadFormat.MP3,
                    onClick = { onFormatChange(DownloadFormat.MP3) },
                    label = { Text("MP3 (Audio)") }
                )
                Spacer(Modifier.weight(1f))
                if (preview != null && preview.entries.isNotEmpty()) {
                    val allSelected = state.selectedIds.size == preview.entries.size
                    TextButton(onClick = { onSelectAll(!allSelected) }) {
                        Text(if (allSelected) "Ninguno" else "Todos")
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            when {
                state.isLoading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Obteniendo videos públicos de la playlist…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                state.errorMessage != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(onClick = onDismiss) { Text("Cerrar") }
                    }
                }

                preview != null -> {
                    val folderRoot = if (state.format == DownloadFormat.MP4) "Movies" else "Music"
                    val safeFolder = FilenameUtils.sanitizeFolderName(preview.title)
                    Text(
                        text = "Carpeta: $folderRoot/ClipVault/$safeFolder",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(preview.entries, key = { it.id }) { entry ->
                            val checked = entry.id in state.selectedIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onToggleEntry(entry.id) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleEntry(entry.id) }
                                )
                                AsyncImage(
                                    model = entry.thumbnailUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 64.dp, height = 36.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${entry.index}. ${entry.title}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val dur = FilenameUtils.formatDuration(entry.durationSec)
                                    if (dur.isNotBlank()) {
                                        Text(
                                            text = dur,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onConfirm,
                        enabled = state.selectedIds.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Encolar ${state.selectedIds.size} en ${state.format.label}")
                    }
                }
            }
        }
    }
}

@Composable
fun DuplicateWarningDialog(
    duplicate: PendingDuplicate,
    onRedownload: () -> Unit,
    onDismiss: () -> Unit
) {
    val active = duplicate.existing.statusEnum.isActive
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(if (active) "Ya está en la cola" else "Ya descargado antes")
        },
        text = {
            val folder = duplicate.existing.relativeFolder?.let { " en $it" } ?: ""
            Text(
                if (active) {
                    "\"${duplicate.existing.title}\" ya se está descargando o está en cola como ${duplicate.format.label}. ¿Quieres añadir otra copia?"
                } else {
                    "Ya tienes \"${duplicate.existing.title}\" en ${duplicate.format.label}$folder. Si vuelves a descargarlo, se guardará con un número al final."
                }
            )
        },
        confirmButton = {
            Button(onClick = onRedownload) {
                Text("Descargar otra vez")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun DeleteHistoryDialog(
    entity: DownloadEntity,
    onDeleteHistoryOnly: () -> Unit,
    onDeleteWithFile: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Eliminar descarga") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = entity.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Elige si quieres quitar solo el registro del historial o borrar también el archivo guardado en ${entity.relativeFolder ?: "tu celular"}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onDeleteHistoryOnly,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Solo del historial")
                }
                Button(
                    onClick = onDeleteWithFile,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Borrar también el archivo")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
