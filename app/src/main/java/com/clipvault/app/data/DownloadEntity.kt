package com.clipvault.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.clipvault.app.domain.AudioQualityMode
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.DownloadStatus
import com.clipvault.app.domain.ImageRequestMode
import com.clipvault.app.domain.Platform

@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["canonicalKey", "format"]),
        Index(value = ["status"]),
        Index(value = ["createdAtMs"])
    ]
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val url: String,
    val canonicalKey: String,
    val sourceId: String? = null,
    val platform: String = Platform.YOUTUBE.name,
    val format: String = DownloadFormat.MP4.name,
    val requestedMaxHeight: Int? = null,
    val requestedCompatibleH264: Boolean = false,
    val requestedTiktokNoWatermark: Boolean = true,
    val requestedAudioMode: String = AudioQualityMode.MP3_320.name,
    val playlistSubfolder: String? = null,
    val isTikTokPhoto: Boolean = false,
    val title: String,
    val author: String? = null,
    val durationSec: Long? = null,
    val thumbnailUrl: String? = null,
    val qualityLabel: String = "",
    val status: String = DownloadStatus.QUEUED.name,
    val statusDetail: String = "En cola",
    val progress: Float = 0f,
    val speedText: String = "",
    val etaSeconds: Long = -1L,
    val fileName: String? = null,
    val mimeType: String? = null,
    val contentUri: String? = null,
    val legacyFilePath: String? = null,
    val relativeFolder: String? = null,
    val fileSizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val suggestEngineUpdate: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null
) {
    val platformEnum: Platform
        get() = runCatching { Platform.valueOf(platform) }.getOrDefault(Platform.YOUTUBE)

    val formatEnum: DownloadFormat
        get() = runCatching { DownloadFormat.valueOf(format) }.getOrDefault(DownloadFormat.MP4)

    val statusEnum: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED)

    val audioModeEnum: AudioQualityMode
        get() = runCatching { AudioQualityMode.valueOf(requestedAudioMode) }.getOrDefault(AudioQualityMode.MP3_320)

    val imageModeEnum: ImageRequestMode
        get() = runCatching { ImageRequestMode.valueOf(requestedAudioMode) }.getOrDefault(ImageRequestMode.COVER_HD)
}
