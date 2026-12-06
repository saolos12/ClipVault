package com.clipvault.app.domain

enum class Platform(val displayName: String) {
    YOUTUBE("YouTube"),
    YOUTUBE_SHORTS("YouTube Shorts"),
    YOUTUBE_MUSIC("YouTube Music"),
    TIKTOK("TikTok")
}

enum class DownloadFormat(val label: String) {
    MP4("MP4"),
    MP3("MP3")
}

enum class AudioQualityMode(
    val label: String,
    val description: String,
    val shortBadge: String
) {
    MP3_320(
        label = "MP3 320 kbps",
        description = "Máxima compatibilidad con metadatos y carátula",
        shortBadge = "MP3 320k"
    ),
    MP3_V0(
        label = "MP3 VBR V0 (~245 kbps)",
        description = "Alta fidelidad ocupando ~25 % menos espacio",
        shortBadge = "MP3 V0"
    ),
    ORIGINAL(
        label = "Original sin recodificar (M4A/Opus)",
        description = "Mantiene el audio exacto de la fuente sin pérdida extra",
        shortBadge = "Audio orig."
    )
}

enum class ThemeMode(val label: String) {
    DARK("Oscuro"),
    LIGHT("Claro"),
    SYSTEM("Sistema"),
    DYNAMIC("Material You")
}

enum class UpdateChannelPref(val label: String, val description: String) {
    STABLE("Stable", "Versiones estables probadas de yt-dlp"),
    NIGHTLY("Nightly", "Correcciones rápidas cuando YouTube o TikTok cambian")
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PROCESSING,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == QUEUED || this == DOWNLOADING || this == PROCESSING
}

data class ParsedLink(
    val rawUrl: String,
    val platform: Platform,
    val videoId: String?,
    val playlistId: String?,
    val isPurePlaylist: Boolean,
    val isTikTokPhoto: Boolean,
    val singleVideoUrl: String,
    val playlistUrl: String?,
    val canonicalKey: String
) {
    val hasDownloadablePlaylist: Boolean
        get() = !playlistId.isNullOrBlank() && playlistUrl != null
}

data class VideoFormatOption(
    val height: Int,
    val fps: Int?,
    val codecLabel: String,
    val hasH264: Boolean,
    val estimatedBytes: Long?,
    val label: String
)

data class MediaPreview(
    val url: String,
    val sourceId: String?,
    val title: String,
    val author: String?,
    val durationSec: Long?,
    val thumbnailUrl: String?,
    val isLive: Boolean,
    val isTikTokPhotoOnly: Boolean,
    val videoOptions: List<VideoFormatOption>
)

data class PlaylistEntry(
    val id: String,
    val index: Int,
    val title: String,
    val url: String,
    val durationSec: Long?,
    val thumbnailUrl: String?
)

data class PlaylistPreview(
    val playlistId: String?,
    val title: String,
    val author: String?,
    val entries: List<PlaylistEntry>,
    val skippedUnavailableCount: Int
)

data class AppSettings(
    val compatibleH264: Boolean = false,
    val tiktokNoWatermark: Boolean = true,
    val audioQualityMode: AudioQualityMode = AudioQualityMode.MP3_320,
    val wifiOnly: Boolean = false,
    val maxConcurrent: Int = 1,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val updateChannel: UpdateChannelPref = UpdateChannelPref.NIGHTLY,
    val autoUpdateEngine: Boolean = true,
    val lastEngineUpdateCheckMs: Long = 0L,
    val lastYtDlpVersion: String = ""
)

data class FriendlyError(
    val message: String,
    val rawDetail: String,
    val suggestEngineUpdate: Boolean
)
