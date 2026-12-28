package dev.anilbeesetti.nextplayer.core.media.network.clients

import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import dev.anilbeesetti.nextplayer.core.model.NetworkConnection
import dev.anilbeesetti.nextplayer.core.model.NetworkFile
import dev.anilbeesetti.nextplayer.core.model.NetworkProtocol
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class SmbClientTest {

    @Test
    fun `blank SMB credentials authenticate as a guest`() = runBlocking {
        val server = TestServer()
        val client = server.client(path = "Media")

        client.connect().getOrThrow()

        val authentication = ArgumentCaptor.forClass(AuthenticationContext::class.java)
        verify(server.connection).authenticate(authentication.capture())
        assertTrue(authentication.value.isGuest)
        client.disconnect()
    }

    @Test
    fun `rejected guest login retries with anonymous authentication`() = runBlocking {
        val server = TestServer()
        val client = server.client(path = "Media")
        val rejection = SMBApiException(
            NtStatus.STATUS_LOGON_FAILURE.value,
            SMB2MessageCommandCode.SMB2_SESSION_SETUP,
            "Guest login rejected",
            null,
        )
        `when`(
            server.connection.authenticate(any()),
        ).thenThrow(rejection).thenReturn(server.session)

        client.connect().getOrThrow()

        val authentication = ArgumentCaptor.forClass(AuthenticationContext::class.java)
        verify(
            server.connection,
            times(2),
        ).authenticate(authentication.capture())
        assertTrue(authentication.allValues[0].isGuest)
        assertTrue(authentication.allValues[1].isAnonymous)
        verify(server.share).list("")
        client.disconnect()
    }

    @Test
    fun `rejected named login does not retry anonymously`() = runBlocking {
        val server = TestServer()
        val client = server.client(
            path = "Media",
            username = "alice",
        )
        val rejection = SMBApiException(
            NtStatus.STATUS_LOGON_FAILURE.value,
            SMB2MessageCommandCode.SMB2_SESSION_SETUP,
            "Login rejected",
            null,
        )
        `when`(server.connection.authenticate(any())).thenThrow(rejection)

        assertEquals(
            rejection,
            client.connect().exceptionOrNull(),
        )

        val authentication = ArgumentCaptor.forClass(AuthenticationContext::class.java)
        verify(server.connection).authenticate(authentication.capture())
        assertEquals(
            "alice",
            authentication.value.username,
        )
        verify(server.connection).close()
    }

    @Test
    fun `server root reaches connection test instead of rejecting the path`() = runBlocking {
        val port = ServerSocket(0).use { it.localPort }
        val client = SmbClient(
            connection = NetworkConnection(
                name = "Server root",
                protocol = NetworkProtocol.SMB,
                host = "127.0.0.1",
                port = port,
                path = "/",
            ),
        )

        try {
            val result = client.connect()

            assertTrue(
                "The unavailable server should fail the connection test",
                result.isFailure,
            )
            assertFalse(
                "SMB server root must not fail local path validation: ${result.exceptionOrNull()}",
                result.exceptionOrNull() is IllegalArgumentException,
            )
            assertTrue(
                "The failure must come from the network: ${result.exceptionOrNull()}",
                result.exceptionOrNull() is IOException,
            )
            assertFalse(client.isConnected())
        } finally {
            client.disconnect()
        }
    }

    @Test
    fun `server root connects and lists shares as folders`() = runBlocking {
        val server = TestServer()
        val shares = listOf(
            NetworkFile(
                name = "Media",
                path = "Media",
                isDirectory = true,
            ),
            NetworkFile(
                name = "Other",
                path = "Other",
                isDirectory = true,
            ),
        )
        val client = server.client(path = "/") { shares }

        assertTrue(client.connect().isSuccess)
        assertTrue(client.isConnected())
        assertEquals(
            shares,
            client.listFiles(client.rootPath).getOrThrow(),
        )
        verify(
            server.session,
            never(),
        ).connectShare("")
        client.disconnect()
        verify(server.session).close()
        verify(server.connection).close()
        verify(server.smbClient).close()
        assertFalse(client.isConnected())
    }

    @Test
    fun `failed share enumeration fails connection test and releases resources`() = runBlocking {
        val server = TestServer()
        val error = IOException("Share enumeration denied")
        val client = server.client(path = "/") { throw error }

        assertEquals(
            error,
            client.connect().exceptionOrNull(),
        )
        assertFalse(client.isConnected())
        verify(server.session).close()
        verify(server.connection).close()
        verify(server.smbClient).close()
    }

    @Test
    fun `server root browses nested folders with share-qualified file paths`() = runBlocking {
        val server = TestServer()
        val file = mock(FileIdBothDirectoryInformation::class.java)
        `when`(file.fileName).thenReturn("clip.mp4")
        `when`(file.endOfFile).thenReturn(123L)
        `when`(server.share.list("folder\\nested")).thenReturn(listOf(element = file))
        val client = server.client(path = "/")
        assertTrue(client.connect().isSuccess)

        val files = client.listFiles(path = "Media/folder/nested").getOrThrow()

        assertEquals(
            listOf(
                element = NetworkFile(
                    name = "clip.mp4",
                    path = "Media/folder/nested/clip.mp4",
                    isDirectory = false,
                    size = 123L,
                ),
            ),
            files,
        )
        verify(server.session).connectShare("Media")
        verify(server.share).list("folder\\nested")
        client.disconnect()
    }

    @Test
    fun `server root reads size and stream from the selected share at the requested offset`() =
        runBlocking {
            val server = TestServer()
            val file = mock(
                com.hierynomus.smbj.share.File::class.java,
                RETURNS_DEEP_STUBS,
            )
            `when`(file.fileInformation.standardInformation.endOfFile).thenReturn(123L)
            `when`(
                server.share.openFile(
                    anyString(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                ),
            ).thenReturn(file)
            `when`(
                file.read(
                    any(ByteArray::class.java),
                    eq(4L),
                    anyInt(),
                    anyInt(),
                ),
            ).thenAnswer { call ->
                val buffer = call.getArgument<ByteArray>(0)
                buffer[0] = 4
                buffer[1] = 5
                2
            }
            val client = server.client(path = "/")
            assertTrue(client.connect().isSuccess)

            assertEquals(
                123L,
                client.fileSize(path = "Media/folder/clip.mp4"),
            )
            client.openStream(
                path = "Media/folder/clip.mp4",
                offset = 4L,
            ).use { stream ->
                assertEquals(
                    4,
                    stream.read(),
                )
                assertEquals(
                    5,
                    stream.read(),
                )
            }

            verify(
                server.session,
                times(2),
            ).connectShare("Media")
            verify(
                server.share,
                times(2),
            ).openFile(
                eq("folder\\clip.mp4"),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
            verify(
                file,
                times(2),
            ).closeNoWait()
            client.disconnect()
        }

    @Test
    fun `size and stream come from a single open file`() = runBlocking {
        val server = TestServer()
        val file = sizedFile(size = 123L)
        server.opens(file)
        `when`(
            file.read(
                any(ByteArray::class.java),
                eq(4L),
                anyInt(),
                anyInt(),
            ),
        ).thenAnswer { call ->
            call.getArgument<ByteArray>(0)[0] = 9
            1
        }
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        val opened = client.openSizedStream(
            path = "movie.mkv",
            offset = 4L,
        )

        assertEquals(
            123L,
            opened.fileSize,
        )
        assertEquals(
            9,
            opened.stream.read(),
        )
        verify(
            file,
            never(),
        ).closeNoWait()
        opened.stream.close()
        server.verifyOpens(count = 1)
        verify(
            file,
            times(1),
        ).closeNoWait()
        client.disconnect()
    }

    @Test
    fun `a connection lost while reading the size is replaced and the file opened again`() =
        runBlocking {
            val server = TestServer()
            val lostFile = mock(com.hierynomus.smbj.share.File::class.java)
            `when`(lostFile.fileInformation).thenThrow(SMBRuntimeException("Connection reset"))
            val file = sizedFile(size = 123L)
            server.opens(
                lostFile,
                file,
            )
            `when`(
                file.read(
                    any(ByteArray::class.java),
                    anyLong(),
                    anyInt(),
                    anyInt(),
                ),
            ).thenThrow(SMBRuntimeException("Connection reset"))
            val client = server.client(path = "Media")
            client.connect().getOrThrow()

            val opened = client.openSizedStream(
                path = "movie.mkv",
                offset = 0L,
            )

            assertEquals(
                123L,
                opened.fileSize,
            )
            verify(lostFile).closeNoWait()
            server.verifyOpens(count = 2)
            verify(
                server.connection,
                times(2),
            ).authenticate(any())
            assertTrue(client.isConnected())

            // The stream belongs to the new connection, so its failure must mark that one.
            assertTrue(runCatching { opened.stream.read() }.isFailure)
            assertFalse(client.isConnected())
            client.disconnect()
        }

    @Test
    fun `a refused size request still opens the stream`() = runBlocking {
        val server = TestServer()
        val file = mock(com.hierynomus.smbj.share.File::class.java)
        `when`(file.fileInformation).thenThrow(
            SMBApiException(
                NtStatus.STATUS_ACCESS_DENIED.value,
                SMB2MessageCommandCode.SMB2_QUERY_INFO,
                "Denied",
                null,
            ),
        )
        server.opens(file)
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        val opened = client.openSizedStream(
            path = "movie.mkv",
            offset = 0L,
        )

        assertEquals(
            -1L,
            opened.fileSize,
        )
        verify(
            file,
            never(),
        ).closeNoWait()
        opened.stream.close()
        client.disconnect()
    }

    @Test
    fun `an interrupted size request closes the file and keeps the connection`() = runBlocking {
        val server = TestServer()
        val file = mock(com.hierynomus.smbj.share.File::class.java)
        `when`(file.fileInformation).thenThrow(SMBRuntimeException(InterruptedException()))
        server.opens(file)
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        val result = runCatching {
            client.openSizedStream(
                path = "movie.mkv",
                offset = 0L,
            )
        }

        assertTrue(result.isFailure)
        verify(file).closeNoWait()
        server.verifyOpens(count = 1)
        assertTrue(client.isConnected())
        client.disconnect()
    }

    @Test
    fun `an open cancelled while reading the size closes the file`() = runBlocking {
        val server = TestServer()
        val information = sizedFile(size = 123L).fileInformation
        val file = mock(com.hierynomus.smbj.share.File::class.java)
        val sizeRequested = CountDownLatch(1)
        val answerSize = CountDownLatch(1)
        `when`(file.fileInformation).thenAnswer {
            sizeRequested.countDown()
            answerSize.await()
            information
        }
        server.opens(file)
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        val opening = async(context = Dispatchers.Default) {
            client.openSizedStream(
                path = "movie.mkv",
                offset = 0L,
            )
        }
        sizeRequested.await()
        opening.cancel()
        answerSize.countDown()
        opening.join()

        assertTrue(opening.isCancelled)
        verify(
            file,
            times(1),
        ).closeNoWait()
        assertTrue(client.isConnected())
        client.disconnect()
    }

    /** smbj hands out one cached DiskShare per share, so closing it would break every open file. */
    @Test
    fun `finished operations leave the share open for other streams`() = runBlocking {
        val server = TestServer()
        val file = mock(
            com.hierynomus.smbj.share.File::class.java,
            RETURNS_DEEP_STUBS,
        )
        `when`(
            server.share.openFile(
                anyString(),
                any(),
                any(),
                any(),
                any(),
                any(),
            ),
        )
            .thenReturn(file)
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        client.openStream(path = "movie.mkv").use {
            client.openStream(path = "movie.srt").close()
            client.fileSize(path = "movie.mkv")
            client.listFiles(path = "").getOrThrow()
        }

        verify(
            server.share,
            never(),
        ).close()
        client.disconnect()
        verify(server.session).close()
    }

    @Test
    fun `failed reads are reported as IOException so that the player retries`() = runBlocking {
        val server = TestServer()
        val file = mock(com.hierynomus.smbj.share.File::class.java)
        `when`(
            server.share.openFile(
                anyString(),
                any(),
                any(),
                any(),
                any(),
                any(),
            ),
        )
            .thenReturn(file)
        val failure = SMBRuntimeException("Share has already been closed")
        `when`(
            file.read(
                any(ByteArray::class.java),
                anyLong(),
                anyInt(),
                anyInt(),
            ),
        )
            .thenThrow(failure)
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        val error = runCatching {
            client.openStream(path = "movie.mkv").use { it.read() }
        }.exceptionOrNull()

        assertTrue(
            "$error",
            error is IOException,
        )
        assertEquals(
            failure,
            error?.cause,
        )
        client.disconnect()
    }

    @Test
    fun `an operation on a lost connection logs in again and succeeds`() = runBlocking {
        val server = TestServer()
        val client = server.client(path = "Media")
        client.connect().getOrThrow()
        `when`(server.share.list("folder"))
            .thenThrow(SMBRuntimeException("DiskShare has already been closed"))
            .thenReturn(emptyList())

        assertEquals(
            emptyList<NetworkFile>(),
            client.listFiles(path = "folder").getOrThrow(),
        )

        verify(
            server.connection,
            times(2),
        ).authenticate(any())
        verify(server.connection).close(true)
        assertTrue(client.isConnected())
        client.disconnect()
    }

    @Test
    fun `a read cancelled by a seek does not drop the connection`() = runBlocking {
        val server = TestServer()
        val file = mock(com.hierynomus.smbj.share.File::class.java)
        `when`(
            server.share.openFile(
                anyString(),
                any(),
                any(),
                any(),
                any(),
                any(),
            ),
        )
            .thenReturn(file)
        `when`(
            file.read(
                any(ByteArray::class.java),
                anyLong(),
                anyInt(),
                anyInt(),
            ),
        )
            .thenThrow(SMBRuntimeException(InterruptedException()))
            .thenThrow(SMBRuntimeException("DiskShare has already been closed"))
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        val stream = client.openStream(path = "movie.mkv")
        assertTrue(runCatching { stream.read() }.exceptionOrNull() is IOException)
        assertTrue(client.isConnected())

        assertTrue(runCatching { stream.read() }.exceptionOrNull() is IOException)
        assertFalse(client.isConnected())
        client.disconnect()
    }

    @Test
    fun `a stream closed by an interrupted thread still closes its file`() = runBlocking {
        val server = TestServer()
        val file = mock(com.hierynomus.smbj.share.File::class.java)
        `when`(
            server.share.openFile(
                anyString(),
                any(),
                any(),
                any(),
                any(),
                any(),
            ),
        )
            .thenReturn(file)
        var interruptedWhileClosing = true
        `when`(file.closeNoWait()).thenAnswer {
            interruptedWhileClosing = Thread.currentThread().isInterrupted
            null
        }
        val client = server.client(path = "Media")
        client.connect().getOrThrow()
        val stream = client.openStream(path = "movie.mkv")

        Thread.currentThread().interrupt()
        stream.close()

        assertTrue(
            "The interrupt must be kept",
            Thread.interrupted(),
        )
        assertFalse(interruptedWhileClosing)
        client.disconnect()
    }

    @Test
    fun `reads start small and grow up to the largest block`() = runBlocking {
        val server = TestServer()
        val file = mock(com.hierynomus.smbj.share.File::class.java)
        `when`(
            server.share.openFile(
                anyString(),
                any(),
                any(),
                any(),
                any(),
                any(),
            ),
        )
            .thenReturn(file)
        val requests = mutableListOf<Pair<Long, Int>>()
        val size = 10L * 1024 * 1024 + 7
        `when`(
            file.read(
                any(ByteArray::class.java),
                anyLong(),
                anyInt(),
                anyInt(),
            ),
        ).thenAnswer {
            val position = it.getArgument<Long>(1)
            val length = it.getArgument<Int>(3)
            requests += position to length
            val count = minOf(
                length.toLong(),
                size - position,
            ).toInt()
            val target = it.getArgument<ByteArray>(0)
            for (i in 0 until count) target[i] = (position + i).toByte()
            if (count == 0) -1 else count
        }
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        val bytes = client.openStream(
            path = "movie.mkv",
            offset = 5,
        ).use { it.readBytes() }

        assertEquals(
            size - 5,
            bytes.size.toLong(),
        )
        assertTrue(bytes.indices.all { bytes[it] == (it + 5).toByte() })
        assertEquals(
            listOf(
                256,
                512,
                1024,
                2048,
                2048,
            ),
            requests.take(5).map { it.second / 1024 },
        )
        client.disconnect()
    }

    @Test
    fun `connecting again keeps a working login`() = runBlocking {
        val server = TestServer()
        val client = server.client(path = "Media")
        client.connect().getOrThrow()

        client.connect().getOrThrow()

        verify(
            server.connection,
            times(1),
        ).authenticate(any())
        verify(
            server.session,
            never(),
        ).close()
        client.disconnect()
    }

    @Test
    fun `opening a file after disconnecting does not log in again`() = runBlocking {
        val server = TestServer()
        val client = server.client(path = "Media")
        client.connect().getOrThrow()
        client.disconnect()

        assertTrue(runCatching { client.openStream(path = "movie.mkv") }.isFailure)

        verify(
            server.connection,
            times(1),
        ).authenticate(any())
        assertFalse(client.isConnected())
    }

    @Test
    fun `a request refused by the server is not repeated`() = runBlocking {
        val server = TestServer()
        val client = server.client(path = "Media")
        client.connect().getOrThrow()
        val refusal = SMBApiException(
            NtStatus.STATUS_ACCESS_DENIED.value,
            SMB2MessageCommandCode.SMB2_CREATE,
            "Denied",
            null,
        )
        `when`(server.share.list("folder")).thenThrow(refusal)

        assertEquals(
            refusal,
            client.listFiles(path = "folder").exceptionOrNull(),
        )

        verify(
            server.share,
            times(1),
        ).list("folder")
        assertTrue(client.isConnected())
        client.disconnect()
    }

    @Test
    fun `named share retains share-relative browsing`() = runBlocking {
        val server = TestServer()
        val client = server.client(path = "/Media/") {
            error(message = "Named shares must not enumerate the server")
        }

        assertTrue(client.connect().isSuccess)
        assertEquals(
            emptyList<NetworkFile>(),
            client.listFiles(path = "folder").getOrThrow(),
        )

        verify(
            server.session,
            times(2),
        ).connectShare("Media")
        verify(server.share).list("")
        verify(server.share).list("folder")
        client.disconnect()
    }

    @Test
    fun `blank and nested share names still fail local validation`() = runBlocking {
        for (path in listOf(
            "",
            "Media/folder",
        )) {
            val server = TestServer()
            val client = server.client(path = path)

            assertTrue(client.connect().exceptionOrNull() is IllegalArgumentException)
            verify(
                server.smbClient,
                never(),
            ).connect(
                anyString(),
                anyInt(),
            )
        }
    }

    private fun sizedFile(size: Long): com.hierynomus.smbj.share.File {
        val file = mock(
            com.hierynomus.smbj.share.File::class.java,
            RETURNS_DEEP_STUBS,
        )
        `when`(file.fileInformation.standardInformation.endOfFile).thenReturn(size)
        return file
    }

    private class TestServer {
        val smbClient: SMBClient = mock(SMBClient::class.java)
        val connection: Connection = mock(Connection::class.java)
        val session: Session = mock(Session::class.java)
        val share: DiskShare = mock(DiskShare::class.java)

        init {
            `when`(
                smbClient.connect(
                    "server",
                    445,
                ),
            ).thenReturn(connection)
            `when`(connection.authenticate(any())).thenReturn(session)
            `when`(connection.isConnected).thenReturn(true)
            `when`(session.connectShare("Media")).thenReturn(share)
        }

        fun opens(vararg files: com.hierynomus.smbj.share.File) {
            val remaining = files.iterator()
            `when`(
                share.openFile(
                    anyString(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                ),
            ).thenAnswer { remaining.next() }
        }

        fun verifyOpens(count: Int) {
            verify(
                share,
                times(count),
            ).openFile(
                eq("movie.mkv"),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        }

        fun client(
            path: String,
            username: String = "",
            listShares: (Session) -> List<NetworkFile> = { emptyList() },
        ) = SmbClient(
            connection = NetworkConnection(
                name = "Test",
                protocol = NetworkProtocol.SMB,
                host = "server",
                path = path,
                username = username,
            ),
            createClient = { smbClient },
            listShares = listShares,
        )
    }
}
