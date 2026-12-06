package com.clipvault.app

import com.clipvault.app.domain.ErrorMapper
import com.clipvault.app.domain.FilenameTemplate
import com.clipvault.app.domain.FilenameUtils
import com.clipvault.app.domain.Platform
import com.clipvault.app.engine.CookiesStore
import com.clipvault.app.engine.PublicImageEngine
import com.clipvault.app.engine.YoutubeDlEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameUtilsAndEngineTest {

    @Test
    fun sanitizesIllegalCharactersAndDeduplicates() {
        assertEquals("Mi Video 4K Test", FilenameUtils.sanitizeFileName("Mi:Video/4K*Test?<>|"))
        assertEquals("clipvault_media", FilenameUtils.sanitizeFileName("...   ///   ..."))

        val existing = setOf("cancion.mp3", "cancion (1).mp3")
        assertEquals("cancion (2).mp3", FilenameUtils.nextAvailableName("cancion", "mp3") { it in existing })
        assertEquals("nueva.mp4", FilenameUtils.nextAvailableName("nueva", ".MP4") { it in existing })
    }

    @Test
    fun formatsFilenameTemplatesWithoutDuplicatingAuthor() {
        assertEquals(
            "Cancion",
            FilenameUtils.formatExportBaseName(FilenameTemplate.TITLE, "Cancion", "Artista", Platform.YOUTUBE)
        )
        assertEquals(
            "Artista - Cancion",
            FilenameUtils.formatExportBaseName(FilenameTemplate.AUTHOR_TITLE, "Cancion", "Artista", Platform.YOUTUBE)
        )
        assertEquals(
            "Artista - Cancion",
            FilenameUtils.formatExportBaseName(FilenameTemplate.AUTHOR_TITLE, "Artista - Cancion", "Artista", Platform.YOUTUBE)
        )
        assertEquals(
            "Cancion - Artista",
            FilenameUtils.formatExportBaseName(FilenameTemplate.TITLE_AUTHOR, "Cancion", "Artista", Platform.SOUNDCLOUD)
        )
        assertEquals(
            "[TikTok] Clip Viral",
            FilenameUtils.formatExportBaseName(FilenameTemplate.PLATFORM_TITLE, "Clip Viral", "User", Platform.TIKTOK)
        )
    }

    @Test
    fun formatsBytesDurationAndEta() {
        assertEquals("1.5 MB", FilenameUtils.formatBytes(1_572_864L))
        assertEquals("3:05", FilenameUtils.formatDuration(185L))
        assertEquals("1:02:03", FilenameUtils.formatDuration(3723L))
        assertEquals("2m 15s", FilenameUtils.formatEta(135L))
    }

    @Test
    fun buildsTikTokNoWatermarkAndYouTubeSelectors() {
        val ttClean = YoutubeDlEngine.buildVideoFormatSelector(
            platform = Platform.TIKTOK,
            maxHeight = null,
            compatibleH264 = false,
            tiktokNoWatermark = true
        )
        assertTrue(ttClean.contains("format_id!*=download"))
        assertTrue(ttClean.contains("format_note!*=watermark"))
        assertTrue(ttClean.endsWith("/best"))

        val ttWithMark = YoutubeDlEngine.buildVideoFormatSelector(
            platform = Platform.TIKTOK,
            maxHeight = null,
            compatibleH264 = false,
            tiktokNoWatermark = false
        )
        assertTrue(ttWithMark.startsWith("best[format_id*=download]"))

        val ytMax = YoutubeDlEngine.buildVideoFormatSelector(
            platform = Platform.YOUTUBE,
            maxHeight = null,
            compatibleH264 = false,
            tiktokNoWatermark = true
        )
        assertTrue(ytMax.startsWith("bestvideo+bestaudio[acodec^=mp4a]"))

        val ytCompat = YoutubeDlEngine.buildVideoFormatSelector(
            platform = Platform.YOUTUBE,
            maxHeight = 1080,
            compatibleH264 = true,
            tiktokNoWatermark = true
        )
        assertTrue(ytCompat.contains("vcodec^=avc1"))
        assertTrue(ytCompat.contains("height<=1080"))
    }

    @Test
    fun mapsCommonYtDlpErrorsToFriendlySpanish() {
        val priv = ErrorMapper.map("ERROR: [youtube] xyz: Private video. Sign in if you've been granted access")
        assertTrue(priv.message.contains("privado", ignoreCase = true))
        assertFalse(priv.suggestEngineUpdate)

        val forbidden = ErrorMapper.map("ERROR: unable to download video data: HTTP Error 403: Forbidden")
        assertTrue(forbidden.suggestEngineUpdate)

        val drm = ErrorMapper.map("ERROR: This video is DRM protected")
        assertTrue(drm.message.contains("DRM"))
        assertFalse(drm.suggestEngineUpdate)

        val bot = ErrorMapper.map("ERROR: Sign in to confirm you're not a bot.")
        assertTrue(bot.message.contains("anti-bot", ignoreCase = true))

        val igEmpty = ErrorMapper.map("[Instagram] DfZ7SwyxpNs: Instagram sent an empty media response. Use --cookies")
        assertTrue(igEmpty.message.contains("cookies.txt", ignoreCase = true))
        assertTrue(igEmpty.suggestEngineUpdate)

        val noVid = ErrorMapper.map("ERROR: [Instagram] xyz: There is no video in this post")
        assertTrue(noVid.message.contains("Fotos", ignoreCase = true))
        assertFalse(noVid.suggestEngineUpdate)
    }

    @Test
    fun validatesNetscapeCookiesAndParsesOpenGraphAndViews() {
        val sampleCookies = """
            # Netscape HTTP Cookie File
            .instagram.com	TRUE	/	TRUE	1800000000	sessionid	dummy_value
            #HttpOnly_.instagram.com	TRUE	/	TRUE	1800000000	csrftoken	abc123
            invalid line
        """.trimIndent()
        assertEquals(2, CookiesStore.countValidEntries(sampleCookies))
        assertEquals(0, CookiesStore.countValidEntries("just plain text without tabs"))

        val html = """
            <meta property="og:title" content="Foto de prueba" />
            <meta property="og:image" content="https://cdn.example.com/photo.jpg?a=1&amp;b=2" />
            <meta property="twitter:image" content="https://static.cdninstagram.com/rsrc/logo.png" />
        """.trimIndent()
        val og = PublicImageEngine.parseOpenGraphFromHtml(html)
        assertEquals("Foto de prueba", og.title)
        assertEquals(listOf("https://cdn.example.com/photo.jpg?a=1&b=2"), og.imageUrls)

        assertEquals("12.4M vistas", FilenameUtils.formatViewCount(12_400_000L))
        assertEquals("8.5K vistas", FilenameUtils.formatViewCount(8_500L))
    }
}
