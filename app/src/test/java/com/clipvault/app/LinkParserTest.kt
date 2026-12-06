package com.clipvault.app

import com.clipvault.app.domain.LinkParser
import com.clipvault.app.domain.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkParserTest {

    @Test
    fun parsesStandardYouTubeWatchLinkAndStripsTracking() {
        val parsed = LinkParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=abc123&t=42s")
        assertNotNull(parsed)
        assertEquals(Platform.YOUTUBE, parsed!!.platform)
        assertEquals("dQw4w9WgXcQ", parsed.videoId)
        assertEquals("yt:dQw4w9WgXcQ", parsed.canonicalKey)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", parsed.singleVideoUrl)
        assertFalse(parsed.hasDownloadablePlaylist)
    }

    @Test
    fun parsesYoutuBeShortLinkInsideSharedText() {
        val parsed = LinkParser.parse("Mira este video increíble https://youtu.be/dQw4w9WgXcQ?si=xyz!")
        assertNotNull(parsed)
        assertEquals("yt:dQw4w9WgXcQ", parsed!!.canonicalKey)
        assertEquals(Platform.YOUTUBE, parsed.platform)
    }

    @Test
    fun parsesYouTubeShortsAndMusic() {
        val short = LinkParser.parse("https://youtube.com/shorts/AbCdEf12345?feature=share")
        assertNotNull(short)
        assertEquals(Platform.YOUTUBE_SHORTS, short!!.platform)
        assertEquals("https://www.youtube.com/shorts/AbCdEf12345", short.singleVideoUrl)

        val music = LinkParser.parse("https://music.youtube.com/watch?v=AbCdEf12345&si=zzz")
        assertNotNull(music)
        assertEquals(Platform.YOUTUBE_MUSIC, music!!.platform)
        assertEquals("https://music.youtube.com/watch?v=AbCdEf12345", music.singleVideoUrl)
        assertEquals(short.canonicalKey, music.canonicalKey)
    }

    @Test
    fun detectsDownloadablePlaylistAndIgnoresInfiniteRadioMix() {
        val withList = LinkParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890&index=3")
        assertNotNull(withList)
        assertTrue(withList!!.hasDownloadablePlaylist)
        assertFalse(withList.isPurePlaylist)
        assertEquals("https://www.youtube.com/playlist?list=PL1234567890", withList.playlistUrl)

        val pureList = LinkParser.parse("https://www.youtube.com/playlist?list=PL1234567890")
        assertNotNull(pureList)
        assertTrue(pureList!!.isPurePlaylist)
        assertEquals("ytpl:PL1234567890", pureList.canonicalKey)

        val radioMix = LinkParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ&start_radio=1")
        assertNotNull(radioMix)
        assertFalse(radioMix!!.hasDownloadablePlaylist)
    }

    @Test
    fun parsesTikTokFullShortAndPhotoLinks() {
        val full = LinkParser.parse("https://www.tiktok.com/@creator/video/7312345678901234567?is_from_webapp=1")
        assertNotNull(full)
        assertEquals(Platform.TIKTOK, full!!.platform)
        assertEquals("tt:7312345678901234567", full.canonicalKey)
        assertFalse(full.isTikTokPhoto)

        val short = LinkParser.parse("Checa esto https://vm.tiktok.com/ZM6AbCdEf/")
        assertNotNull(short)
        assertEquals(Platform.TIKTOK, short!!.platform)
        assertFalse(short.isTikTokPhoto)

        val photo = LinkParser.parse("https://www.tiktok.com/@creator/photo/7312345678909999999")
        assertNotNull(photo)
        assertTrue(photo!!.isTikTokPhoto)
    }

    @Test
    fun parsesExtraPlatformsWhenEnabledAndSkipsWhenCoreOnly() {
        val ig = LinkParser.parse("https://www.instagram.com/reel/C8AbCdEf123/?igsh=xyz", allowExtraPlatforms = true)
        assertNotNull(ig)
        assertEquals(Platform.INSTAGRAM, ig!!.platform)
        assertEquals("ig:C8AbCdEf123", ig.canonicalKey)
        assertNull(LinkParser.parse("https://www.instagram.com/reel/C8AbCdEf123/", allowExtraPlatforms = false))

        val x = LinkParser.parse("Mira https://x.com/user_test/status/1800123456789012345?s=20", allowExtraPlatforms = true)
        assertNotNull(x)
        assertEquals(Platform.TWITTER, x!!.platform)
        assertEquals("x:1800123456789012345", x.canonicalKey)

        val fb = LinkParser.parse("https://fb.watch/abcXYZ123/", allowExtraPlatforms = true)
        assertNotNull(fb)
        assertEquals(Platform.FACEBOOK, fb!!.platform)

        val sc = LinkParser.parse("https://soundcloud.com/artist-name/track-name", allowExtraPlatforms = true)
        assertNotNull(sc)
        assertEquals(Platform.SOUNDCLOUD, sc!!.platform)
        assertTrue(sc.isAudioOnly)
        assertNull(LinkParser.parse("https://soundcloud.com/discover/sets", allowExtraPlatforms = true))

        val tw = LinkParser.parse("https://clips.twitch.tv/CoolClipSlug123", allowExtraPlatforms = true)
        assertNotNull(tw)
        assertEquals(Platform.TWITCH, tw!!.platform)
        assertEquals("tw:clip:CoolClipSlug123", tw.canonicalKey)

        val rd = LinkParser.parse("https://www.reddit.com/r/androiddev/comments/1abc2de/cool_post/", allowExtraPlatforms = true)
        assertNotNull(rd)
        assertEquals(Platform.REDDIT, rd!!.platform)
        assertTrue(rd.supportsPhotoExtract)

        val rdImg = LinkParser.parse("https://i.redd.it/abc123def.jpg", allowExtraPlatforms = true)
        assertNotNull(rdImg)
        assertTrue(rdImg!!.isDirectImage)

        val pin = LinkParser.parse("https://es.pinterest.com/pin/1234567890123456/", allowExtraPlatforms = true)
        assertNotNull(pin)
        assertEquals(Platform.PINTEREST, pin!!.platform)
        assertTrue(pin.supportsPhotoExtract)

        val vm = LinkParser.parse("https://vimeo.com/987654321", allowExtraPlatforms = true)
        assertNotNull(vm)
        assertEquals(Platform.VIMEO, vm!!.platform)
        assertEquals("vm:987654321", vm.canonicalKey)

        val dm = LinkParser.parse("https://dai.ly/x8abcde", allowExtraPlatforms = true)
        assertNotNull(dm)
        assertEquals(Platform.DAILYMOTION, dm!!.platform)

        val bc = LinkParser.parse("https://artistname.bandcamp.com/track/great-song", allowExtraPlatforms = true)
        assertNotNull(bc)
        assertEquals(Platform.BANDCAMP, bc!!.platform)
        assertTrue(bc.isAudioOnly)
    }

    @Test
    fun rejectsUnsupportedDomainsAndBareHomepages() {
        assertNull(LinkParser.parse("https://www.google.com/search?q=test"))
        assertNull(LinkParser.parse("https://www.youtube.com/"))
        assertNull(LinkParser.parse("https://www.tiktok.com/"))
        assertNull(LinkParser.parse("https://www.instagram.com/"))
        assertNull(LinkParser.parse("https://x.com/home"))
        assertNull(LinkParser.parse("hola mundo sin links"))
        assertNull(LinkParser.parse(""))
    }
}
