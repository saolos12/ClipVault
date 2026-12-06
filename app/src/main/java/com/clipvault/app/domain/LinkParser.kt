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

    private val instagramHosts = setOf(
        "instagram.com",
        "instagr.am"
    )

    private val twitterHosts = setOf(
        "x.com",
        "twitter.com",
        "fxtwitter.com",
        "vxtwitter.com",
        "fixupx.com"
    )

    private val facebookHosts = setOf(
        "facebook.com",
        "fb.watch",
        "fb.com",
        "web.facebook.com"
    )

    private val soundcloudHosts = setOf(
        "soundcloud.com",
        "on.soundcloud.com"
    )

    private val soundcloudReservedRoots = setOf(
        "discover", "stream", "search", "upload", "you", "messages",
        "notifications", "settings", "terms-of-use", "pages", "charts",
        "people", "popular", "pro", "go", "stations", "signin", "signup"
    )

    private val twitchHosts = setOf(
        "twitch.tv",
        "clips.twitch.tv"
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
     * Parses and validates a supported public link.
     * When [allowExtraPlatforms] is false, only YouTube and TikTok links are returned (ideal for clipboard auto-detect).
     * When true, Instagram, X/Twitter, Facebook, SoundCloud and Twitch are also supported.
     */
    fun parse(input: String?, allowExtraPlatforms: Boolean = true): ParsedLink? {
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
            !allowExtraPlatforms -> null
            host in instagramHosts -> parseInstagram(rawUrl, uri)
            host in twitterHosts -> parseTwitter(rawUrl, uri)
            host in facebookHosts -> parseFacebook(rawUrl, host, uri)
            host in soundcloudHosts -> parseSoundCloud(rawUrl, host, uri)
            host in twitchHosts -> parseTwitch(rawUrl, host, uri)
            else -> null
        }
    }

    private fun normalizeHost(host: String): String {
        var h = host.trim().lowercase()
        while (h.startsWith("www.") || h.startsWith("m.") || h.startsWith("mobile.") || h.startsWith("mbasic.")) {
            h = when {
                h.startsWith("www.") -> h.removePrefix("www.")
                h.startsWith("m.") -> h.removePrefix("m.")
                h.startsWith("mobile.") -> h.removePrefix("mobile.")
                h.startsWith("mbasic.") -> h.removePrefix("mbasic.")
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

    private fun pathSegments(uri: URI): List<String> =
        (uri.path ?: "").split('/').filter { it.isNotBlank() }

    private fun parseYouTube(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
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
        val segments = pathSegments(uri)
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

    private fun parseInstagram(rawUrl: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        if (segments.size < 2) return null

        val typeIdx = segments.indexOfFirst {
            val l = it.lowercase()
            l == "reel" || l == "reels" || l == "p" || l == "tv" || l == "stories" || l == "share"
        }
        if (typeIdx < 0) return null
        val type = segments[typeIdx].lowercase()
        val id = if (type == "stories") {
            segments.getOrNull(typeIdx + 2) ?: return null
        } else {
            segments.getOrNull(typeIdx + 1) ?: return null
        }
        if (id.isBlank()) return null

        val cleanUrl = if (type == "share") {
            "https://www.instagram.com/" + segments.drop(typeIdx).joinToString("/") + "/"
        } else if (type == "stories") {
            val user = segments[typeIdx + 1]
            "https://www.instagram.com/stories/$user/$id/"
        } else {
            val canonicalType = if (type == "reels") "reel" else type
            "https://www.instagram.com/$canonicalType/$id/"
        }

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.INSTAGRAM,
            videoId = id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            singleVideoUrl = cleanUrl,
            playlistUrl = null,
            canonicalKey = "ig:$id"
        )
    }

    private fun parseTwitter(rawUrl: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        val statusIdx = segments.indexOfFirst { it.equals("status", true) || it.equals("statuses", true) }
        if (statusIdx < 1) return null
        val tweetId = segments.getOrNull(statusIdx + 1)?.takeIf { it.all { ch -> ch.isDigit() } && it.length >= 6 }
            ?: return null
        val user = segments[statusIdx - 1]
        val cleanUrl = "https://x.com/$user/status/$tweetId"

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.TWITTER,
            videoId = tweetId,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            singleVideoUrl = cleanUrl,
            playlistUrl = null,
            canonicalKey = "x:$tweetId"
        )
    }

    private fun parseFacebook(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        val params = parseQueryParams(uri.rawQuery)

        if (host == "fb.watch") {
            val code = segments.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val clean = "https://fb.watch/$code/"
            return ParsedLink(
                rawUrl = rawUrl,
                platform = Platform.FACEBOOK,
                videoId = code,
                playlistId = null,
                isPurePlaylist = false,
                isTikTokPhoto = false,
                singleVideoUrl = clean,
                playlistUrl = null,
                canonicalKey = "fb:watch:${code.lowercase()}"
            )
        }

        val first = segments.firstOrNull()?.lowercase() ?: return null
        val videoParam = params["v"]?.takeIf { it.isNotBlank() }
        val isWatch = first == "watch" && videoParam != null
        val isReel = (first == "reel" || first == "reels") && segments.size >= 2
        val isShareVideo = first == "share" && segments.size >= 3 &&
            (segments[1].equals("v", true) || segments[1].equals("r", true))
        val videosIdx = segments.indexOfFirst { it.equals("videos", true) }
        val isUserVideo = videosIdx >= 0 && segments.getOrNull(videosIdx + 1)?.isNotBlank() == true

        if (!isWatch && !isReel && !isShareVideo && !isUserVideo) return null

        val id = when {
            isWatch -> videoParam!!
            isReel -> segments[1]
            isShareVideo -> segments[2]
            else -> segments.last()
        }
        val cleanUrl = when {
            isWatch -> "https://www.facebook.com/watch/?v=$videoParam"
            isReel -> "https://www.facebook.com/reel/$id/"
            else -> "https://www.facebook.com/" + segments.joinToString("/")
        }

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.FACEBOOK,
            videoId = id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            singleVideoUrl = cleanUrl,
            playlistUrl = null,
            canonicalKey = "fb:${id.lowercase()}"
        )
    }

    private fun parseSoundCloud(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        if (segments.isEmpty()) return null

        if (host == "on.soundcloud.com") {
            val code = segments.first()
            return ParsedLink(
                rawUrl = rawUrl,
                platform = Platform.SOUNDCLOUD,
                videoId = code,
                playlistId = null,
                isPurePlaylist = false,
                isTikTokPhoto = false,
                isAudioOnly = true,
                singleVideoUrl = "https://on.soundcloud.com/$code",
                playlistUrl = null,
                canonicalKey = "sc:short:${code.lowercase()}"
            )
        }

        if (segments.size < 2) return null
        val root = segments[0].lowercase()
        if (root in soundcloudReservedRoots) return null
        if (segments[1].equals("sets", true) && segments.size < 3) return null

        val cleanPath = "/" + segments.joinToString("/")
        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.SOUNDCLOUD,
            videoId = segments.last(),
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            isAudioOnly = true,
            singleVideoUrl = "https://soundcloud.com$cleanPath",
            playlistUrl = null,
            canonicalKey = "sc:${cleanPath.lowercase()}"
        )
    }

    private fun parseTwitch(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        if (segments.isEmpty()) return null

        if (host == "clips.twitch.tv") {
            val slug = segments.first()
            return ParsedLink(
                rawUrl = rawUrl,
                platform = Platform.TWITCH,
                videoId = slug,
                playlistId = null,
                isPurePlaylist = false,
                isTikTokPhoto = false,
                singleVideoUrl = "https://clips.twitch.tv/$slug",
                playlistUrl = null,
                canonicalKey = "tw:clip:$slug"
            )
        }

        val isVod = segments.first().equals("videos", true) && segments.size >= 2 && segments[1].all { it.isDigit() }
        val clipIdx = segments.indexOfFirst { it.equals("clip", true) }
        val isClip = clipIdx >= 1 && segments.getOrNull(clipIdx + 1)?.isNotBlank() == true

        if (!isVod && !isClip) return null

        val id = if (isVod) segments[1] else segments[clipIdx + 1]
        val cleanUrl = if (isVod) {
            "https://www.twitch.tv/videos/$id"
        } else {
            "https://www.twitch.tv/${segments[clipIdx - 1]}/clip/$id"
        }

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.TWITCH,
            videoId = id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            singleVideoUrl = cleanUrl,
            playlistUrl = null,
            canonicalKey = if (isVod) "tw:vod:$id" else "tw:clip:$id"
        )
    }
}
