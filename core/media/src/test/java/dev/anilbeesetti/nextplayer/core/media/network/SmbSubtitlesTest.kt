package dev.anilbeesetti.nextplayer.core.media.network

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import dev.anilbeesetti.nextplayer.core.media.network.datasource.NetworkSessions
import dev.anilbeesetti.nextplayer.core.media.network.datasource.NextDataSourceFactory
import dev.anilbeesetti.nextplayer.core.model.NetworkConnection
import dev.anilbeesetti.nextplayer.core.model.NetworkFile
import dev.anilbeesetti.nextplayer.core.model.NetworkProtocol
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.charset.Charset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@UnstableApi
@RunWith(RobolectricTestRunner::class)
class SmbSubtitlesTest {
    private val nas = NetworkConnection(
        id = 3,
        name = "NAS",
        protocol = NetworkProtocol.SMB,
        host = "192.168.1.10",
        path = "Media",
    )

    @Test
    fun `matches exact names first and then tagged names`() {
        assertEquals(
            listOf(
                "Movie.srt",
                "movie.chs.ASS",
                "Movie.zh-CN.srt",
            ),
            match(
                "Movie.mkv",
                "Movie.zh-CN.srt",
                "movie.chs.ASS",
                "Movie.srt",
                "Movie.nfo",
                "Movies.srt",
                "Other.srt",
            ),
        )
    }

    @Test
    fun `forced subtitles come last because they skip most of the dialogue`() {
        assertEquals(
            listOf(
                "a.zh.srt",
                "a.chs_forced.srt",
                "a.en.FORCED.srt",
            ),
            match(
                "a.mkv",
                "a.en.FORCED.srt",
                "a.zh.srt",
                "a.chs_forced.srt",
            ),
        )
        assertEquals(
            listOf(
                "The.Forced.en.srt",
                "The.Forced.en.forced.srt",
            ),
            match(
                "The.Forced.mkv",
                "The.Forced.en.forced.srt",
                "The.Forced.en.srt",
            ),
        )
        assertEquals(
            listOf("a.forced.srt"),
            match(
                "a.mkv",
                "a.forced.srt",
            ),
        )
    }

    @Test
    fun `leaves subtitles of a longer video name to that video`() {
        val files = arrayOf(
            "Show.mkv",
            "Show.E01.mkv",
            "Show.srt",
            "Show.E01.srt",
            "Show.E01.en.srt",
        )
        assertEquals(
            listOf("Show.srt"),
            match(
                "Show.mkv",
                *files,
            ),
        )
        assertEquals(
            listOf(
                "Show.E01.srt",
                "Show.E01.en.srt",
            ),
            match(
                "Show.E01.mkv",
                *files,
            ),
        )
    }

    @Test
    fun `lists each folder once and keeps the connection id and special characters`() =
        runBlocking<Unit> {
            val server = FakeServer(
                "电影/第1集 #1.mkv" to ByteArray(0),
                "电影/第1集 #1.zh.srt" to ByteArray(0),
                "电影/第2集.mkv" to ByteArray(0),
            )
            val first = NetworkUri.build(
                nas,
                "电影/第1集 #1.mkv",
            )
            val second = NetworkUri.build(
                nas,
                "电影/第2集.mkv",
            )

            val found = finder(server).find(
                listOf(
                    first,
                    second,
                ),
            )

            assertEquals(
                mapOf(
                    first to listOf(
                        NetworkUri.build(
                            nas,
                            "电影/第1集 #1.zh.srt",
                        ),
                    ),
                ),
                found,
            )
            assertEquals(
                listOf("电影"),
                server.listed,
            )
        }

    @Test
    fun `finds subtitles at the share root and for uris without a saved connection`() =
        runBlocking<Unit> {
            val server = FakeServer(
                "a.mkv" to ByteArray(0),
                "a.srt" to ByteArray(0),
            )
            val saved = NetworkUri.build(
                nas,
                "a.mkv",
            )
            val adHoc = "smb://user:pw@host/Media/a.mkv".toUri()

            val found = finder(server).find(
                listOf(
                    saved,
                    adHoc,
                ),
            )

            assertEquals(
                listOf(
                    NetworkUri.build(
                        nas,
                        "a.srt",
                    ),
                ),
                found[saved],
            )
            assertEquals(
                listOf("smb://user:pw@host/Media/a.srt".toUri()),
                found[adHoc],
            )
        }

    @Test
    fun `an unreachable server is tried once and yields nothing`() = runBlocking<Unit> {
        val server = FakeServer(reachable = false)
        val videos = listOf(
            "a/1.mkv",
            "b/2.mkv",
        ).map {
            NetworkUri.build(
                nas,
                it,
            )
        }

        assertTrue(finder(server).find(videos).isEmpty())
        assertEquals(
            1,
            server.connects,
        )
    }

    @Test
    fun `other protocols are not looked up`() = runBlocking<Unit> {
        val server = FakeServer()
        assertTrue(finder(server).find(listOf("ftp://host/a.mkv".toUri())).isEmpty())
        assertEquals(
            0,
            server.connects,
        )
    }

    @Test
    fun `player reads a gbk subtitle as utf-8 and other files untouched`() {
        val text = "1\n00:00:01,000 --> 00:00:03,000\n你好，世界。今天我们去看电影吧\n"
        val gbk = text.toByteArray(Charset.forName("GBK"))
        val server = FakeServer("a.srt" to gbk)
        val uri = NetworkUri.build(
            nas,
            "a.srt",
        )

        assertEquals(
            text,
            String(
                read(
                    server,
                    uri.asNetworkSubtitle(),
                ),
            ),
        )
        assertEquals(
            text,
            String(
                read(
                    server,
                    uri.asNetworkSubtitle(encoding = "GBK"),
                ),
            ),
        )
        assertEquals(
            text.drop(2),
            String(
                read(
                    server,
                    uri.asNetworkSubtitle(),
                    position = 2,
                ),
            ),
        )
        assertTrue(
            gbk.contentEquals(
                read(
                    server,
                    uri,
                ),
            ),
        )
    }

