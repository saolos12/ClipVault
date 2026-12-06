package com.clipvault.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.clipvault.app.BuildConfig
import com.clipvault.app.domain.ImageRequestMode
import com.clipvault.app.domain.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class DownloadedImagesResult(
    val files: List<File>,
    val title: String,
    val author: String?,
    val previewThumbnailUrl: String?,
    val qualityLabel: String
)

object PublicImageEngine {
    private const val MAX_REDIRECTS = 5
    private const val MAX_IMAGE_BYTES = 25 * 1024 * 1024 // 25 MB per image
    private const val MAX_CAROUSEL_IMAGES = 35
    private const val BUFFER_SIZE = 32 * 1024

    private val browserUa =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val redditUa = "android:com.clipvault.app:v${BuildConfig.VERSION_NAME}"

    private val metaTagRegex = Regex(
        """<meta\s+[^>]*(?:property|name)\s*=\s*["']([^"']+)["'][^>]*content\s*=\s*["']([^"']+)["'][^>]*/?>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val metaTagRevRegex = Regex(
        """<meta\s+[^>]*content\s*=\s*["']([^"']+)["'][^>]*(?:property|name)\s*=\s*["']([^"']+)["'][^>]*/?>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val tiktokRehydrationRegex = Regex(
        """<script[^>]*id\s*=\s*["']__UNIVERSAL_DATA_FOR_REHYDRATION__["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val pinterestOriginalRegex = Regex(
        """https://i\.pinimg\.com/originals/[a-zA-Z0-9/_-]+\.(?:jpg|jpeg|png|webp)""",
        RegexOption.IGNORE_CASE
    )

    private val genericLogoHints = listOf(
        "static.cdninstagram.com/rsrc",
        "instagram.com/static",
        "abs.twimg.com",
        "favicon",
        "default_profile",
        "logo",
        "icon-192",
        "apple-touch-icon"
    )

    suspend fun downloadImages(
        context: Context,
        url: String,
        platform: Platform,
        videoId: String?,
        mode: ImageRequestMode,
        knownTitle: String,
        knownAuthor: String?,
        knownThumbUrl: String?,
        cookiesPath: String?,
        workDir: File,
        onProgress: (DownloadProgressUpdate) -> Unit
    ): DownloadedImagesResult = withContext(Dispatchers.IO) {
        if (workDir.exists()) workDir.deleteRecursively()
        workDir.mkdirs()

        onProgress(DownloadProgressUpdate(0f, -1L, "", "Buscando imagen HD…", isProcessing = true))

        var title = knownTitle
        var author = knownAuthor
        val candidateUrls = LinkedHashSet<String>()

        if (mode == ImageRequestMode.COVER_HD) {
            if (isYouTube(platform) && !videoId.isNullOrBlank()) {
                val ytCandidates = listOf(
                    "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg",
                    "https://i.ytimg.com/vi/$videoId/sddefault.jpg",
                    "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                )
                for (c in ytCandidates) {
                    val file = runCatching { downloadAndNormalizeImage(c, File(workDir, "cover_01"), minBytes = 5_000) }.getOrNull()
                    if (file != null) {
                        val dims = readImageDimensions(file)
                        if (dims != null && dims.first >= 320) {
                            return@withContext DownloadedImagesResult(
                                files = listOf(file),
                                title = title,
                                author = author,
                                previewThumbnailUrl = c,
                                qualityLabel = "Portada ${dims.first}×${dims.second}"
                            )
                        }
                        file.delete()
                    }
                }
            }

            if (!knownThumbUrl.isNullOrBlank() && knownThumbUrl.startsWith("https://", true)) {
                candidateUrls += knownThumbUrl
            } else {
                val preview = runCatching {
                    YoutubeDlEngine.fetchVideoPreview(context, url, cookiesPath = cookiesPath)
                }.getOrNull()
                if (preview != null) {
                    if (preview.title.isNotBlank()) title = preview.title
                    if (!preview.author.isNullOrBlank()) author = preview.author
                    preview.thumbnailUrl?.takeIf { it.startsWith("https://", true) }?.let { candidateUrls += it }
                }
            }

            if (candidateUrls.isEmpty()) {
                val og = runCatching { fetchPublicOpenGraph(url) }.getOrNull()
                if (og != null) {
                    og.title?.takeIf { it.isNotBlank() }?.let { if (title.startsWith("Video de ")) title = it }
                    og.imageUrls.forEach { candidateUrls += it }
                }
            }

            for (imgUrl in candidateUrls) {
                if (!isActive) throw CancellationException()
                val file = runCatching { downloadAndNormalizeImage(imgUrl, File(workDir, "cover_01")) }.getOrNull()
                if (file != null) {
                    val dims = readImageDimensions(file)
                    val label = if (dims != null) "Portada ${dims.first}×${dims.second}" else "Portada HD"
                    return@withContext DownloadedImagesResult(
                        files = listOf(file),
                        title = title,
                        author = author,
                        previewThumbnailUrl = imgUrl,
                        qualityLabel = label
                    )
                }
            }

            throw IllegalStateException("No se encontró una portada pública descargable para este enlace.")
        }

        // POST_PHOTOS mode (carousels & public image posts)
        when {
            url.contains("i.redd.it/", ignoreCase = true) -> {
                candidateUrls += url
            }

            platform == Platform.REDDIT -> {
                val rd = fetchRedditPublicImages(url)
                rd.title?.let { title = it }
                rd.author?.let { author = it }
                candidateUrls.addAll(rd.imageUrls)
            }

            platform == Platform.TIKTOK -> {
                val tt = fetchTikTokPublicPhotos(url)
                tt.title?.let { title = it }
                tt.author?.let { author = it }
                candidateUrls.addAll(tt.imageUrls)
            }

            platform == Platform.PINTEREST -> {
                val pin = fetchPinterestPublicImages(url)
                pin.title?.let { title = it }
                candidateUrls.addAll(pin.imageUrls)
            }

            else -> {
                // Instagram / X / general public OpenGraph fallback
                val og = runCatching { fetchPublicOpenGraph(url) }.getOrNull()
                if (og != null) {
                    og.title?.takeIf { it.isNotBlank() }?.let { title = it }
                    candidateUrls.addAll(og.imageUrls)
                }
                if (candidateUrls.isEmpty() && !knownThumbUrl.isNullOrBlank()) {
                    candidateUrls += knownThumbUrl
                }
            }
        }

        val cleanUrls = candidateUrls
            .map { unescapeHtmlUrl(it) }
            .filter { it.startsWith("https://", true) && !looksLikeGenericLogo(it) }
            .distinct()
            .take(MAX_CAROUSEL_IMAGES)

        if (cleanUrls.isEmpty()) {
            val hint = if (platform == Platform.INSTAGRAM) {
                "Instagram no expuso imágenes públicas sin sesión para este enlace."
            } else {
                "No se encontraron imágenes públicas descargables en este enlace."
            }
            throw IllegalStateException(hint)
        }

        val savedFiles = mutableListOf<File>()
        val total = cleanUrls.size
        cleanUrls.forEachIndexed { idx, imgUrl ->
            if (!isActive) throw CancellationException()
            val pct = (idx * 100f) / total
            onProgress(
                DownloadProgressUpdate(
                    progress = pct,
                    etaSeconds = -1L,
                    speedText = "${idx + 1}/$total",
                    phaseLabel = if (total > 1) "Bajando foto ${idx + 1} de $total…" else "Descargando imagen HD…",
                    isProcessing = false
                )
            )
            val baseTarget = File(workDir, String.format(Locale.US, "img_%02d", idx + 1))
            val downloaded = runCatching { downloadAndNormalizeImage(imgUrl, baseTarget) }.getOrNull()
            if (downloaded != null) {
                savedFiles += downloaded
            }
        }

        if (savedFiles.isEmpty()) {
            throw IllegalStateException("No se pudo descargar ninguna imagen del enlace.")
        }

        val label = if (savedFiles.size == 1) {
            val dims = readImageDimensions(savedFiles.first())
            if (dims != null) "Foto ${dims.first}×${dims.second}" else "Foto HD"
        } else {
            "${savedFiles.size} fotos HD"
        }

        DownloadedImagesResult(
            files = savedFiles,
            title = title,
            author = author,
            previewThumbnailUrl = cleanUrls.firstOrNull(),
            qualityLabel = label
        )
    }

    internal data class ExtractedPageImages(
        val title: String? = null,
        val author: String? = null,
        val imageUrls: List<String> = emptyList()
    )

    private fun fetchRedditPublicImages(url: String): ExtractedPageImages {
        val resolved = resolveFinalHttpsUrl(url, redditUa)
        val baseUrl = resolved.substringBefore('?').trimEnd('/')
        val jsonUrl = if (baseUrl.endsWith(".json", true)) {
            "$baseUrl?raw_json=1"
        } else {
            "$baseUrl.json?raw_json=1"
        }
        val body = fetchText(jsonUrl, userAgent = redditUa, accept = "application/json")
        val root = JSONArray(body)
        val postData = root.optJSONObject(0)
            ?.optJSONObject("data")
            ?.optJSONArray("children")
            ?.optJSONObject(0)
            ?.optJSONObject("data")
            ?: return ExtractedPageImages()

        val title = postData.optString("title").trim().ifEmpty { null }
        val author = postData.optString("author").trim().takeIf { it.isNotEmpty() && it != "[deleted]" }
            ?.let { "u/$it" }

        val urls = mutableListOf<String>()
        val galleryItems = postData.optJSONObject("gallery_data")?.optJSONArray("items")
        val mediaMeta = postData.optJSONObject("media_metadata")
        if (galleryItems != null && mediaMeta != null) {
            for (i in 0 until galleryItems.length()) {
                val mediaId = galleryItems.optJSONObject(i)?.optString("media_id").orEmpty()
                if (mediaId.isEmpty()) continue
                val meta = mediaMeta.optJSONObject(mediaId) ?: continue
                val source = meta.optJSONObject("s") ?: continue
                val fullUrl = source.optString("u").ifBlank { source.optString("gif") }
                if (fullUrl.startsWith("https://", true)) {
                    urls += unescapeHtmlUrl(fullUrl)
                }
            }
        }

        if (urls.isEmpty()) {
            val direct = postData.optString("url_overridden_by_dest").ifBlank { postData.optString("url") }
            if (direct.startsWith("https://", true) &&
                (direct.contains("i.redd.it") || direct.contains("i.imgur.com") ||
                    direct.substringBefore('?').lowercase().run {
                        endsWith(".jpg") || endsWith(".jpeg") || endsWith(".png") || endsWith(".webp") || endsWith(".gif")
                    })
            ) {
                urls += unescapeHtmlUrl(direct)
            }
        }

        if (urls.isEmpty()) {
            val previewImages = postData.optJSONObject("preview")?.optJSONArray("images")
            if (previewImages != null) {
                for (i in 0 until previewImages.length()) {
                    val src = previewImages.optJSONObject(i)?.optJSONObject("source")?.optString("url").orEmpty()
                    if (src.startsWith("https://", true)) {
                        urls += unescapeHtmlUrl(src)
                    }
                }
            }
        }

        return ExtractedPageImages(title = title, author = author, imageUrls = urls)
    }

    private fun fetchTikTokPublicPhotos(url: String): ExtractedPageImages {
        val html = fetchText(url, userAgent = browserUa, accept = "text/html,application/xhtml+xml")
        val match = tiktokRehydrationRegex.find(html)
        if (match != null) {
            val jsonStr = match.groupValues[1].trim()
            val root = runCatching { JSONObject(jsonStr) }.getOrNull()
            val defaultScope = root?.optJSONObject("__DEFAULT_SCOPE__")
            val itemStruct = defaultScope?.optJSONObject("webapp.video-detail")
                ?.optJSONObject("itemInfo")
                ?.optJSONObject("itemStruct")
                ?: defaultScope?.optJSONObject("webapp.reflow.video.detail")
                    ?.optJSONObject("itemInfo")
                    ?.optJSONObject("itemStruct")

            if (itemStruct != null) {
                val desc = itemStruct.optString("desc").trim().ifEmpty { null }
                val author = itemStruct.optJSONObject("author")?.let { a ->
                    a.optString("nickname").trim().ifEmpty { a.optString("uniqueId").trim() }
                }?.ifEmpty { null }

                val imagesArr = itemStruct.optJSONObject("imagePost")?.optJSONArray("images")
                val urls = mutableListOf<String>()
                if (imagesArr != null) {
                    for (i in 0 until imagesArr.length()) {
                        val urlList = imagesArr.optJSONObject(i)
                            ?.optJSONObject("imageURL")
                            ?.optJSONArray("urlList")
                            ?: continue
                        var chosen: String? = null
                        for (j in 0 until urlList.length()) {
                            val candidate = urlList.optString(j).trim()
                            if (!candidate.startsWith("https://", true)) continue
                            if (chosen == null || candidate.contains(".jpeg", true) || candidate.contains(".jpg", true)) {
                                chosen = candidate
                                if (candidate.contains(".jpeg", true) || candidate.contains(".jpg", true)) break
                            }
                        }
                        if (chosen != null) urls += chosen
                    }
                }
                if (urls.isNotEmpty()) {
                    return ExtractedPageImages(title = desc, author = author, imageUrls = urls)
                }
            }
        }

        // Fallback to OpenGraph meta image if available.
        return parseOpenGraphFromHtml(html)
    }

    private fun fetchPinterestPublicImages(url: String): ExtractedPageImages {
        val html = fetchText(url, userAgent = browserUa, accept = "text/html,application/xhtml+xml")
        val og = parseOpenGraphFromHtml(html)
        val originals = pinterestOriginalRegex.findAll(html)
            .map { it.value }
            .distinct()
            .take(5)
            .toList()
        val combined = if (originals.isNotEmpty()) {
            listOf(originals.first())
        } else {
            og.imageUrls.map { u ->
                u.replace(Regex("""/\d+x/"""), "/originals/")
            } + og.imageUrls
        }
        return ExtractedPageImages(title = og.title, imageUrls = combined.distinct())
    }

    private fun fetchPublicOpenGraph(url: String): ExtractedPageImages {
        val html = fetchText(url, userAgent = browserUa, accept = "text/html,application/xhtml+xml")
        return parseOpenGraphFromHtml(html)
    }

    internal fun parseOpenGraphFromHtml(html: String): ExtractedPageImages {
        val metas = mutableListOf<Pair<String, String>>()
        metaTagRegex.findAll(html).forEach { m ->
            metas += m.groupValues[1].lowercase(Locale.US) to m.groupValues[2]
        }
        metaTagRevRegex.findAll(html).forEach { m ->
            metas += m.groupValues[2].lowercase(Locale.US) to m.groupValues[1]
        }

        val title = metas.firstOrNull { it.first == "og:title" || it.first == "twitter:title" }
            ?.second
            ?.let { unescapeHtmlUrl(it).trim() }
            ?.takeIf { it.isNotEmpty() && !it.equals("Instagram", true) && !it.equals("X", true) }

        val images = metas
            .filter { it.first in setOf("og:image", "og:image:secure_url", "twitter:image", "twitter:image:src") }
            .map { unescapeHtmlUrl(it.second).trim() }
            .filter { it.startsWith("https://", true) && !looksLikeGenericLogo(it) }
            .distinct()

        return ExtractedPageImages(title = title, imageUrls = images)
    }

    private fun downloadAndNormalizeImage(
        imageUrl: String,
        targetWithoutExt: File,
        minBytes: Int = 512
    ): File {
        val conn = openHttpsWithRedirects(imageUrl, userAgent = browserUa, accept = "image/*,*/*;q=0.8")
        val rawFile = File(targetWithoutExt.parentFile, "${targetWithoutExt.name}.raw")
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val contentType = conn.contentType?.lowercase(Locale.US).orEmpty()
            var total = 0L
            conn.inputStream.use { input ->
                FileOutputStream(rawFile).use { output ->
                    val buf = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_IMAGE_BYTES) {
                            throw IllegalStateException("Imagen demasiado grande (> 25 MB).")
                        }
                        output.write(buf, 0, read)
                    }
                    output.flush()
                }
            }
            if (total < minBytes) {
                rawFile.delete()
                throw IllegalStateException("Imagen vacía o placeholder.")
            }

            val lowerUrl = imageUrl.substringBefore('?').lowercase(Locale.US)
            val isPng = contentType.contains("png") || lowerUrl.endsWith(".png")
            val isJpg = contentType.contains("jpeg") || contentType.contains("jpg") ||
                lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg")
            val isGif = contentType.contains("gif") || lowerUrl.endsWith(".gif")

            return when {
                isJpg && !contentType.contains("webp") -> {
                    val out = File(targetWithoutExt.parentFile, "${targetWithoutExt.name}.jpg")
                    rawFile.renameTo(out)
                    out
                }
                isPng && !contentType.contains("webp") -> {
                    val out = File(targetWithoutExt.parentFile, "${targetWithoutExt.name}.png")
                    rawFile.renameTo(out)
                    out
                }
                isGif -> {
                    val out = File(targetWithoutExt.parentFile, "${targetWithoutExt.name}.gif")
                    rawFile.renameTo(out)
                    out
                }
                else -> {
                    // Convert WebP / unknown formats to universally compatible JPEG (quality 95).
                    val bitmap = BitmapFactory.decodeFile(rawFile.absolutePath)
                    if (bitmap != null) {
                        val out = File(targetWithoutExt.parentFile, "${targetWithoutExt.name}.jpg")
                        FileOutputStream(out).use { fos ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
                        }
                        bitmap.recycle()
                        rawFile.delete()
                        out
                    } else {
                        val out = File(targetWithoutExt.parentFile, "${targetWithoutExt.name}.jpg")
                        rawFile.renameTo(out)
                        out
                    }
                }
            }
        } catch (t: Throwable) {
            rawFile.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }

