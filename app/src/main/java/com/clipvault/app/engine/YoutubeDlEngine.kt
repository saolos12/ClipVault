package com.clipvault.app.engine

import android.content.Context
import com.clipvault.app.domain.AudioQualityMode
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.MediaPreview
import com.clipvault.app.domain.Platform
import com.clipvault.app.domain.PlaylistEntry
import com.clipvault.app.domain.PlaylistPreview
import com.clipvault.app.domain.SearchResultItem
import com.clipvault.app.domain.UpdateChannelPref
import com.clipvault.app.domain.VideoFormatOption
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

data class DownloadExecutionResult(
    val outputFile: File,
    val title: String,
    val author: String?,
    val durationSec: Long?,
    val thumbnailUrl: String?,
    val sourceId: String?,
    val qualityLabel: String,
    val usedThumbnailFallback: Boolean = false
)

data class DownloadProgressUpdate(
    val progress: Float,
    val etaSeconds: Long,
    val speedText: String,
    val phaseLabel: String,
    val isProcessing: Boolean
)

data class EngineUpdateResult(
    val updated: Boolean,
    val version: String
)

object YoutubeDlEngine {
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    @Volatile
    private var isInitialized = false

    private val speedRegex = Regex("""at\s+([0-9]+(?:\.[0-9]+)?\s*[KMG]?i?B/s)""", RegexOption.IGNORE_CASE)

