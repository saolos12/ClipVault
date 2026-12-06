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

    private val redditHosts = setOf(
        "reddit.com",
        "old.reddit.com",
        "new.reddit.com",
        "np.reddit.com",
        "redd.it",
        "v.redd.it",
        "i.redd.it"
    )

    private val pinterestHostRegex = Regex("""^([a-z]{2}\.)?pinterest\.[a-z]{2,3}(\.[a-z]{2})?$""")

    private val vimeoHosts = setOf(
        "vimeo.com",
        "player.vimeo.com"
    )

    private val dailymotionHosts = setOf(
        "dailymotion.com",
        "dai.ly",
        "geo.dailymotion.com"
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
     * Parses and validates a supported public link across 12 platforms.
     * When [allowExtraPlatforms] is false, only YouTube and TikTok links are returned (default clipboard auto-detect).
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
            host in redditHosts -> parseReddit(rawUrl, host, uri)
            host == "pin.it" || pinterestHostRegex.matches(host) -> parsePinterest(rawUrl, host, uri)
            host in vimeoHosts -> parseVimeo(rawUrl, host, uri)
            host in dailymotionHosts -> parseDailymotion(rawUrl, host, uri)
            host.endsWith(".bandcamp.com") -> parseBandcamp(rawUrl, host, uri)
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
                "watch" -> videoId = params["v"]?.takeIf { isValidYouTubeVideoId(it) }
                "shorts" -> {
                    videoId = segments.getOrNull(1)?.takeIf { isValidYouTubeVideoId(it) }
                    isShort = videoId != null
                }
                "embed", "live", "v" -> videoId = segments.getOrNull(1)?.takeIf { isValidYouTubeVideoId(it) }
                "playlist" -> if (downloadableListId != null) isPurePlaylist = true
            }
        }

        if (videoId == null && !isPurePlaylist) return null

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

        if (!isShortLink && !hasVideoPath && !isPhoto && !isShareRedirect) return null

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
            supportsPhotoExtract = isPhoto || isShortLink,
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
        val id = when (type) {
            "stories" -> segments.getOrNull(typeIdx + 2) ?: return null
            "share" -> segments.lastOrNull()?.takeIf { segments.size > typeIdx + 1 } ?: return null
            else -> segments.getOrNull(typeIdx + 1) ?: return null
        }
        if (id.isBlank()) return null

        val cleanUrl = when (type) {
            "share" -> "https://www.instagram.com/" + segments.drop(typeIdx).joinToString("/") + "/"
            "stories" -> "https://www.instagram.com/stories/${segments[typeIdx + 1]}/$id/"
            else -> {
                val canonicalType = if (type == "reels") "reel" else type
                "https://www.instagram.com/$canonicalType/$id/"
            }
        }

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.INSTAGRAM,
            videoId = id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            supportsPhotoExtract = type == "p" || type == "share",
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
            supportsPhotoExtract = true,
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
            return ParsedLink(
                rawUrl = rawUrl,
                platform = Platform.FACEBOOK,
                videoId = code,
                playlistId = null,
                isPurePlaylist = false,
                isTikTokPhoto = false,
                singleVideoUrl = "https://fb.watch/$code/",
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

    private fun parseReddit(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        if (segments.isEmpty()) return null

        if (host == "i.redd.it") {
            val name = segments.first()
            return ParsedLink(
                rawUrl = rawUrl,
                platform = Platform.REDDIT,
                videoId = name.substringBefore('.'),
                playlistId = null,
                isPurePlaylist = false,
                isTikTokPhoto = false,
                isDirectImage = true,
                supportsPhotoExtract = true,
                singleVideoUrl = "https://i.redd.it/$name",
                playlistUrl = null,
                canonicalKey = "rd:img:${name.lowercase()}"
            )
        }

        if (host == "v.redd.it" || host == "redd.it") {
            val id = segments.first()
            return ParsedLink(
                rawUrl = rawUrl,
                platform = Platform.REDDIT,
                videoId = id,
                playlistId = null,
                isPurePlaylist = false,
                isTikTokPhoto = false,
                supportsPhotoExtract = host == "redd.it",
                singleVideoUrl = "https://$host/$id",
                playlistUrl = null,
                canonicalKey = "rd:$id"
            )
        }

        // Standard reddit.com/r/<sub>/comments/<id>/... or /r/<sub>/s/<shareId> or /gallery/<id>
        val commentsIdx = segments.indexOfFirst { it.equals("comments", true) }
        val shareIdx = segments.indexOfFirst { it.equals("s", true) }
        val isGallery = segments.first().equals("gallery", true) && segments.size >= 2

        val id = when {
            commentsIdx >= 0 && segments.getOrNull(commentsIdx + 1) != null -> segments[commentsIdx + 1]
            shareIdx >= 2 && segments.getOrNull(shareIdx + 1) != null -> segments[shareIdx + 1]
            isGallery -> segments[1]
            else -> return null
        }

        val cleanUrl = when {
            commentsIdx >= 2 && segments[commentsIdx - 2].equals("r", true) ->
                "https://www.reddit.com/r/${segments[commentsIdx - 1]}/comments/$id/"
            isGallery -> "https://www.reddit.com/comments/$id/"
            else -> "https://www.reddit.com/" + segments.joinToString("/")
        }

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.REDDIT,
            videoId = id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            isDirectImage = isGallery,
            supportsPhotoExtract = true,
            singleVideoUrl = cleanUrl,
            playlistUrl = null,
            canonicalKey = "rd:$id"
        )
    }

    private fun parsePinterest(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        if (segments.isEmpty()) return null

        if (host == "pin.it") {
            val code = segments.first()
            return ParsedLink(
                rawUrl = rawUrl,
                platform = Platform.PINTEREST,
                videoId = code,
                playlistId = null,
                isPurePlaylist = false,
                isTikTokPhoto = false,
                supportsPhotoExtract = true,
                singleVideoUrl = "https://pin.it/$code",
                playlistUrl = null,
                canonicalKey = "pin:short:$code"
            )
        }

        val pinIdx = segments.indexOfFirst { it.equals("pin", true) }
        val id = if (pinIdx >= 0) segments.getOrNull(pinIdx + 1) else null
        if (id.isNullOrBlank()) return null

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.PINTEREST,
            videoId = id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            supportsPhotoExtract = true,
            singleVideoUrl = "https://www.pinterest.com/pin/$id/",
            playlistUrl = null,
            canonicalKey = "pin:$id"
        )
    }

    private fun parseVimeo(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        if (segments.isEmpty()) return null

        val numericId = when {
            host == "player.vimeo.com" && segments.first().equals("video", true) ->
                segments.getOrNull(1)?.takeIf { it.all { ch -> ch.isDigit() } && it.length >= 4 }
            segments.first().all { it.isDigit() } && segments.first().length >= 4 ->
                segments.first()
            else -> segments.lastOrNull { it.all { ch -> ch.isDigit() } && it.length >= 6 }
        } ?: return null

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.VIMEO,
            videoId = numericId,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            singleVideoUrl = "https://vimeo.com/$numericId",
            playlistUrl = null,
            canonicalKey = "vm:$numericId"
        )
    }

    private fun parseDailymotion(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val segments = pathSegments(uri)
        if (segments.isEmpty()) return null

        val id = when {
            host == "dai.ly" -> segments.firstOrNull()?.takeIf { it.length >= 5 && it.all { ch -> ch.isLetterOrDigit() } }
            segments.first().equals("video", true) ->
                segments.getOrNull(1)?.substringBefore('_')?.takeIf { it.length >= 5 }
            else -> null
        } ?: return null

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.DAILYMOTION,
            videoId = id,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            singleVideoUrl = "https://www.dailymotion.com/video/$id",
            playlistUrl = null,
            canonicalKey = "dm:${id.lowercase()}"
        )
    }

    private fun parseBandcamp(rawUrl: String, host: String, uri: URI): ParsedLink? {
        val artist = host.removeSuffix(".bandcamp.com").takeIf { it.isNotBlank() && it != "daily" }
            ?: return null
        val segments = pathSegments(uri)
        if (segments.size < 2) return null
        val kind = segments[0].lowercase()
        if (kind != "track" && kind != "album") return null
        val slug = segments[1].takeIf { it.isNotBlank() } ?: return null

        return ParsedLink(
            rawUrl = rawUrl,
            platform = Platform.BANDCAMP,
            videoId = slug,
            playlistId = null,
            isPurePlaylist = false,
            isTikTokPhoto = false,
            isAudioOnly = true,
            singleVideoUrl = "https://$artist.bandcamp.com/$kind/$slug",
            playlistUrl = null,
            canonicalKey = "bc:$artist:$kind:$slug"
        )
    }
}
