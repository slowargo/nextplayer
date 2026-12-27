package dev.anilbeesetti.nextplayer.core.common.extensions

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTextTest {
    private val text = "1\r\n00:00:01,000 --> 00:00:03,000\r\n你好，世界。今天我们去看电影吧\r\n"

    @Test
    fun `utf-8 is kept and its byte order mark dropped`() {
        assertEquals(
            text,
            text.toByteArray().decodeSubtitleText(),
        )
        assertEquals(
            text,
            "\uFEFF$text".toByteArray().decodeSubtitleText(),
        )
    }

    @Test
    fun `chinese encodings are detected`() {
        assertEquals(
            text,
            text.toByteArray(Charset.forName("GBK")).decodeSubtitleText(),
        )
        val traditional = text.replace(
            "今天我们去看电影吧",
            "今天我們去看電影吧，好不好？",
        )
        assertEquals(
            traditional,
            traditional.toByteArray(Charset.forName("Big5")).decodeSubtitleText(),
        )
    }

    @Test
    fun `short bilingual gbk subtitle is decoded`() {
        val bilingual = "1\n00:00:01,000 --> 00:00:02,000\n你好\nHello there\n\n" +
            "2\n00:00:03,000 --> 00:00:04,000\n我们走吧\nLet us go\n"
        assertEquals(
            bilingual,
            bilingual.toByteArray(Charset.forName("GBK")).decodeSubtitleText(),
        )
    }

    @Test
    fun `other languages are not mistaken for chinese`() {
        val samples = mapOf(
            "windows-1251" to "Привет, как дела? Сегодня мы пойдём в кино вместе с друзьями.",
            "windows-1252" to "Où êtes-vous allé cet été ? Déjà à la fenêtre, très fâché.",
            "TIS-620" to "สวัสดีครับ วันนี้เราจะไปดูหนังกันไหม ผมคิดว่าเรื่องนี้สนุกมาก",
            "EUC-KR" to "안녕하세요. 오늘 우리 영화 보러 갈까요? 저는 이 영화가 재미있어요.",
            "Shift_JIS" to "こんにちは。今日は映画を見に行きましょう。とても楽しいです。",
        )
        for ((charset, sample) in samples) {
            val bytes = sample.toByteArray(Charset.forName(charset))
            assertEquals(
                charset,
                sample,
                bytes.decodeSubtitleText(),
            )
        }
    }

    @Test
    fun `utf-16 with a byte order mark is detected`() {
        assertEquals(
            text,
            "\uFEFF$text".toByteArray(Charsets.UTF_16LE).decodeSubtitleText(),
        )
        assertEquals(
            text,
            "\uFEFF$text".toByteArray(Charsets.UTF_16BE).decodeSubtitleText(),
        )
    }

    @Test
    fun `explicit charset wins`() {
        val bytes = "é".toByteArray(Charsets.ISO_8859_1)
        assertEquals(
            "é",
            bytes.decodeSubtitleText(Charsets.ISO_8859_1),
        )
    }
}
