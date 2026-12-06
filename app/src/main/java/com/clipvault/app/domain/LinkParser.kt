package com.clipvault.app.domain

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object LinkParser {
    private val urlRegex = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    private val trailingPunctuation = setOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'')

    private val youtubeHosts = setOf(
        "youtube.com",
        "youtu.be",
        "music.youtube.com",
        "youtube-nocookie.com"
    )

    private val tiktokHosts = setOf(
        "tiktok.com",
        "vm.tiktok.com",
        "vt.tiktok.com",
        "tiktokv.com"
    )

    /**
     * Extracts the first HTTP(S) URL from arbitrary text (e.g., Share Sheet payload or clipboard).
     */
    fun extractFirstUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = urlRegex.find(text.trim()) ?: return null
        var candidate = match.value.trim()
        while (candidate.isNotEmpty() && candidate.last() in trailingPunctuation) {
            candidate = candidate.dropLast(1)
        }
        return candidate.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    /**
     * Parses and validates a YouTube or TikTok link. Returns null for unsupported domains or bare homepages.
     */
    fun parse(input: String?): ParsedLink? {
        val rawUrl = extractFirstUrl(input) ?: return null
        val uri = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null

        val rawHost = uri.host?.lowercase() ?: return null
        val host = normalizeHost(rawHost)

        return when {
            host in youtubeHosts -> parseYouTube(rawUrl, host, uri)
            host in tiktokHosts -> parseTikTok(rawUrl, host, uri)
            else -> null
        }
    }

    private fun normalizeHost(host: String): String {
        var h = host.trim().lowercase()
        while (h.startsWith("www.") || h.startsWith("m.") || h.startsWith("mobile.")) {
            h = when {
                h.startsWith("www.") -> h.removePrefix("www.")
                h.startsWith("m.") -> h.removePrefix("m.")
                h.startsWith("mobile.") -> h.removePrefix("mobile.")
                else -> h
            }
        }
        return h
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            val decodedKey = decode(key)
            val decodedValue = decode(value)
            if (decodedKey.isNotEmpty()) {
                result[decodedKey] = decodedValue
            }
        }
        return result
    }

    private fun decode(s: String): String = try {
        URLDecoder.decode(s, StandardCharsets.UTF_8.name())
    } catch (_: Exception) {
        s
    }

    private fun parseYouTube(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = (uri.path ?: "")
            .split('/')
            .filter { it.isNotBlank() }
        val params = parseQueryParams(uri.rawQuery)

        val rawListId = params["list"]?.takeIf { it.isNotBlank() }
        // YouTube Radio / Mix playlists (RD...) are infinite auto-generated mixes.
        val isAutoMix = rawListId != null && (
            rawListId.startsWith("RD") ||
                rawListId.startsWith("UL") ||
                rawListId.startsWith("LL") && segments.firstOrNull() != "playlist"
            )
        val downloadableListId = rawListId?.takeUnless { isAutoMix }

        var videoId: String? = null
        var isShort = false
        var isPurePlaylist = false

        if (host == "youtu.be") {
            videoId = segments.firstOrNull()?.takeIf { isValidYouTubeVideoId(it) }
        } else {
            val first = segments.firstOrNull()?.lowercase()
            when (first) {
                "watch" -> {
                    videoId = params["v"]?.takeIf { isValidYouTubeVideoId(it) }
                }
                "shorts" -> {
                    videoId = segments.getOrNull(1)?.takeIf { isValidYouTubeVideoId(it) }
                    isShort = videoId != null
                }
                "embed", "live", "v" -> {
                    videoId = segments.getOrNull(1)?.takeIf { isValidYouTubeVideoId(it) }
                }
                "playlist" -> {
                    if (downloadableListId != null) {
                        isPurePlaylist = true
                    }
                }
            }
        }

        if (videoId == null && !isPurePlaylist) {
            return null
        }

        val platform = when {
            host == "music.youtube.com" -> Platform.YOUTUBE_MUSIC
            isShort -> Platform.YOUTUBE_SHORTS
            else -> Platform.YOUTUBE
        }

        val playlistUrl = downloadableListId?.let { "https://www.youtube.com/playlist?list=$it" }
        val singleVideoUrl = when {
            videoId != null && platform == Platform.YOUTUBE_MUSIC ->
                "https://music.youtube.com/watch?v=$videoId"
            videoId != null && isShort ->
                "https://www.youtube.com/shorts/$videoId"
            videoId != null ->
                "https://www.youtube.com/watch?v=$videoId"
            playlistUrl != null -> playlistUrl
            else -> rawUrl
        }

        val canonicalKey = when {
            videoId != null -> "yt:$videoId"
            downloadableListId != null -> "ytpl:$downloadableListId"
            else -> "yt:${singleVideoUrl.lowercase()}"
        }

        return ParsedLink(
            rawUrl = rawUrl,
            platform = platform,
            videoId = videoId,
            playlistId = downloadableListId,
            isPurePlaylist = isPurePlaylist,
            isTikTokPhoto = false,
            singleVideoUrl = singleVideoUrl,
            playlistUrl = playlistUrl,
            canonicalKey = canonicalKey
        )
    }

    private fun isValidYouTubeVideoId(id: String): Boolean {
        if (id.length !in 6..20) return false
        return id.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    private fun parseTikTok(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = (uri.path ?: "")
            .split('/')
            .filter { it.isNotBlank() }

        if (segments.isEmpty()) return null

        val isShortLink = host == "vm.tiktok.com" ||
            host == "vt.tiktok.com" ||
            (host == "tiktok.com" && segments.firstOrNull()?.equals("t", true) == true && segments.size >= 2)

        val videoIndex = segments.indexOfFirst { it.equals("video", true) }
        val photoIndex = segments.indexOfFirst { it.equals("photo", true) }
        val isPhoto = photoIndex >= 0 && segments.getOrNull(photoIndex + 1)?.isNotBlank() == true
        val hasVideoPath = videoIndex >= 0 && segments.getOrNull(videoIndex + 1)?.isNotBlank() == true
        val isShareRedirect = host == "tiktokv.com" && segments.size >= 2

        if (!isShortLink && !hasVideoPath && !isPhoto && !isShareRedirect) {
            return null
        }

        val videoId = when {
            hasVideoPath -> segments[videoIndex + 1]
            isPhoto -> segments[photoIndex + 1]
            isShortLink -> segments.last()
            else -> null
        }

        val cleanPath = "/" + segments.joinToString("/")
        val cleanUrl = "https://$host$cleanPath"
        val canonicalKey = when {
            (hasVideoPath || isPhoto) && !videoId.isNullOrBlank() -> "tt:$videoId"
            else -> "tt:$host${cleanPath.lowercase()}"
        }

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.TIKTOK,
            videoId = videoId,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = isPhoto,
            singleVideoUrl = cleanUrl,
            playlistUrl = null,
            canonicalKey = canonicalKey
        )
    }
}
