package dev.anilbeesetti.nextplayer.feature.player.extensions

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import dev.anilbeesetti.nextplayer.core.media.network.subtitleTags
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
            languageOf("movie.zh-CN.srt"),
        )
        assertEquals(
            "zh",
            languageOf("movie.chs&eng.ass"),
        )
        assertEquals(
            "zh",
            languageOf("movie.chi.srt"),
        )
        assertEquals(
            "eng",
            languageOf("movie.eng.srt"),
        )
        assertEquals(
            "en",
            languageOf("movie.en.srt"),
        )
        assertEquals(
            "en",
            languageOf("movie.en.forced.srt"),
        )
        assertEquals(
            "zh",
            languageOf("movie.chs.default.ass"),
        )
        assertEquals(
            "en",
            languageOf("movie.en.hi.srt"),
        )
        assertEquals(
            "hi",
            languageOf("movie.hi.srt"),
        )
        assertEquals(
            "de",
            languageOf("movie.ger.srt"),
        )
        assertEquals(
            "fr",
            languageOf("movie.fre.sdh.srt"),
        )
        assertEquals(
            "zh",
            languageOf("movie.简体&英文.ass"),
        )
        assertEquals(
            "ja",
            languageOf("movie.jp.srt"),
        )
        assertNull(languageOf("movie.forced.srt"))
        assertNull(languageOf("en.srt"))
        assertNull(languageOf("movie.srt"))
        assertNull(languageOf("movie.1080p.srt"))
    }

    @Test
    fun `configuration keeps the original uri as its id`() {
        val uri = "smb://nas/dir/Movie%20%231.chs.ASS?cid=3".toUri()
        val configuration = uri.toNetworkSubtitleConfiguration(
            videoName = "Movie #1.mkv",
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

    @Test
    fun `parts of the video name are not a language`() {
        assertNull(
            subtitleLanguage(
                subtitleTags(
                    "Movie.2020.KR.srt",
                    "Movie.2020.KR.mkv",
                ),
            ),
        )
        assertEquals(
            "en",
            subtitleLanguage(
                subtitleTags(
                    "Movie.2020.KR.en.srt",
                    "Movie.2020.KR.mkv",
                ),
            ),
        )
    }

    @Test
    fun `a forced subtitle has no language so that a preferred language does not choose it`() {
        val configuration = "smb://nas/Movie.en.forced.srt".toUri().toNetworkSubtitleConfiguration(
            videoName = "Movie.mkv",
            encoding = "",
            isSelected = false,
        )

        assertNull(configuration.language)
        assertEquals(
            "Movie.en.forced.srt",
            configuration.label,
        )
    }

    private fun languageOf(name: String) = subtitleLanguage(
        subtitleTags(
            name,
            "movie.mkv",
        ),
    )
}
