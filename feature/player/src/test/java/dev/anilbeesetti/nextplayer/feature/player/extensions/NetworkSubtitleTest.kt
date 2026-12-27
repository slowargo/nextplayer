package dev.anilbeesetti.nextplayer.feature.player.extensions

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NetworkSubtitleTest {
    @Test
    fun `reads the language from the file name`() {
        assertEquals(
            "zh",
            subtitleLanguage("movie.zh-CN.srt"),
        )
        assertEquals(
            "zh",
            subtitleLanguage("movie.chs&eng.ass"),
        )
        assertEquals(
            "zh",
            subtitleLanguage("movie.chi.srt"),
        )
        assertEquals(
            "eng",
            subtitleLanguage("movie.eng.srt"),
        )
        assertEquals(
            "en",
            subtitleLanguage("movie.en.srt"),
        )
        assertEquals(
            "en",
            subtitleLanguage("movie.en.forced.srt"),
        )
        assertEquals(
            "zh",
            subtitleLanguage("movie.chs.default.ass"),
        )
        assertEquals(
            "en",
            subtitleLanguage("movie.en.hi.srt"),
        )
        assertEquals(
            "hi",
            subtitleLanguage("movie.hi.srt"),
        )
        assertEquals(
            "de",
            subtitleLanguage("movie.ger.srt"),
        )
        assertEquals(
            "fr",
            subtitleLanguage("movie.fre.sdh.srt"),
        )
        assertEquals(
            "zh",
            subtitleLanguage("movie.简体&英文.ass"),
        )
        assertEquals(
            "ja",
            subtitleLanguage("movie.jp.srt"),
        )
        assertNull(subtitleLanguage("movie.forced.srt"))
        assertNull(subtitleLanguage("en.srt"))
        assertNull(subtitleLanguage("movie.srt"))
        assertNull(subtitleLanguage("movie.1080p.srt"))
    }

    @Test
    fun `configuration keeps the original uri as its id`() {
        val uri = "smb://nas/dir/Movie%20%231.chs.ASS?cid=3".toUri()
        val configuration = uri.toNetworkSubtitleConfiguration(
            encoding = "",
            isSelected = true,
        )

        assertEquals(
            uri.toString(),
            configuration.id,
        )
        assertEquals(
            "$uri#subtitle",
            configuration.uri.toString(),
        )
        assertEquals(
            MimeTypes.TEXT_SSA,
            configuration.mimeType,
        )
        assertEquals(
            "Movie #1.chs.ASS",
            configuration.label,
        )
        assertEquals(
            "zh",
            configuration.language,
        )
        assertEquals(
            C.SELECTION_FLAG_DEFAULT,
            configuration.selectionFlags,
        )
    }
}