    suspend fun ensureInitialized(context: Context) {
        if (isInitialized) return
        initMutex.withLock {
            if (isInitialized) return
            withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                isInitialized = true
            }
        }
    }

    suspend fun getVersion(context: Context): String {
        return withContext(Dispatchers.IO) {
            runCatching {
                ensureInitialized(context)
                YoutubeDL.getInstance().version(context.applicationContext)
                    ?: YoutubeDL.getInstance().versionName(context.applicationContext)
                    ?: "integrada"
            }.getOrDefault("desconocida")
        }
    }

    suspend fun updateEngine(
        context: Context,
        channelPref: UpdateChannelPref
    ): EngineUpdateResult = updateMutex.withLock {
        withContext(Dispatchers.IO) {
            ensureInitialized(context)
            val channel = when (channelPref) {
                UpdateChannelPref.STABLE -> YoutubeDL.UpdateChannel.STABLE
                UpdateChannelPref.NIGHTLY -> YoutubeDL.UpdateChannel.NIGHTLY
            }
            val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, channel)
            val version = YoutubeDL.getInstance().version(context.applicationContext)
                ?: YoutubeDL.getInstance().versionName(context.applicationContext)
                ?: "actualizada"
            EngineUpdateResult(
                updated = status == YoutubeDL.UpdateStatus.DONE,
                version = version
            )
        }
    }

    fun cancelProcess(processId: String): Boolean {
        return runCatching {
            YoutubeDL.getInstance().destroyProcessById(processId)
        }.getOrDefault(false)
    }

    suspend fun fetchVideoPreview(
        context: Context,
        url: String,
        cookiesPath: String? = null,
        processId: String? = null
    ): MediaPreview = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val request = YoutubeDLRequest(url).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--skip-download")
            addOption("--no-colors")
            addOption("--socket-timeout", "15")
            addOption("--retries", "2")
            if (!cookiesPath.isNullOrBlank()) {
                addOption("--cookies", cookiesPath)
            }
        }
        val response = YoutubeDL.getInstance().execute(request, processId, null)
        val json = parseJsonObjectFromStdout(response.out)
        val title = json.optString("title").trim().ifEmpty { "Video sin título" }
        val author = firstNonBlank(
            json.optString("channel"),
            json.optString("uploader"),
            json.optString("creator"),
            json.optString("artist")
        )
        val duration = json.optDouble("duration", -1.0).takeIf { it > 0 }?.roundToInt()?.toLong()
        val thumbnail = extractBestThumbnail(json)
        val sourceId = json.optString("id").trim().ifEmpty { null }
        val isLive = json.optBoolean("is_live", false)

        val formats = json.optJSONArray("formats")
        val options = parseVideoFormatOptions(formats)
        val hasAnyVideo = options.isNotEmpty()
        val isTikTokPhoto = url.contains("/photo/", ignoreCase = true) ||
            (!hasAnyVideo && json.optString("extractor_key").equals("TikTok", ignoreCase = true))

        MediaPreview(
            url = url,
            sourceId = sourceId,
            title = title,
            author = author,
            durationSec = duration,
            thumbnailUrl = thumbnail,
            isLive = isLive,
            isTikTokPhotoOnly = isTikTokPhoto,
            videoOptions = options
        )
    }

    suspend fun fetchPlaylistPreview(
        context: Context,
        playlistUrl: String,
        playlistId: String?,
        processId: String? = null
    ): PlaylistPreview = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val request = YoutubeDLRequest(playlistUrl).apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
            addOption("--no-warnings")
            addOption("--ignore-errors")
            addOption("--no-colors")
            addOption("--socket-timeout", "20")
        }
        val response = YoutubeDL.getInstance().execute(request, processId, null)
        val json = parseJsonObjectFromStdout(response.out)
        val title = json.optString("title").trim().ifEmpty { "Playlist de YouTube" }
        val author = firstNonBlank(json.optString("channel"), json.optString("uploader"))
        val rawEntries = json.optJSONArray("entries") ?: JSONArray()

        val entries = mutableListOf<PlaylistEntry>()
        var skipped = 0
        for (i in 0 until rawEntries.length()) {
            val item = rawEntries.optJSONObject(i)
            if (item == null) {
                skipped++
                continue
            }
            val itemTitle = item.optString("title").trim()
            val itemId = item.optString("id").trim()
            if (itemId.isEmpty() ||
                itemTitle.equals("[Deleted video]", ignoreCase = true) ||
                itemTitle.equals("[Private video]", ignoreCase = true) ||
                itemTitle.equals("[Unavailable video]", ignoreCase = true)
            ) {
                skipped++
                continue
            }
            val itemUrl = firstNonBlank(item.optString("webpage_url"), item.optString("url"))
                ?.let { u ->
                    if (u.startsWith("http://", true) || u.startsWith("https://", true)) u
                    else "https://www.youtube.com/watch?v=$itemId"
                }
                ?: "https://www.youtube.com/watch?v=$itemId"
            val duration = item.optDouble("duration", -1.0).takeIf { it > 0 }?.roundToInt()?.toLong()
            val thumb = extractBestThumbnail(item)
                ?: "https://i.ytimg.com/vi/$itemId/mqdefault.jpg"
            entries += PlaylistEntry(
                id = itemId,
                index = entries.size + 1,
                title = itemTitle.ifEmpty { "Video ${entries.size + 1}" },
                url = itemUrl,
                durationSec = duration,
                thumbnailUrl = thumb
            )
        }

        PlaylistPreview(
            playlistId = playlistId ?: json.optString("id").trim().ifEmpty { null },
            title = title,
            author = author,
            entries = entries,
            skippedUnavailableCount = skipped
        )
    }

    suspend fun searchYouTube(
        context: Context,
        query: String,
        limit: Int = 12,
        processId: String? = null
    ): List<SearchResultItem> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext emptyList()
        ensureInitialized(context)
        val boundedLimit = limit.coerceIn(1, 30)
        val request = YoutubeDLRequest("ytsearch$boundedLimit:$cleanQuery").apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
            addOption("--no-warnings")
            addOption("--ignore-errors")
            addOption("--no-colors")
            addOption("--socket-timeout", "15")
        }
        val response = YoutubeDL.getInstance().execute(request, processId, null)
        val json = parseJsonObjectFromStdout(response.out)
        val rawEntries = json.optJSONArray("entries") ?: return@withContext emptyList()

        val results = mutableListOf<SearchResultItem>()
        val seenIds = HashSet<String>()
        for (i in 0 until rawEntries.length()) {
            val item = rawEntries.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            if (id.isEmpty() || !seenIds.add(id)) continue
            val title = item.optString("title").trim()
            if (title.isEmpty()) continue
            val liveStatus = item.optString("live_status").lowercase()
            if (liveStatus == "is_live" || liveStatus == "is_upcoming") continue

            val channel = firstNonBlank(
                item.optString("channel"),
                item.optString("uploader"),
                item.optString("creator")
            )
            val duration = item.optDouble("duration", -1.0).takeIf { it > 0 }?.roundToInt()?.toLong()
            val views = item.optLong("view_count", -1L).takeIf { it > 0L }
            val thumb = extractBestThumbnail(item)
                ?: "https://i.ytimg.com/vi/$id/mqdefault.jpg"
            val url = "https://www.youtube.com/watch?v=$id"

            results += SearchResultItem(
                id = id,
                title = title,
                channel = channel,
                durationSec = duration,
                viewCount = views,
                thumbnailUrl = thumb,
                url = url
            )
        }
        results
    }

    suspend fun downloadMedia(
        context: Context,
        url: String,
        platform: Platform,
        format: DownloadFormat,
        maxHeight: Int?,
        compatibleH264: Boolean,
        tiktokNoWatermark: Boolean,
        audioMode: AudioQualityMode,
        squareMp3Cover: Boolean = true,
        cookiesPath: String? = null,
        fallbackTitle: String,
        workDir: File,
        processId: String,
        onProgress: (DownloadProgressUpdate) -> Unit
    ): DownloadExecutionResult = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        if (workDir.exists()) workDir.deleteRecursively()
        workDir.mkdirs()

        val wantsThumbnail = format == DownloadFormat.MP3 &&
            (audioMode == AudioQualityMode.MP3_320 || audioMode == AudioQualityMode.MP3_V0)
        val wantsSquareCrop = wantsThumbnail && squareMp3Cover

        var usedThumbFallback = false
        try {
            val request = buildDownloadRequest(
                url = url,
                platform = platform,
                format = format,
                maxHeight = maxHeight,
                compatibleH264 = compatibleH264,
                tiktokNoWatermark = tiktokNoWatermark,
                audioMode = audioMode,
                embedThumbnail = wantsThumbnail,
                squareMp3Cover = wantsSquareCrop,
                cookiesPath = cookiesPath,
                workDir = workDir
            )
            executeWithProgress(request, processId, format, onProgress)
        } catch (e: YoutubeDL.CanceledException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            val msg = (e.message ?: "").lowercase()
            val isThumbnailFailure = wantsThumbnail && (
                msg.contains("thumbnail") ||
                    msg.contains("atomicparsley") ||
                    msg.contains("mutagen") ||
                    msg.contains("thumbnailsconvertor") ||
                    msg.contains("embedthumbnail") ||
                    msg.contains("crop") ||
                    msg.contains("mjpeg") ||
                    msg.contains("webp")
                )
            if (isThumbnailFailure && wantsSquareCrop) {
                // Stage 1 fallback: keep original aspect ratio thumbnail without square crop.
                workDir.listFiles()?.forEach { it.deleteRecursively() }
                onProgress(
                    DownloadProgressUpdate(
                        progress = 0f,
                        etaSeconds = -1L,
                        speedText = "",
                        phaseLabel = "Reintentando con carátula original…",
                        isProcessing = true
                    )
                )
                try {
                    val uncroppedRequest = buildDownloadRequest(
                        url = url,
                        platform = platform,
                        format = format,
                        maxHeight = maxHeight,
                        compatibleH264 = compatibleH264,
                        tiktokNoWatermark = tiktokNoWatermark,
                        audioMode = audioMode,
                        embedThumbnail = true,
                        squareMp3Cover = false,
                        cookiesPath = cookiesPath,
                        workDir = workDir
                    )
                    executeWithProgress(uncroppedRequest, processId, format, onProgress)
                } catch (e2: YoutubeDL.CanceledException) {
                    throw e2
                } catch (e2: InterruptedException) {
                    throw e2
                } catch (_: Exception) {
                    // Stage 2 fallback: complete MP3 download without embedded thumbnail.
                    usedThumbFallback = true
                    workDir.listFiles()?.forEach { it.deleteRecursively() }
                    onProgress(
                        DownloadProgressUpdate(
                            progress = 0f,
                            etaSeconds = -1L,
                            speedText = "",
                            phaseLabel = "Reintentando sin carátula…",
                            isProcessing = true
                        )
                    )
                    val plainRequest = buildDownloadRequest(
                        url = url,
                        platform = platform,
                        format = format,
                        maxHeight = maxHeight,
                        compatibleH264 = compatibleH264,
                        tiktokNoWatermark = tiktokNoWatermark,
                        audioMode = audioMode,
                        embedThumbnail = false,
                        squareMp3Cover = false,
                        cookiesPath = cookiesPath,
                        workDir = workDir
                    )
                    executeWithProgress(plainRequest, processId, format, onProgress)
                }
            } else if (isThumbnailFailure) {
                usedThumbFallback = true
                workDir.listFiles()?.forEach { it.deleteRecursively() }
                onProgress(
                    DownloadProgressUpdate(
                        progress = 0f,
                        etaSeconds = -1L,
                        speedText = "",
                        phaseLabel = "Reintentando sin carátula…",
                        isProcessing = true
                    )
                )
                val retryRequest = buildDownloadRequest(
                    url = url,
                    platform = platform,
                    format = format,
                    maxHeight = maxHeight,
                    compatibleH264 = compatibleH264,
                    tiktokNoWatermark = tiktokNoWatermark,
                    audioMode = audioMode,
                    embedThumbnail = false,
                    squareMp3Cover = false,
                    cookiesPath = cookiesPath,
                    workDir = workDir
                )
                executeWithProgress(retryRequest, processId, format, onProgress)
            } else {
                throw e
            }
        }

        val infoJsonFile = File(workDir, "media.info.json")
        val infoJson = if (infoJsonFile.exists()) {
            runCatching { JSONObject(infoJsonFile.readText()) }.getOrNull()
        } else {
            null
        }

        val outputFile = locateOutputMediaFile(workDir, format)
            ?: throw IllegalStateException("No se encontró el archivo resultante tras la descarga.")

        val resolvedTitle = infoJson?.optString("title")?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackTitle
        val author = infoJson?.let {
            firstNonBlank(
                it.optString("channel"),
                it.optString("uploader"),
                it.optString("creator"),
                it.optString("artist")
            )
        }
        val duration = infoJson?.optDouble("duration", -1.0)?.takeIf { it > 0 }?.roundToInt()?.toLong()
        val thumb = infoJson?.let { extractBestThumbnail(it) }
        val sourceId = infoJson?.optString("id")?.trim()?.ifEmpty { null }
        val qualityLabel = buildQualityLabel(
            format = format,
            platform = platform,
            tiktokNoWatermark = tiktokNoWatermark,
            audioMode = audioMode,
            outputExt = outputFile.extension,
            infoJson = infoJson
        )

        DownloadExecutionResult(
            outputFile = outputFile,
            title = resolvedTitle,
            author = author,
            durationSec = duration,
            thumbnailUrl = thumb,
            sourceId = sourceId,
            qualityLabel = qualityLabel,
            usedThumbnailFallback = usedThumbFallback
        )
    }

    internal fun buildVideoFormatSelector(
        platform: Platform,
        maxHeight: Int?,
        compatibleH264: Boolean,
        tiktokNoWatermark: Boolean
    ): String {
        val hFilter = maxHeight?.let { "[height<=$it]" } ?: ""
        if (platform == Platform.TIKTOK) {
            return if (tiktokNoWatermark) {
                val clean = "[format_id!*=download][format_note!*=watermark]"
                if (compatibleH264) {
                    "best$clean[vcodec^=avc]$hFilter/" +
                        "best$clean[vcodec^=h264]$hFilter/" +
                        "best$clean$hFilter/" +
                        "bestvideo$clean[vcodec^=avc]$hFilter+bestaudio/" +
                        "bestvideo$clean$hFilter+bestaudio/" +
                        "best[ext=mp4]$hFilter/best$hFilter/best"
                } else {
                    "best$clean$hFilter/" +
                        "bestvideo$clean$hFilter+bestaudio/" +
                        "best[ext=mp4]$hFilter/best$hFilter/best"
                }
            } else {
                if (compatibleH264) {
                    "best[format_id*=download]$hFilter/best[vcodec^=avc]$hFilter/best[ext=mp4]$hFilter/best"
                } else {
                    "best[format_id*=download]$hFilter/best[ext=mp4]$hFilter/best"
                }
            }
        }

        // YouTube / Shorts / YouTube Music / Instagram / X / Facebook / Twitch
        return if (compatibleH264) {
            "bestvideo[vcodec^=avc1]$hFilter+bestaudio[acodec^=mp4a]/" +
                "bestvideo[vcodec^=avc1]$hFilter+bestaudio[ext=m4a]/" +
                "bestvideo[vcodec^=avc]$hFilter+bestaudio/" +
                "best[ext=mp4][vcodec^=avc1]$hFilter/" +
                "best[ext=mp4][vcodec^=avc]$hFilter/" +
                "best[ext=mp4]$hFilter/" +
                "best$hFilter/best"
        } else {
            // Maximum real resolution (up to 4K/8K) without re-encoding video; prefers AAC audio for clean MP4 remux.
            "bestvideo$hFilter+bestaudio[acodec^=mp4a]/" +
                "bestvideo$hFilter+bestaudio[ext=m4a]/" +
                "bestvideo$hFilter+bestaudio/" +
                "best[ext=mp4]$hFilter/" +
                "best$hFilter/best"
        }
    }

    private fun buildDownloadRequest(
        url: String,
        platform: Platform,
        format: DownloadFormat,
        maxHeight: Int?,
        compatibleH264: Boolean,
        tiktokNoWatermark: Boolean,
        audioMode: AudioQualityMode,
        embedThumbnail: Boolean,
        squareMp3Cover: Boolean,
        cookiesPath: String?,
        workDir: File
    ): YoutubeDLRequest {
        val outputTemplate = File(workDir, "media.%(ext)s").absolutePath
        return YoutubeDLRequest(url).apply {
            addOption("-o", outputTemplate)
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--newline")
            addOption("--no-colors")
            addOption("--write-info-json")
            addOption("--socket-timeout", "20")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            if (!cookiesPath.isNullOrBlank()) {
                addOption("--cookies", cookiesPath)
            }

            if (format == DownloadFormat.MP4) {
                val selector = buildVideoFormatSelector(
                    platform = platform,
                    maxHeight = maxHeight,
                    compatibleH264 = compatibleH264,
                    tiktokNoWatermark = tiktokNoWatermark
                )
                addOption("-f", selector)
                if (platform == Platform.TIKTOK && tiktokNoWatermark) {
                    addOption("-S", if (compatibleH264) "vcodec:h264,res,fps,br" else "res,fps,br")
                } else if (compatibleH264) {
                    addOption("-S", "res,fps,vcodec:h264,acodec:m4a")
                } else {
                    addOption("-S", "res,fps,hdr,acodec:m4a")
                }
                addOption("--merge-output-format", "mp4")
                addOption("--remux-video", "mp4")
                addOption("--embed-metadata")
                addOption("--postprocessor-args", "Merger+ffmpeg:-movflags +faststart")
            } else {
                when (audioMode) {
                    AudioQualityMode.MP3_320 -> {
                        addOption("-f", "bestaudio/best")
                        addOption("--extract-audio")
                        addOption("--audio-format", "mp3")
                        addOption("--audio-quality", "320K")
                        addOption("--embed-metadata")
                        if (embedThumbnail) {
                            addOption("--convert-thumbnails", "jpg")
                            addOption("--embed-thumbnail")
                            if (squareMp3Cover) {
                                addOption(
                                    "--postprocessor-args",
                                    "EmbedThumbnail+ffmpeg_o:-c:a copy -c:v mjpeg -vf \"crop='min(iw,ih)':'min(iw,ih)'\" -q:v 2"
                                )
                            }
                        }
                    }

                    AudioQualityMode.MP3_V0 -> {
                        addOption("-f", "bestaudio/best")
                        addOption("--extract-audio")
                        addOption("--audio-format", "mp3")
                        addOption("--audio-quality", "0")
                        addOption("--embed-metadata")
                        if (embedThumbnail) {
                            addOption("--convert-thumbnails", "jpg")
                            addOption("--embed-thumbnail")
                            if (squareMp3Cover) {
                                addOption(
                                    "--postprocessor-args",
                                    "EmbedThumbnail+ffmpeg_o:-c:a copy -c:v mjpeg -vf \"crop='min(iw,ih)':'min(iw,ih)'\" -q:v 2"
                                )
                            }
                        }
                    }

                    AudioQualityMode.ORIGINAL -> {
                        addOption("-f", "bestaudio[ext=m4a]/bestaudio[ext=opus]/bestaudio/best")
                        addOption("--extract-audio")
                        addOption("--audio-format", "best")
                        addOption("--embed-metadata")
                    }
                }
            }
        }
    }

    private fun executeWithProgress(
        request: YoutubeDLRequest,
        processId: String,
        format: DownloadFormat,
        onProgress: (DownloadProgressUpdate) -> Unit
    ) {
        var lastProgress = 0f
        YoutubeDL.getInstance().execute(request, processId) { rawProgress, etaInSeconds, line ->
            val trimmed = line.trim()
            val speed = speedRegex.find(trimmed)?.groupValues?.getOrNull(1)?.replace(" ", "") ?: ""
            val (phase, processing) = when {
                trimmed.startsWith("[Merger]") || trimmed.startsWith("[VideoRemuxer]") ->
                    "Uniendo video y audio…" to true
                trimmed.startsWith("[ExtractAudio]") ->
                    if (format == DownloadFormat.MP3) "Convirtiendo audio…" to true else "Procesando audio…" to true
                trimmed.startsWith("[EmbedThumbnail]") || trimmed.startsWith("[ThumbnailsConvertor]") ->
                    "Incrustando carátula…" to true
                trimmed.startsWith("[Metadata]") || trimmed.startsWith("[Fixup") ->
                    "Escribiendo metadatos…" to true
                trimmed.contains("Destination:") ->
                    "Descargando…" to false
                rawProgress >= 0f ->
                    "Descargando…" to false
                else ->
                    "Preparando descarga…" to false
            }

            if (rawProgress in 0f..100f) {
                lastProgress = rawProgress
            }

            onProgress(
                DownloadProgressUpdate(
                    progress = if (processing) 99f else lastProgress,
                    etaSeconds = if (processing) -1L else etaInSeconds,
                    speedText = if (processing) "" else speed,
                    phaseLabel = phase,
                    isProcessing = processing
                )
            )
        }
    }

    private fun locateOutputMediaFile(workDir: File, format: DownloadFormat): File? {
        val ignoredExt = setOf("json", "part", "ytdl", "jpg", "jpeg", "png", "webp", "tmp", "temp", "description")
        val preferredExt = if (format == DownloadFormat.MP4) {
            listOf("mp4", "m4v", "mkv", "webm")
        } else {
            listOf("mp3", "m4a", "opus", "ogg", "webm", "aac", "flac", "wav")
        }
        val candidates = workDir.listFiles()
            ?.filter { it.isFile && it.length() > 0 && it.extension.lowercase() !in ignoredExt }
            .orEmpty()
        if (candidates.isEmpty()) return null

        for (ext in preferredExt) {
            val match = candidates.filter { it.extension.equals(ext, ignoreCase = true) }
                .maxByOrNull { it.length() }
            if (match != null) return match
        }
        return candidates.maxByOrNull { it.length() }
    }

    private fun buildQualityLabel(
        format: DownloadFormat,
        platform: Platform,
        tiktokNoWatermark: Boolean,
        audioMode: AudioQualityMode,
        outputExt: String,
        infoJson: JSONObject?
    ): String {
        if (format == DownloadFormat.MP3) {
            return when (audioMode) {
                AudioQualityMode.MP3_320 -> "MP3 · 320 kbps"
                AudioQualityMode.MP3_V0 -> "MP3 · V0"
                AudioQualityMode.ORIGINAL -> {
                    val abr = infoJson?.optDouble("abr", -1.0)?.takeIf { it > 0 }?.roundToInt()
                    val ext = outputExt.uppercase().ifEmpty { "AUDIO" }
                    if (abr != null) "$ext · ${abr}k orig." else "$ext · original"
                }
            }
        }
        val height = infoJson?.optInt("height", 0)?.takeIf { it > 0 }
        val fps = infoJson?.optDouble("fps", 0.0)?.takeIf { it >= 45.0 }?.roundToInt()
        val resTag = when {
            height == null -> "MP4"
            height >= 2160 -> "${height}p${fps?.let { "$it" } ?: ""} (4K)"
            height >= 1440 -> "${height}p${fps?.let { "$it" } ?: ""} (2K)"
            else -> "${height}p${fps?.let { "$it" } ?: ""}"
        }
        val formatId = infoJson?.optString("format_id")?.lowercase().orEmpty()
        val formatNote = infoJson?.optString("format_note")?.lowercase().orEmpty()
        val isWatermarked = formatId.contains("download") || formatNote.contains("watermark")
        return if (platform == Platform.TIKTOK && tiktokNoWatermark && !isWatermarked) {
            "$resTag · Sin marca"
        } else {
            resTag
        }
    }

    private fun parseVideoFormatOptions(formats: JSONArray?): List<VideoFormatOption> {
        if (formats == null || formats.length() == 0) return emptyList()

        // Find best audio size to estimate merged MP4 file size accurately.
        var bestAudioBytes: Long = 0L
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val vcodec = f.optString("vcodec", "none")
            val acodec = f.optString("acodec", "none")
            if ((vcodec == "none" || vcodec.isEmpty()) && acodec != "none" && acodec.isNotEmpty()) {
                val sz = f.optLong("filesize", 0L).takeIf { it > 0 }
                    ?: f.optLong("filesize_approx", 0L)
                if (sz > bestAudioBytes) bestAudioBytes = sz
            }
        }

        val byHeight = LinkedHashMap<Int, VideoFormatOption>()
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val vcodec = f.optString("vcodec", "none")
            if (vcodec == "none" || vcodec.isEmpty()) continue
            val formatId = f.optString("format_id", "").lowercase()
            val formatNote = f.optString("format_note", "").lowercase()
            if (formatId.contains("storyboard") || formatNote.contains("storyboard")) continue

            val height = f.optInt("height", 0)
            if (height < 144) continue

            val fps = f.optDouble("fps", 0.0).takeIf { it > 0 }?.roundToInt()
            val isH264 = vcodec.startsWith("avc", ignoreCase = true) || vcodec.startsWith("h264", ignoreCase = true)
            val codecName = when {
                isH264 -> "H.264"
                vcodec.startsWith("vp9", ignoreCase = true) || vcodec.startsWith("vp09", ignoreCase = true) -> "VP9"
                vcodec.startsWith("av01", ignoreCase = true) -> "AV1"
                vcodec.startsWith("hev", ignoreCase = true) || vcodec.startsWith("hvc", ignoreCase = true) || vcodec.contains("bytevc", ignoreCase = true) -> "HEVC"
                else -> vcodec.substringBefore('.').uppercase()
            }
            val acodec = f.optString("acodec", "none")
            val isVideoOnly = acodec == "none" || acodec.isEmpty()
            val rawSize = f.optLong("filesize", 0L).takeIf { it > 0 }
                ?: f.optLong("filesize_approx", 0L).takeIf { it > 0 }
            val estTotal = rawSize?.let { if (isVideoOnly && bestAudioBytes > 0) it + bestAudioBytes else it }

            val existing = byHeight[height]
            val mergedHasH264 = (existing?.hasH264 == true) || isH264
            val bestFps = maxOf(existing?.fps ?: 0, fps ?: 0).takeIf { it > 0 }
            val fpsSuffix = if (bestFps != null && bestFps >= 48) "$bestFps" else ""
            val tierTag = when {
                height >= 4320 -> " (8K)"
                height >= 2160 -> " (4K)"
                height >= 1440 -> " (2K)"
                height == 1080 -> " (Full HD)"
                height == 720 -> " (HD)"
                else -> ""
            }
            val shouldReplace = existing == null ||
                ((fps ?: 0) > (existing.fps ?: 0)) ||
                ((fps ?: 0) == (existing.fps ?: 0) && (estTotal ?: 0L) > (existing.estimatedBytes ?: 0L))

            byHeight[height] = if (shouldReplace) {
                VideoFormatOption(
                    height = height,
                    fps = bestFps,
                    codecLabel = codecName,
                    hasH264 = mergedHasH264,
                    estimatedBytes = estTotal ?: existing?.estimatedBytes,
                    label = "${height}p$fpsSuffix$tierTag"
                )
            } else {
                existing.copy(
                    hasH264 = mergedHasH264,
                    fps = bestFps,
                    label = "${height}p$fpsSuffix$tierTag"
                )
            }
        }

        return byHeight.values.sortedByDescending { it.height }
    }

    private fun parseJsonObjectFromStdout(stdout: String): JSONObject {
        val trimmed = stdout.trim()
        if (trimmed.startsWith("{")) {
            return JSONObject(trimmed)
        }
        val firstBrace = trimmed.indexOf('{')
        val lastBrace = trimmed.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return JSONObject(trimmed.substring(firstBrace, lastBrace + 1))
        }
        throw IllegalStateException("Respuesta JSON vacía o inválida de yt-dlp.")
    }

    private fun extractBestThumbnail(json: JSONObject): String? {
        val direct = json.optString("thumbnail").trim()
        if (direct.startsWith("http://", true) || direct.startsWith("https://", true)) {
            return direct
        }
        val arr = json.optJSONArray("thumbnails") ?: return null
        var bestUrl: String? = null
        var bestWidth = -1
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val u = t.optString("url").trim()
            if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) continue
            val w = t.optInt("width", 0)
            if (w >= bestWidth) {
                bestWidth = w
                bestUrl = u
            }
        }
        return bestUrl
    }

    private fun firstNonBlank(vararg values: String?): String? {
        return values.firstOrNull { !it.isNullOrBlank() && it != "null" }?.trim()
    }
}
