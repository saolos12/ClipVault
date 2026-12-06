package com.clipvault.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clipvault.app.BuildConfig
import com.clipvault.app.domain.AppSettings
import com.clipvault.app.domain.AudioQualityMode
import com.clipvault.app.domain.FilenameTemplate
import com.clipvault.app.domain.QuickShareMode
import com.clipvault.app.domain.ThemeMode
import com.clipvault.app.domain.UpdateChannelPref
import com.clipvault.app.engine.CookiesInfo
import com.clipvault.app.ui.AppUpdateUiState
import com.clipvault.app.ui.EngineUpdateUiState
import com.clipvault.app.ui.components.SubtlePill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    engineState: EngineUpdateUiState,
    appUpdateState: AppUpdateUiState,
    cookiesInfo: CookiesInfo,
    onCompatibleH264Change: (Boolean) -> Unit,
    onTiktokNoWatermarkChange: (Boolean) -> Unit,
    onAudioModeChange: (AudioQualityMode) -> Unit,
    onSquareMp3CoverChange: (Boolean) -> Unit,
    onFilenameTemplateChange: (FilenameTemplate) -> Unit,
    onQuickShareModeChange: (QuickShareMode) -> Unit,
    onAutoDetectExtraChange: (Boolean) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onMaxConcurrentChange: (Int) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onUpdateChannelChange: (UpdateChannelPref) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onUpdateEngineNow: () -> Unit,
    onAutoCheckAppUpdatesChange: (Boolean) -> Unit,
    onCheckAppUpdateNow: () -> Unit,
    onUseCookiesChange: (Boolean) -> Unit,
    onImportCookiesClick: () -> Unit,
    onDeleteCookiesClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Ajustes",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
            )
        }

        // Video (MP4)
        item {
            SettingsSection(title = "Video (MP4)") {
                SettingsSwitchRow(
                    title = "TikTok sin marca de agua",
                    subtitle = "Prioriza el stream limpio público (play_addr) y excluye la versión con marca de agua cuando TikTok la expone.",
                    checked = settings.tiktokNoWatermark,
                    onCheckedChange = onTiktokNoWatermarkChange
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingsSwitchRow(
                    title = "Modo compatible (H.264 máx. 1080p)",
                    subtitle = "Activado mejora compatibilidad con WhatsApp, CapCut y TVs. Desactivado elige automáticamente la mejor resolución disponible de cada video (720p, 1080p, 2K, 4K…) sin recodificar.",
                    checked = settings.compatibleH264,
                    onCheckedChange = onCompatibleH264Change
                )
            }
        }

        // Audio (MP3)
        item {
            SettingsSection(title = "Audio (MP3)") {
                AudioQualityMode.entries.forEachIndexed { idx, mode ->
                    val selected = settings.audioQualityMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onAudioModeChange(mode) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            )
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (idx < AudioQualityMode.entries.lastIndex) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                SettingsSwitchRow(
                    title = "Carátula cuadrada (1:1) en MP3",
                    subtitle = "Recorta al centro las miniaturas 16:9 de YouTube o 9:16 de TikTok para que se vean cuadradas en reproductores de música.",
                    checked = settings.squareMp3Cover,
                    onCheckedChange = onSquareMp3CoverChange
                )
            }
        }

        // Captura rápida y plataformas
        item {
            SettingsSection(title = "Captura rápida y plataformas") {
                Text(
                    text = "Al compartir o usar el mosaico rápido",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Agrega el mosaico \"ClipVault\" editando tus Ajustes Rápidos (barra de notificaciones) para bajar el link copiado desde cualquier app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuickShareMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.quickShareMode == mode,
                            onClick = { onQuickShareModeChange(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
                Text(
                    text = settings.quickShareMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                SettingsSwitchRow(
                    title = "Auto-detectar otras plataformas",
                    subtitle = "Al pegar manual o compartir siempre acepta las 12 plataformas (IG, X, FB, SoundCloud, Twitch, Reddit, Pinterest, Vimeo, Dailymotion y Bandcamp). Actívalo solo si también quieres auto-detección del portapapeles para ellas.",
                    checked = settings.autoDetectExtraPlatforms,
                    onCheckedChange = onAutoDetectExtraChange
                )
            }
        }

        // Optional local cookies.txt (Instagram)
        item {
            SettingsSection(title = "Cookies locales (opcional · Instagram)") {
                Text(
                    text = "Instagram bloquea muchas descargas sin sesión (\"empty media response\"). Si quieres, puedes importar tu propio archivo cookies.txt en formato Netscape para pasarlo a yt-dlp (--cookies).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (cookiesInfo.exists) {
                        "Archivo cargado: ${cookiesInfo.lineCount} entradas (guardado solo en memoria privada sin respaldo en nube)."
                    } else {
                        "Sin archivo cookies.txt cargado."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (cookiesInfo.exists) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (cookiesInfo.exists) {
                    Spacer(Modifier.height(8.dp))
                    SettingsSwitchRow(
                        title = "Usar cookies.txt en descargas",
                        subtitle = "Desactívalo cuando quieras descargar de forma anónima.",
                        checked = settings.useCookiesFile,
                        onCheckedChange = onUseCookiesChange
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onImportCookiesClick,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (cookiesInfo.exists) "Reemplazar" else "Importar cookies.txt")
                    }
                    if (cookiesInfo.exists) {
                        OutlinedButton(
                            onClick = onDeleteCookiesClick,
                            modifier = Modifier.height(44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Borrar cookies",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Plantilla de nombre
        item {
            SettingsSection(title = "Nombres de archivo") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilenameTemplate.entries.forEach { tpl ->
                        FilterChip(
                            selected = settings.filenameTemplate == tpl,
                            onClick = { onFilenameTemplateChange(tpl) },
                            label = { Text(tpl.label) }
                        )
                    }
                }
                Text(
                    text = "Ejemplo: ${settings.filenameTemplate.example}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        // Network & Queue
        item {
            SettingsSection(title = "Red y cola") {
                SettingsSwitchRow(
                    title = "Solo Wi-Fi",
                    subtitle = "Detiene descargas si estás usando datos móviles para evitar gastar tu plan con videos pesados.",
                    checked = settings.wifiOnly,
                    onCheckedChange = onWifiOnlyChange
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                Text(
                    text = "Descargas simultáneas",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "1 a la vez cuida mejor la batería y el CPU al unir o convertir con FFmpeg.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3).forEach { count ->
                        FilterChip(
                            selected = settings.maxConcurrent == count,
                            onClick = { onMaxConcurrentChange(count) },
                            label = {
                                Text(if (count == 1) "1 (Rec.)" else "$count")
                            }
                        )
                    }
                }
            }
        }

        // Extractor engine (yt-dlp)
        item {
            SettingsSection(title = "Motor de descarga (yt-dlp)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Versión instalada",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = engineState.currentVersion.ifBlank { "Integrada" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    SubtlePill(
                        text = "QuickJS + FFmpeg",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Canal de actualización",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UpdateChannelPref.entries.forEach { channel ->
                        FilterChip(
                            selected = settings.updateChannel == channel,
                            onClick = { onUpdateChannelChange(channel) },
                            label = { Text(channel.label) }
                        )
                    }
                }
                Text(
                    text = settings.updateChannel.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                SettingsSwitchRow(
                    title = "Auto-actualizar (1 vez/día en Wi-Fi)",
                    subtitle = "Revisa silenciosamente al abrir la app si hay un parche nuevo para YouTube o TikTok.",
                    checked = settings.autoUpdateEngine,
                    onCheckedChange = onAutoUpdateChange
                )

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onUpdateEngineNow,
                    enabled = !engineState.isUpdating,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (engineState.isUpdating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Actualizando yt-dlp…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdateAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Actualizar yt-dlp ahora")
                    }
                }
                if (!engineState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = engineState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }

        // Appearance
        item {
            SettingsSection(title = "Apariencia") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }
        }

        // App updates (GitHub Releases)
        item {
            SettingsSection(title = "Actualización de la app") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ClipVault v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = appUpdateState.availableRelease?.let {
                                "Nueva versión disponible: ${it.versionDisplay}"
                            } ?: "GitHub Releases · saolos12/ClipVault",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (appUpdateState.availableRelease != null) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    if (appUpdateState.availableRelease != null) {
                        SubtlePill(
                            text = appUpdateState.availableRelease.versionDisplay,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                SettingsSwitchRow(
                    title = "Buscar actualizaciones automáticamente",
                    subtitle = "Revisa silenciosamente máx. 1 vez al día si hay un nuevo APK en GitHub.",
                    checked = settings.autoCheckAppUpdates,
                    onCheckedChange = onAutoCheckAppUpdatesChange
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onCheckAppUpdateNow,
                    enabled = !appUpdateState.isChecking,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (appUpdateState.isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Buscando…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (appUpdateState.availableRelease != null) {
                                "Ver actualización ${appUpdateState.availableRelease.versionDisplay}"
                            } else {
                                "Buscar actualización de la app"
                            }
                        )
                    }
                }
                if (!appUpdateState.statusMessage.isNullOrBlank()) {
                    Text(
                        text = appUpdateState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }

        // Storage & About
        item {
            SettingsSection(title = "Almacenamiento y acerca de") {
                Text(
                    text = "Video MP4: Movies/ClipVault",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Audio MP3: Music/ClipVault",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Text(
                    text = "Portadas y fotos: Pictures/ClipVault",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Text(
                    text = "Las playlists y carruseles de varias fotos crean una subcarpeta con su nombre. Todo aparece automáticamente en tu Galería y reproductor de música.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                Text(
                    text = "ClipVault v${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_VARIANT_LABEL} · arm64-v8a)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Licencia GPL-3.0 · Solo enlaces públicos (sin DRM, cuentas privadas ni evasión de CAPTCHAs).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                content = content
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
