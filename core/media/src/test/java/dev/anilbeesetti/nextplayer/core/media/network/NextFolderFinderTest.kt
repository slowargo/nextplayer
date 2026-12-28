package dev.anilbeesetti.nextplayer.core.media.network

import dev.anilbeesetti.nextplayer.core.model.NetworkConnection
import dev.anilbeesetti.nextplayer.core.model.NetworkFile
import dev.anilbeesetti.nextplayer.core.model.NetworkProtocol
import dev.anilbeesetti.nextplayer.core.model.Sort
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NextFolderFinderTest {
    private val nas = NetworkConnection(
        id = 3,
        name = "NAS",
        protocol = NetworkProtocol.SMB,
        host = "192.168.1.10",
        path = "Media",
    )
    private val byName = Sort(
        Sort.By.TITLE,
        Sort.Order.ASCENDING,
    )

    @Test
    fun `continues with the sorted videos of the next folder that has any`() = runBlocking {
        val server = FakeServer(
            "剧/第10季/1.mkv",
            "剧/第1季/1.mkv",
            "剧/第2季/说明.txt",
            "剧/第2季/花絮/1.mkv",
            "剧/第3季/10.mkv",
            "剧/第3季/2.mkv",
            "剧/第3季/2.srt",
        )

        assertEquals(
            listOf(
                "剧/第3季/2.mkv",
                "剧/第3季/10.mkv",
            ),
            next(
                server,
                "剧/第1季/1.mkv",
            ),
        )
        assertFalse(server.isConnected())
    }

    @Test
    fun `follows a descending order`() = runBlocking {
        val server = FakeServer(
            "a/1.mkv",
            "b/1.mkv",
            "b/2.mkv",
            "c/1.mkv",
        )

        assertEquals(
            listOf(
                "b/2.mkv",
                "b/1.mkv",
            ),
            next(
                server,
                "c/1.mkv",
                byName.copy(order = Sort.Order.DESCENDING),
            ),
        )
    }

    @Test
    fun `stops after the last folder and at the top of the share`() = runBlocking {
        val server = FakeServer(
            "0.mkv",
            "a/x/1.mkv",
            "b/1.mkv",
        )

        for (last in listOf(
            "0.mkv",
            "a/x/1.mkv",
            "b/1.mkv",
        )) {
            assertEquals(
                last,
                emptyList<String>(),
                next(
                    server,
                    last,
                ),
            )
        }
    }

    @Test
    fun `skips an unreadable folder but does not call it the end`() = runBlocking {
        val server = FakeServer(
            "a/1.mkv",
            "b/1.mkv",
            "c/1.mkv",
            unreadable = "b",
        )

        assertEquals(
            listOf("c/1.mkv"),
            next(
                server,
                "a/1.mkv",
            ),
        )
        assertNull(
            next(
                FakeServer(
                    "a/1.mkv",
                    "b/1.mkv",
                    unreadable = "b",
                ),
                "a/1.mkv",
            ),
        )
    }

    @Test
    fun `an unreachable server gives no answer`() = runBlocking {
        assertNull(
            next(
                FakeServer(
                    "a/1.mkv",
                    "b/1.mkv",
                    reachable = false,
                ),
                "a/1.mkv",
            ),
        )
    }

    @Test
    fun `a server that does not answer is given up on and disconnected later`() =
        runBlocking<Unit> {
            val answer = CountDownLatch(1)
            val server = FakeServer(
                "a/1.mkv",
                "b/1.mkv",
                beforeListing = { answer.await() },
            )

            withTimeout(5.seconds) {
                assertNull(
                    next(
                        server,
                        "a/1.mkv",
                    ),
                )
            }

            answer.countDown()
            withTimeout(5.seconds) { while (server.isConnected()) delay(10.milliseconds) }
        }

    private suspend fun next(server: FakeServer, path: String, sort: Sort = byName): List<String>? =
        NextFolderFinder(
            resolver = { id -> nas.takeIf { it.id == id } },
            clientFactory = { server },
        ).apply { lookupTimeout = 1.seconds }.find(
            NetworkUri.build(
                nas,
                path,
            ),
            sort,
        )?.map {
            assertEquals(
                nas.id,
                NetworkUri.connectionIdOf(it),
            )
            NetworkUri.filePathOf(
                it,
                nas.protocol,
            )
        }

    private class FakeServer(
        private vararg val files: String,
        private val reachable: Boolean = true,
        private val unreadable: String? = null,
        private val beforeListing: () -> Unit = {},
    ) : NetworkClient {
        @Volatile
        private var connected = false

        override val rootPath = ""

        override suspend fun connect(): Result<Unit> {
            connected = reachable
            return if (reachable) Result.success(Unit) else Result.failure(IOException("offline"))
        }

        override suspend fun disconnect() {
            connected = false
        }

        override fun isConnected() = connected

        override suspend fun listFiles(path: String): Result<List<NetworkFile>> {
            beforeListing()
            if (path == unreadable) return Result.failure(IOException("denied"))
            val prefix = if (path.isEmpty()) "" else "$path/"
            return Result.success(
                files.filter { it.startsWith(prefix) }
                    .map { it.removePrefix(prefix) }
                    .distinctBy { it.substringBefore('/') }
                    .map {
                        val name = it.substringBefore('/')
                        NetworkFile(
                            name = name,
                            path = "$prefix$name",
                            isDirectory = '/' in it,
                        )
                    },
            )
        }

        override suspend fun fileSize(path: String) = 0L

        override suspend fun openStream(path: String, offset: Long): InputStream =
            throw IOException("not used")
    }
}
