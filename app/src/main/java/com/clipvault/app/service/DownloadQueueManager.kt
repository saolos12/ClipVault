package com.clipvault.app.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.clipvault.app.data.DownloadDao
import com.clipvault.app.data.DownloadEntity
import com.clipvault.app.data.SettingsRepository
import com.clipvault.app.domain.DownloadFormat
import com.clipvault.app.domain.DownloadStatus
import com.clipvault.app.domain.ErrorMapper
import com.clipvault.app.domain.FilenameUtils
import com.clipvault.app.domain.ImageRequestMode
import com.clipvault.app.domain.MediaPreview
import com.clipvault.app.domain.ParsedLink
import com.clipvault.app.domain.Platform
import com.clipvault.app.domain.PlaylistEntry
import com.clipvault.app.engine.CookiesStore
import com.clipvault.app.engine.MediaStoreExporter
import com.clipvault.app.engine.PublicImageEngine
import com.clipvault.app.engine.YoutubeDlEngine
import com.yausername.youtubedl_android.YoutubeDL
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class ActiveQueueSummary(
    val activeCount: Int = 0,
    val queuedCount: Int = 0,
    val primaryJobId: Long? = null,
    val primaryTitle: String = "",
    val primaryDetail: String = "",
    val primaryProgress: Int = 0,
    val isIndeterminate: Boolean = true
) {
    val hasWork: Boolean
        get() = activeCount > 0 || queuedCount > 0
}

sealed interface DownloadEvent {
    data class Completed(val entity: DownloadEntity) : DownloadEvent
    data class Failed(val entity: DownloadEntity) : DownloadEvent
    data class Notice(val message: String) : DownloadEvent
}

