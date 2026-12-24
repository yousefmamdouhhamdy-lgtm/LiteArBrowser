package com.litebrowser.ar

import com.litebrowser.ar.net.DataSaverBlocker
import com.litebrowser.ar.translate.SubtitleFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCoreTest {

    @Test
    fun blockerBlocksAdsAndTrackersButPreservesVideoCdns() {
        assertTrue(DataSaverBlocker.shouldBlockHost("pagead2.googlesyndication.com"))
        assertTrue(DataSaverBlocker.shouldBlockHost("stats.g.doubleclick.net"))
        assertTrue(DataSaverBlocker.shouldBlockHost("www.google-analytics.com"))
        assertTrue(DataSaverBlocker.shouldBlockHost("cdn.taboola.com"))
        assertTrue(DataSaverBlocker.shouldBlockHost("analytics.example.com"))

        assertFalse(DataSaverBlocker.shouldBlockHost("rr3---sn-4g5ednss.googlevideo.com"))
        assertFalse(DataSaverBlocker.shouldBlockHost("i.ytimg.com"))
        assertFalse(DataSaverBlocker.shouldBlockHost("m.youtube.com"))
        assertFalse(DataSaverBlocker.shouldBlockHost("player.vimeocdn.com"))
        assertFalse(DataSaverBlocker.shouldBlockHost("en.m.wikipedia.org"))
    }

    @Test
    fun imageUrlDetectionHandlesQueryStringsAndFragments() {
        assertTrue(DataSaverBlocker.isImageUrl("/assets/photo.WEBP?w=800&q=80"))
        assertTrue(DataSaverBlocker.isImageUrl("/img/banner.jpg#top"))
        assertFalse(DataSaverBlocker.isImageUrl("/video/stream.m3u8"))
        assertFalse(DataSaverBlocker.isImageUrl("/api/captions.vtt"))
    }

    @Test
    fun subtitleFilterCleansNoiseAndSkipsArabic() {
        assertNull(SubtitleFilter.cleanForTranslation("[Music]"))
        assertNull(SubtitleFilter.cleanForTranslation("♪ ♪"))
        assertNull(SubtitleFilter.cleanForTranslation("(applause)"))
        assertNull(SubtitleFilter.cleanForTranslation("مرحبا بكم في هذا الفيديو"))
        assertNull(SubtitleFilter.cleanForTranslation("12345 !!!"))

        assertEquals(
            "Welcome to our tutorial today.",
            SubtitleFilter.cleanForTranslation("<i>[Music]</i>  Welcome to our\ntutorial today. ♪")
        )
    }

    @Test
    fun arabicLanguageDetectorIdentifiesScripts() {
        assertTrue(SubtitleFilter.isPredominantlyArabic("ترجمة عربية كاملة"))
        assertFalse(SubtitleFilter.isPredominantlyArabic("Hello world from YouTube"))
        assertFalse(SubtitleFilter.isPredominantlyArabic("Learn CSS and HTML"))
    }
}
