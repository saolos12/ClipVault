package com.clipvault.app.domain

enum class Platform(val displayName: String, val isCorePlatform: Boolean) {
    YOUTUBE("YouTube", true),
    YOUTUBE_SHORTS("YouTube Shorts", true),
    YOUTUBE_MUSIC("YouTube Music", true),
    TIKTOK("TikTok", true),
    INSTAGRAM("Instagram", false),
    TWITTER("X / Twitter", false),
    FACEBOOK("Facebook", false),
    SOUNDCLOUD("SoundCloud", false),
    TWITCH("Twitch", false),
    REDDIT("Reddit", false),
    PINTEREST("Pinterest", false),
    VIMEO("Vimeo", false),
    DAILYMOTION("Dailymotion", false),
    BANDCAMP("Bandcamp", false)
}

enum class DownloadFormat(val label: String) {
    MP4("MP4"),
    MP3("MP3"),
    IMAGE("IMG")
}

enum class ImageRequestMode {
    COVER_HD,
    POST_PHOTOS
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

enum class FilenameTemplate(
    val label: String,
    val example: String
) {
    TITLE("Título", "Mi canción.mp3"),
    AUTHOR_TITLE("Autor - Título", "Artista - Mi canción.mp3"),
    TITLE_AUTHOR("Título - Autor", "Mi canción - Artista.mp3"),
    PLATFORM_TITLE("[Plataforma] Título", "[TikTok] Mi video.mp4")
}

enum class QuickShareMode(
    val label: String,
    val description: String
) {
    ASK("Preguntar cada vez", "Abre el panel flotante para elegir MP4, MP3 o calidad"),
    AUTO_MP4("Directo en MP4", "1 toque al compartir o desde el mosaico rápido"),
    AUTO_MP3("Directo en MP3", "1 toque al compartir o desde el mosaico rápido")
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
    val isAudioOnly: Boolean = false,
    val isDirectImage: Boolean = false,
    val supportsPhotoExtract: Boolean = false,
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

data class SearchResultItem(
    val id: String,
    val title: String,
    val channel: String?,
    val durationSec: Long?,
    val viewCount: Long?,
    val thumbnailUrl: String,
    val url: String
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
    val squareMp3Cover: Boolean = true,
    val filenameTemplate: FilenameTemplate = FilenameTemplate.TITLE,
    val quickShareMode: QuickShareMode = QuickShareMode.ASK,
    val autoDetectExtraPlatforms: Boolean = false,
    val useCookiesFile: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val wifiOnly: Boolean = false,
    val maxConcurrent: Int = 1,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val updateChannel: UpdateChannelPref = UpdateChannelPref.NIGHTLY,
    val autoUpdateEngine: Boolean = true,
    val lastEngineUpdateCheckMs: Long = 0L,
    val lastYtDlpVersion: String = "",
    val autoCheckAppUpdates: Boolean = true,
    val lastAppUpdateCheckMs: Long = 0L,
    val skippedAppVersion: String = ""
)

data class FriendlyError(
    val message: String,
    val rawDetail: String,
    val suggestEngineUpdate: Boolean
)
