package dev.anilbeesetti.nextplayer.core.common.extensions

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import org.mozilla.universalchardet.UniversalDetector

/**
 * Decodes a subtitle file. Without an explicit [charset], valid UTF-8 is kept as is and anything
 * else is detected, falling back to GB18030 when the detector has no answer.
 */
fun ByteArray.decodeSubtitleText(charset: Charset? = null): String {
    val text = when {
        charset != null -> String(
            this,
            charset,
        )

        else -> decodeUtf8OrNull() ?: String(
            this,
            detectSubtitleCharset(),
        )
    }
    return text.removePrefix("\uFEFF")
}

private fun ByteArray.decodeUtf8OrNull(): String? {
    // Leave UTF-16 to the detector, which recognises the byte order mark.
    if (hasUtf16ByteOrderMark()) return null
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this)).toString()
    } catch (_: CharacterCodingException) {
        null
    }
}

private fun ByteArray.hasUtf16ByteOrderMark(): Boolean = size >= 2 &&
    (
        (this[0] == 0xFF.toByte() && this[1] == 0xFE.toByte()) ||
            (this[0] == 0xFE.toByte() && this[1] == 0xFF.toByte())
        )

private fun ByteArray.detectSubtitleCharset(): Charset {
    val detected = UniversalDetector(null).run {
        handleData(
            this@detectSubtitleCharset,
            0,
            size,
        )
        dataEnd()
        detectedCharset
    }
    val charset = detected?.let { runCatching { Charset.forName(it) }.getOrNull() }
        ?: return GB18030
    // Short Chinese files are easily mistaken for a single-byte encoding such as Thai.
    val isSingleByte = charset.canEncode() && charset.newEncoder().maxBytesPerChar() == 1f
    return if (isSingleByte && looksLikeGbk()) GB18030 else charset
}

/** Whether nearly all non-ASCII text is common Chinese characters or punctuation in GBK. */
private fun ByteArray.looksLikeGbk(): Boolean {
    var common = 0
    var total = 0
    var index = 0
    while (index < size) {
        val lead = this[index].toInt() and 0xFF
        if (lead < 0x80) {
            index++
            continue
        }
        val trail = if (index + 1 < size) this[index + 1].toInt() and 0xFF else 0
        total++
        // GB2312 rows: 0xA1 and 0xA3 are punctuation, 0xB0-0xD7 the most used characters.
        if (trail >= 0xA1 && (lead == 0xA1 || lead == 0xA3 || lead in 0xB0..0xD7)) common++
        index += 2
    }
    return total > 0 && common >= total * 0.9
}

private val GB18030: Charset = Charset.forName("GB18030")