    private fun readImageDimensions(file: File): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
    }

    private fun fetchText(url: String, userAgent: String, accept: String): String {
        val conn = openHttpsWithRedirects(url, userAgent = userAgent, accept = accept)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val maxChars = 2_000_000
                val sb = StringBuilder()
                val buf = CharArray(8192)
                while (sb.length < maxChars) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                }
                sb.toString()
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun resolveFinalHttpsUrl(startUrl: String, userAgent: String): String {
        val conn = openHttpsWithRedirects(startUrl, userAgent = userAgent, accept = "*/*")
        return try {
            conn.url.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun openHttpsWithRedirects(startUrl: String, userAgent: String, accept: String): HttpURLConnection {
        var current = startUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            if (!current.startsWith("https://", ignoreCase = true)) {
                throw SecurityException("Solo se permiten conexiones HTTPS.")
            }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", accept)
                setRequestProperty("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirección inválida.")
                current = URL(URL(current), loc).toString()
                redirects++
            } else {
                return conn
            }
        }
        throw IllegalStateException("Demasiadas redirecciones.")
    }

    private fun unescapeHtmlUrl(raw: String): String {
        return raw
            .replace("&amp;", "&")
            .replace("&#x2F;", "/")
            .replace("&#47;", "/")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("\\u0026", "&")
            .replace("\\/", "/")
    }

    private fun looksLikeGenericLogo(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return genericLogoHints.any { lower.contains(it) }
    }

    private fun isYouTube(platform: Platform): Boolean =
        platform == Platform.YOUTUBE || platform == Platform.YOUTUBE_SHORTS || platform == Platform.YOUTUBE_MUSIC
}
