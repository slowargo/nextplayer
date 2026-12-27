package dev.anilbeesetti.nextplayer.core.media.network.datasource

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import dev.anilbeesetti.nextplayer.core.common.Logger
import dev.anilbeesetti.nextplayer.core.common.extensions.decodeSubtitleText
import dev.anilbeesetti.nextplayer.core.media.network.networkSubtitleEncoding
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.charset.Charset
import kotlinx.coroutines.runBlocking

/** Reads a whole subtitle file over the network and serves it as UTF-8, or empty if unreadable. */
@UnstableApi
internal class NetworkSubtitleDataSource(private val sessions: NetworkSessions) :
    BaseDataSource(true) {

    private var uri: Uri? = null
    private var data = ByteArray(0)
    private var position = 0
    private var remaining = 0
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        data = readSubtitle(uri = dataSpec.uri)

        position = dataSpec.position.coerceAtMost(data.size.toLong()).toInt()
        remaining = data.size - position
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            remaining = minOf(
                remaining.toLong(),
                dataSpec.length,
            ).toInt()
        }
        opened = true
        transferStarted(dataSpec)
        return remaining.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0) return C.RESULT_END_OF_INPUT
        val count = minOf(
            length,
            remaining,
        )
        data.copyInto(
            buffer,
            offset,
            position,
            position + count,
        )
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        data = ByteArray(0)
        remaining = 0
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    /**
     * An unreadable subtitle must not stop its video from playing, because the player prepares some
     * formats together with the video. After a second attempt it is replaced by an empty one.
     */
    private fun readSubtitle(uri: Uri): ByteArray {
        repeat(times = 2) {
            try {
                return readAsUtf8(uri = uri)
            } catch (e: Exception) {
                // The player no longer wants the subtitle, so do not connect again for it.
                if (Thread.currentThread().isInterrupted ||
                    generateSequence<Throwable>(e) { it.cause }.any { it is InterruptedException }
                ) {
                    throw InterruptedIOException().apply { initCause(e) }
                }
                Logger.logError(
                    tag = "NetworkSubtitle",
                    message = "Could not read a subtitle: ${e.javaClass.simpleName}",
                )
            }
        }
        return emptySubtitle(uri = uri).toByteArray()
    }

    private fun readAsUtf8(uri: Uri): ByteArray {
        val charset = uri.networkSubtitleEncoding
            .takeIf { it.isNotEmpty() && Charset.isSupported(it) }
            ?.let { Charset.forName(it) }
        return runBlocking {
            val target = sessions.target(uri)
            target.client.openStream(target.filePath).use { it.readLimited() }
        }.decodeSubtitleText(charset).toByteArray()
    }

    /** The smallest document without cues that the parser for this format accepts. */
    private fun emptySubtitle(uri: Uri): String =
        when (uri.lastPathSegment.orEmpty().substringAfterLast('.').lowercase()) {
            "ass", "ssa" ->
                "[Script Info]\nScriptType: v4.00+\n\n[Events]\n" +
                    "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n"

            "vtt" -> "WEBVTT\n\n"

            "ttml" -> "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body/></tt>"

            else -> ""
        }

    private fun InputStream.readLimited(): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = read(buffer)
            if (count == -1) return output.toByteArray()
            output.write(
                buffer,
                0,
                count,
            )
            if (output.size() > MAX_SUBTITLE_BYTES) throw IOException("Subtitle file is too large")
        }
    }

    private companion object {
        const val MAX_SUBTITLE_BYTES = 32 * 1024 * 1024
    }
}