class DownloadQueueManager(
    private val appContext: Context,
    private val dao: DownloadDao,
    private val settingsRepo: SettingsRepository
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("ClipVaultQueue", "Uncaught coroutine error", throwable)
        val detail = formatThrowable(throwable)
        _events.tryEmit(DownloadEvent.Notice("Error interno en cola: $detail"))
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val scheduleMutex = Mutex()
    private val runningJobs = ConcurrentHashMap<Long, Job>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<Long>()
    private val liveProgress = ConcurrentHashMap<Long, DownloadEntity>()

    private val _queueSummary = MutableStateFlow(ActiveQueueSummary())
    val queueSummary: StateFlow<ActiveQueueSummary> = _queueSummary.asStateFlow()

    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    init {
        scope.launch {
            dao.recoverInterruptedOnStartup()
            cleanupOrphanTempDirs()
            pumpQueue()
        }
        scope.launch {
            settingsRepo.settingsFlow.collect {
                pumpQueue()
            }
        }
    }

    suspend fun findDuplicate(canonicalKey: String, format: DownloadFormat): DownloadEntity? {
        return dao.findDuplicate(canonicalKey, format.name)
    }

    suspend fun enqueueSingle(
        parsed: ParsedLink,
        format: DownloadFormat,
        preview: MediaPreview? = null,
        maxHeight: Int? = null,
        compatibleH264Override: Boolean? = null,
        imageMode: ImageRequestMode = ImageRequestMode.COVER_HD
    ): Long {
        val settings = settingsRepo.current()
        val compat = compatibleH264Override ?: settings.compatibleH264
        val title = preview?.title?.takeIf { it.isNotBlank() }
            ?: defaultPlaceholderTitle(parsed)
        val initialQuality = when (format) {
            DownloadFormat.MP4 -> buildString {
                append(maxHeight?.let { "${it}p" } ?: "Mejor calidad")
                if (compat) append(" · H.264")
                if (parsed.platform == Platform.TIKTOK && settings.tiktokNoWatermark) append(" · Sin marca")
            }
            DownloadFormat.MP3 -> settings.audioQualityMode.shortBadge
            DownloadFormat.IMAGE -> if (imageMode == ImageRequestMode.POST_PHOTOS) "Fotos HD" else "Portada HD"
        }

        val entity = DownloadEntity(
            url = parsed.singleVideoUrl,
            canonicalKey = parsed.canonicalKey,
            sourceId = preview?.sourceId ?: parsed.videoId,
            platform = parsed.platform.name,
            format = format.name,
            requestedMaxHeight = maxHeight,
            requestedCompatibleH264 = compat,
            requestedTiktokNoWatermark = settings.tiktokNoWatermark,
            requestedAudioMode = if (format == DownloadFormat.IMAGE) imageMode.name else settings.audioQualityMode.name,
            playlistSubfolder = null,
            isTikTokPhoto = parsed.isTikTokPhoto || (preview?.isTikTokPhotoOnly == true),
            title = title,
            author = preview?.author,
            durationSec = preview?.durationSec,
            thumbnailUrl = preview?.thumbnailUrl,
            qualityLabel = initialQuality,
            status = DownloadStatus.QUEUED.name,
            statusDetail = "En cola"
        )
        val id = dao.insert(entity)
        ensureServiceStarted()
        pumpQueue()
        return id
    }

    suspend fun enqueuePlaylist(
        playlistTitle: String,
        entries: List<PlaylistEntry>,
        format: DownloadFormat,
        maxHeight: Int? = null,
        compatibleH264Override: Boolean? = null
    ): Int {
        if (entries.isEmpty()) return 0
        val settings = settingsRepo.current()
        val compat = compatibleH264Override ?: settings.compatibleH264
        val safeSubfolder = FilenameUtils.sanitizeFolderName(playlistTitle, fallback = "Playlist")
        val now = System.currentTimeMillis()
        val initialQuality = if (format == DownloadFormat.MP4) {
            if (maxHeight != null) "${maxHeight}p" else if (compat) "Máx. H.264" else "Máxima"
        } else {
            settings.audioQualityMode.shortBadge
        }

        val entities = entries.mapIndexed { idx, entry ->
            DownloadEntity(
                url = entry.url,
                canonicalKey = "yt:${entry.id}",
                sourceId = entry.id,
                platform = Platform.YOUTUBE.name,
                format = format.name,
                requestedMaxHeight = maxHeight,
                requestedCompatibleH264 = compat,
                requestedTiktokNoWatermark = settings.tiktokNoWatermark,
                requestedAudioMode = settings.audioQualityMode.name,
                playlistSubfolder = safeSubfolder,
                isTikTokPhoto = false,
                title = entry.title,
                durationSec = entry.durationSec,
                thumbnailUrl = entry.thumbnailUrl,
                qualityLabel = initialQuality,
                status = DownloadStatus.QUEUED.name,
                statusDetail = "En cola (${idx + 1}/${entries.size})",
                createdAtMs = now + idx
            )
        }
        dao.insertAll(entities)
        ensureServiceStarted()
        pumpQueue()
        return entities.size
    }

    fun retry(id: Long) {
        scope.launch {
            cancelledIds.remove(id)
            dao.requeue(id)
            ensureServiceStarted()
            pumpQueue()
        }
    }

    fun updateEngineAndRetry(id: Long) {
        scope.launch {
            val item = dao.getById(id) ?: return@launch
            cancelledIds.remove(id)
            dao.updateProgress(
                id = id,
                status = DownloadStatus.PROCESSING.name,
                detail = "Actualizando motor yt-dlp…",
                progress = 0f,
                speedText = "",
                etaSeconds = -1L
            )
            ensureServiceStarted()
            val settings = settingsRepo.current()
            val updateResult = runCatching {
                YoutubeDlEngine.updateEngine(appContext, settings.updateChannel)
            }
            updateResult.onSuccess { res ->
                settingsRepo.recordEngineCheck(System.currentTimeMillis(), res.version)
                _events.tryEmit(
                    DownloadEvent.Notice(
                        if (res.updated) "Motor yt-dlp actualizado (${res.version}). Reintentando…"
                        else "yt-dlp ya estaba al día (${res.version}). Reintentando…"
                    )
                )
            }.onFailure { err ->
                _events.tryEmit(
                    DownloadEvent.Notice("No se pudo actualizar yt-dlp: ${formatThrowable(err)}. Reintentando igual…")
                )
            }
            dao.requeue(item.id)
            pumpQueue()
        }
    }

    fun cancel(id: Long) {
        scope.launch {
            cancelledIds.add(id)
            YoutubeDlEngine.cancelProcess(processIdFor(id))
            runningJobs.remove(id)?.cancel()
            liveProgress.remove(id)
            dao.deleteById(id)
            workDirFor(id).deleteRecursively()
            refreshSummary()
            pumpQueue()
        }
    }

    fun cancelAll() {
        scope.launch {
            val activeIds = runningJobs.keys.toList()
            for (id in activeIds) {
                cancelledIds.add(id)
                YoutubeDlEngine.cancelProcess(processIdFor(id))
                runningJobs.remove(id)?.cancel()
                liveProgress.remove(id)
                dao.deleteById(id)
                workDirFor(id).deleteRecursively()
            }
            val queued = dao.getNextQueued(500)
            for (q in queued) {
                cancelledIds.add(q.id)
                dao.deleteById(q.id)
            }
            refreshSummary()
        }
    }

    fun dismissFailed(id: Long) {
        scope.launch {
            dao.deleteById(id)
        }
    }

    fun clearFailed() {
        scope.launch {
            dao.clearFailed()
        }
    }

    fun isOnUnmeteredWifi(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return hasInternet && isWifi
    }

    private fun pumpQueue() {
        scope.launch {
            scheduleMutex.withLock {
                val maxConcurrent = settingsRepo.current().maxConcurrent.coerceIn(1, 3)
                val availableSlots = maxConcurrent - runningJobs.size
                if (availableSlots <= 0) {
                    refreshSummary()
                    return@withLock
                }
                val nextBatch = dao.getNextQueued(availableSlots)
                if (nextBatch.isEmpty()) {
                    refreshSummary()
                    return@withLock
                }
                ensureServiceStarted()
                for (entity in nextBatch) {
                    if (runningJobs.containsKey(entity.id)) continue
                    dao.updateProgress(
                        id = entity.id,
                        status = DownloadStatus.DOWNLOADING.name,
                        detail = "Iniciando…",
                        progress = 0f,
                        speedText = "",
                        etaSeconds = -1L
                    )
                    val job = scope.launch {
                        runSingleDownload(entity)
                    }
                    runningJobs[entity.id] = job
                }
                refreshSummary()
            }
        }
    }

    private suspend fun runSingleDownload(initialEntity: DownloadEntity) {
        val id = initialEntity.id
        val workDir = workDirFor(id)
        val processId = processIdFor(id)
        liveProgress[id] = initialEntity.copy(
            status = DownloadStatus.DOWNLOADING.name,
            statusDetail = "Iniciando…"
        )
        refreshSummary()

        try {
            val settings = settingsRepo.current()
            if (settings.wifiOnly && !isOnUnmeteredWifi()) {
                dao.markFailed(
                    id = id,
                    errorMessage = "Solo Wi-Fi está activo. Conéctate a Wi-Fi o desactívalo en Ajustes y reintenta.",
                    suggestEngineUpdate = false
                )
                dao.getById(id)?.let { _events.tryEmit(DownloadEvent.Failed(it)) }
                return
            }

            if (initialEntity.isTikTokPhoto && initialEntity.formatEnum == DownloadFormat.MP4) {
                dao.markFailed(
                    id = id,
                    errorMessage = "Este enlace de TikTok es un carrusel de fotos (sin video). Descárgalo como MP3 para obtener el audio.",
                    suggestEngineUpdate = false
                )
                dao.getById(id)?.let { _events.tryEmit(DownloadEvent.Failed(it)) }
                return
            }

            val cookiesPath = CookiesStore.activeFilePath(appContext, settings.useCookiesFile)

            if (initialEntity.formatEnum == DownloadFormat.IMAGE) {
                val imgResult = PublicImageEngine.downloadImages(
                    context = appContext,
                    url = initialEntity.url,
                    platform = initialEntity.platformEnum,
                    videoId = initialEntity.sourceId,
                    mode = initialEntity.imageModeEnum,
                    knownTitle = initialEntity.title,
                    knownAuthor = initialEntity.author,
                    knownThumbUrl = initialEntity.thumbnailUrl,
                    cookiesPath = cookiesPath,
                    workDir = workDir,
                    onProgress = { update ->
                        if (cancelledIds.contains(id)) return@downloadImages
                        val statusEnum = if (update.isProcessing) DownloadStatus.PROCESSING else DownloadStatus.DOWNLOADING
                        liveProgress[id] = (liveProgress[id] ?: initialEntity).copy(
                            status = statusEnum.name,
                            statusDetail = update.phaseLabel,
                            progress = update.progress,
                            speedText = update.speedText
                        )
                        scope.launch {
                            if (!cancelledIds.contains(id)) {
                                dao.updateProgress(
                                    id = id,
                                    status = statusEnum.name,
                                    detail = update.phaseLabel,
                                    progress = update.progress,
                                    speedText = update.speedText,
                                    etaSeconds = -1L
                                )
                                refreshSummary()
                            }
                        }
                    }
                )
                if (cancelledIds.contains(id)) return

                val baseName = FilenameUtils.formatExportBaseName(
                    template = settings.filenameTemplate,
                    title = imgResult.title,
                    author = imgResult.author,
                    platform = initialEntity.platformEnum
                )
                val carouselSubfolder = if (imgResult.files.size > 1) {
                    FilenameUtils.sanitizeFolderName(imgResult.title, fallback = "Carrusel")
                } else {
                    null
                }
                val exportedList = imgResult.files.mapIndexed { idx, file ->
                    val name = if (imgResult.files.size > 1) {
                        String.format("%02d - %s", idx + 1, baseName)
                    } else {
                        baseName
                    }
                    MediaStoreExporter.exportImage(
                        context = appContext,
                        sourceFile = file,
                        desiredTitle = name,
                        subfolder = carouselSubfolder
                    )
                }
                val first = exportedList.first()
                val totalBytes = exportedList.sumOf { it.sizeBytes }
                dao.markCompleted(
                    id = id,
                    title = imgResult.title,
                    author = imgResult.author,
                    durationSec = null,
                    thumbnailUrl = imgResult.previewThumbnailUrl ?: initialEntity.thumbnailUrl,
                    sourceId = initialEntity.sourceId,
                    qualityLabel = imgResult.qualityLabel,
                    fileName = first.displayName,
                    mimeType = first.mimeType,
                    contentUri = first.contentUri,
                    legacyFilePath = first.legacyFilePath,
                    relativeFolder = first.relativeFolder,
                    fileSizeBytes = totalBytes,
                    completedAtMs = System.currentTimeMillis()
                )
                dao.getById(id)?.let { _events.tryEmit(DownloadEvent.Completed(it)) }
                return
            }

            if ((initialEntity.platformEnum == Platform.SOUNDCLOUD || initialEntity.platformEnum == Platform.BANDCAMP) &&
                initialEntity.formatEnum == DownloadFormat.MP4
            ) {
                dao.markFailed(
                    id = id,
                    errorMessage = "${initialEntity.platformEnum.displayName} es solo audio. Descárgalo en formato MP3.",
                    suggestEngineUpdate = false
                )
                dao.getById(id)?.let { _events.tryEmit(DownloadEvent.Failed(it)) }
                return
            }

            var lastDbUpdateMs = 0L
            var lastPhase = ""
            val result = YoutubeDlEngine.downloadMedia(
                context = appContext,
                url = initialEntity.url,
                platform = initialEntity.platformEnum,
                format = initialEntity.formatEnum,
                maxHeight = initialEntity.requestedMaxHeight,
                compatibleH264 = initialEntity.requestedCompatibleH264,
                tiktokNoWatermark = initialEntity.requestedTiktokNoWatermark,
                audioMode = initialEntity.audioModeEnum,
                squareMp3Cover = settings.squareMp3Cover,
                cookiesPath = cookiesPath,
                fallbackTitle = initialEntity.title,
                workDir = workDir,
                processId = processId,
                onProgress = { update ->
                    if (cancelledIds.contains(id)) return@downloadMedia
                    val now = System.currentTimeMillis()
                    val phaseChanged = update.phaseLabel != lastPhase
                    if (!phaseChanged && now - lastDbUpdateMs < 450L) return@downloadMedia
                    lastDbUpdateMs = now
                    lastPhase = update.phaseLabel
                    val statusEnum = if (update.isProcessing) DownloadStatus.PROCESSING else DownloadStatus.DOWNLOADING
                    val updated = (liveProgress[id] ?: initialEntity).copy(
                        status = statusEnum.name,
                        statusDetail = update.phaseLabel,
                        progress = update.progress,
                        speedText = update.speedText,
                        etaSeconds = update.etaSeconds
                    )
                    liveProgress[id] = updated
                    scope.launch {
                        if (!cancelledIds.contains(id)) {
                            dao.updateProgress(
                                id = id,
                                status = statusEnum.name,
                                detail = update.phaseLabel,
                                progress = update.progress,
                                speedText = update.speedText,
                                etaSeconds = update.etaSeconds
                            )
                            refreshSummary()
                        }
                    }
                }
            )

            if (cancelledIds.contains(id)) return

            dao.updateProgress(
                id = id,
                status = DownloadStatus.PROCESSING.name,
                detail = "Guardando en galería…",
                progress = 99f,
                speedText = "",
                etaSeconds = -1L
            )
            liveProgress[id] = (liveProgress[id] ?: initialEntity).copy(
                title = result.title,
                status = DownloadStatus.PROCESSING.name,
                statusDetail = "Guardando archivo…",
                progress = 99f
            )
            refreshSummary()

            val exportBaseName = FilenameUtils.formatExportBaseName(
                template = settings.filenameTemplate,
                title = result.title,
                author = result.author,
                platform = initialEntity.platformEnum
            )
            val exported = MediaStoreExporter.export(
                context = appContext,
                sourceFile = result.outputFile,
                desiredTitle = exportBaseName,
                format = initialEntity.formatEnum,
                playlistSubfolder = initialEntity.playlistSubfolder
            )

            dao.markCompleted(
                id = id,
                title = result.title,
                author = result.author,
                durationSec = result.durationSec,
                thumbnailUrl = result.thumbnailUrl,
                sourceId = result.sourceId,
                qualityLabel = result.qualityLabel,
                fileName = exported.displayName,
                mimeType = exported.mimeType,
                contentUri = exported.contentUri,
                legacyFilePath = exported.legacyFilePath,
                relativeFolder = exported.relativeFolder,
                fileSizeBytes = exported.sizeBytes,
                completedAtMs = System.currentTimeMillis()
            )
            dao.getById(id)?.let { _events.tryEmit(DownloadEvent.Completed(it)) }
            if (result.usedThumbnailFallback) {
                _events.tryEmit(DownloadEvent.Notice("Guardado sin carátula (miniatura no compatible): ${result.title}"))
            }
        } catch (_: YoutubeDL.CanceledException) {
            // Cancelled intentionally by user.
        } catch (_: CancellationException) {
            // Cancelled intentionally by user.
        } catch (_: InterruptedException) {
            // Cancelled intentionally by user.
        } catch (t: Throwable) {
            if (!cancelledIds.contains(id)) {
                Log.e("ClipVaultQueue", "Download $id failed", t)
                val raw = formatThrowable(t)
                val friendly = ErrorMapper.map(raw, isTikTokPhoto = initialEntity.isTikTokPhoto)
                dao.markFailed(
                    id = id,
                    errorMessage = friendly.message,
                    suggestEngineUpdate = friendly.suggestEngineUpdate
                )
                dao.getById(id)?.let { _events.tryEmit(DownloadEvent.Failed(it)) }
            }
        } finally {
            runningJobs.remove(id)
            liveProgress.remove(id)
            cancelledIds.remove(id)
            workDir.deleteRecursively()
            refreshSummary()
            pumpQueue()
        }
    }

    private suspend fun refreshSummary() {
        val activeList = liveProgress.values.sortedBy { it.createdAtMs }
        val totalPending = dao.countActiveOrQueued()
        val activeCount = activeList.size
        val queuedCount = (totalPending - activeCount).coerceAtLeast(0)
        val primary = activeList.firstOrNull()

        if (primary == null && queuedCount == 0) {
            _queueSummary.value = ActiveQueueSummary()
            return
        }

        val detail = if (primary != null) {
            buildString {
                append(primary.statusDetail)
                if (primary.speedText.isNotEmpty()) append(" · ").append(primary.speedText)
                val eta = FilenameUtils.formatEta(primary.etaSeconds)
                if (eta.isNotEmpty()) append(" · ").append(eta)
                if (activeCount > 1 || queuedCount > 0) {
                    val others = (activeCount - 1) + queuedCount
                    append(" (+$others en cola)")
                }
            }
        } else {
            "$queuedCount en cola…"
        }

        val pct = primary?.progress?.toInt()?.coerceIn(0, 100) ?: 0
        val indeterminate = primary == null ||
            primary.statusEnum == DownloadStatus.PROCESSING ||
            primary.progress <= 0.1f

        _queueSummary.value = ActiveQueueSummary(
            activeCount = activeCount,
            queuedCount = queuedCount,
            primaryJobId = primary?.id,
            primaryTitle = primary?.title ?: "Preparando descargas",
            primaryDetail = detail,
            primaryProgress = pct,
            isIndeterminate = indeterminate
        )
    }

    private fun ensureServiceStarted() {
        DownloadForegroundService.start(appContext)
    }

    private fun processIdFor(id: Long): String = "dl_job_$id"

    private fun workDirFor(id: Long): File =
        File(File(appContext.cacheDir, "downloads"), "job_$id")

    private fun cleanupOrphanTempDirs() {
        runCatching {
            File(appContext.cacheDir, "downloads").deleteRecursively()
        }
    }

    private fun defaultPlaceholderTitle(parsed: ParsedLink): String {
        return when (parsed.platform) {
            Platform.YOUTUBE -> "Video de YouTube"
            Platform.YOUTUBE_SHORTS -> "YouTube Short"
            Platform.YOUTUBE_MUSIC -> "Audio de YouTube Music"
            Platform.TIKTOK -> "Video de TikTok"
            Platform.INSTAGRAM -> "Video de Instagram"
            Platform.TWITTER -> "Video de X / Twitter"
            Platform.FACEBOOK -> "Video de Facebook"
            Platform.SOUNDCLOUD -> "Audio de SoundCloud"
            Platform.TWITCH -> "Clip / Video de Twitch"
            Platform.REDDIT -> "Publicación de Reddit"
            Platform.PINTEREST -> "Pin de Pinterest"
            Platform.VIMEO -> "Video de Vimeo"
            Platform.DAILYMOTION -> "Video de Dailymotion"
            Platform.BANDCAMP -> "Audio de Bandcamp"
        }
    }

    private fun formatThrowable(t: Throwable): String {
        val root = generateSequence(t) { it.cause }.last()
        val msg = t.message?.takeIf { it.isNotBlank() }
        val rootMsg = root.message?.takeIf { it.isNotBlank() }
        return when {
            root !== t && !rootMsg.isNullOrBlank() -> "${root::class.java.simpleName}: $rootMsg"
            !msg.isNullOrBlank() && msg.length > 10 -> msg
            !msg.isNullOrBlank() -> "${t::class.java.simpleName}: $msg"
            else -> t::class.java.simpleName
        }
    }
}