    @Test
    fun `a server that does not answer only delays playback until the timeout`() =
        runBlocking<Unit> {
            val answer = CountDownLatch(1)
            val server = FakeServer(
                "a.mkv" to ByteArray(0),
                beforeListing = { answer.await() },
            )
            val finder = finder(server).apply { lookupTimeout = 200.milliseconds }

            val found = withTimeout(5.seconds) {
                finder.find(
                    listOf(
                        NetworkUri.build(
                            nas,
                            "a.mkv",
                        ),
                    ),
                )
            }

            assertEquals(
                emptyMap<Uri, List<Uri>>(),
                found,
            )
            answer.countDown()
            withTimeout(5.seconds) { while (server.isConnected()) delay(10.milliseconds) }
        }

    @Test
    fun `logins of cancelled loads are skipped`() = runBlocking<Unit> {
        val firstLogin = CountDownLatch(1)
        val started = CountDownLatch(1)
        val server = FakeServer(
            reachable = false,
            beforeConnecting = {
                started.countDown()
                firstLogin.await()
            },
        )
        val sessions = NetworkSessions(
            resolver = { nas },
            clientFactory = { server },
        )
        val uri = NetworkUri.build(
            nas,
            "a.mkv",
        )

        val loads = List(5) { launch(Dispatchers.IO) { runCatching { sessions.target(uri) } } }
        started.await()
        delay(200.milliseconds)
        loads.forEach { it.cancel() }
        firstLogin.countDown()
        withTimeout(5.seconds) { sessions.release() }

        assertEquals(
            1,
            server.connects,
        )
    }

    @Test
    fun `a cancelled subtitle read is not repeated`() {
        var reads = 0
        val server = FakeServer(
            "a.srt" to ByteArray(0),
            beforeReading = {
                reads++
                throw IOException(ExecutionException(InterruptedException()))
            },
        )

        val error = runCatching {
            read(
                server,
                NetworkUri.build(
                    nas,
                    "a.srt",
                ).asNetworkSubtitle(),
            )
        }.exceptionOrNull()

        assertTrue(
            "$error",
            error is InterruptedIOException,
        )
        assertEquals(
            1,
            reads,
        )
    }

    @Test
    fun `an unreadable subtitle is served empty so that the video still plays`() {
        val server = FakeServer("a.mkv" to byteArrayOf(1))

        assertEquals(
            "",
            String(
                read(
                    server,
                    NetworkUri.build(
                        nas,
                        "a.srt",
                    ).asNetworkSubtitle(),
                ),
            ),
        )
        val ass = String(
            read(
                server,
                NetworkUri.build(
                    nas,
                    "a.ass",
                ).asNetworkSubtitle(),
            ),
        )
        assertTrue(
            ass,
            ass.startsWith("[Script Info]") && "Dialogue:" !in ass,
        )
    }

    private fun match(video: String, vararg names: String): List<String> = subtitlesFor(
        video,
        names.map {
            NetworkFile(
                name = it,
                path = it,
                isDirectory = false,
            )
        },
    ).map { it.name }

    private fun finder(server: FakeServer) = SmbSubtitleFinder(
        resolver = { id -> nas.takeIf { it.id == id } },
        clientFactory = { server },
    )

    private fun read(server: FakeServer, uri: Uri, position: Long = 0): ByteArray {
        val source = NextDataSourceFactory(
            RuntimeEnvironment.getApplication(),
            NetworkSessions(
                resolver = { nas },
                clientFactory = { server },
            ),
        ).createDataSource()
        source.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
        val result = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(7)
        while (true) {
            val count = source.read(
                buffer,
                0,
                buffer.size,
            )
            if (count == C.RESULT_END_OF_INPUT) break
            result.write(
                buffer,
                0,
                count,
            )
        }
        source.close()
        return result.toByteArray()
    }

    private class FakeServer(
        vararg files: Pair<String, ByteArray>,
        private val reachable: Boolean = true,
        private val beforeConnecting: () -> Unit = {},
        private val beforeListing: () -> Unit = {},
        private val beforeReading: () -> Unit = {},
    ) : NetworkClient {
        private val files = files.toMap()

        @Volatile
        private var connected = false
        val listed = mutableListOf<String>()
        var connects = 0

        override val rootPath = ""

        override suspend fun connect(): Result<Unit> {
            connects++
            beforeConnecting()
            connected = reachable
            return if (reachable) Result.success(Unit) else Result.failure(IOException("offline"))
        }

        override suspend fun disconnect() {
            connected = false
        }

        override fun isConnected() = connected

        override suspend fun listFiles(path: String): Result<List<NetworkFile>> {
            beforeListing()
            listed += path
            return Result.success(
                files.keys.filter {
                    it.substringBeforeLast(
                        '/',
                        "",
                    ) == path
                }.map {
                    NetworkFile(
                        it.substringAfterLast('/'),
                        it,
                        isDirectory = false,
                    )
                },
            )
        }

        override suspend fun fileSize(path: String) = files.getValue(path).size.toLong()

        override suspend fun openStream(path: String, offset: Long): InputStream {
            beforeReading()
            return files.getValue(path).inputStream().apply { skip(offset) }
        }
    }
}
