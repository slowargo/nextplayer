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
