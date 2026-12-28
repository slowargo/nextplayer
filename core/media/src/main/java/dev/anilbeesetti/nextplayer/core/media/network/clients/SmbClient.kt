package dev.anilbeesetti.nextplayer.core.media.network.clients

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File as SmbFile
import com.hierynomus.smbj.share.PipeShare
import com.rapid7.client.dcerpc.Interface
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransport
import com.rapid7.helper.smbj.share.NamedPipe
import dev.anilbeesetti.nextplayer.core.media.network.NetworkClient
import dev.anilbeesetti.nextplayer.core.media.network.NetworkStream
import dev.anilbeesetti.nextplayer.core.model.NetworkConnection
import dev.anilbeesetti.nextplayer.core.model.NetworkFile
import java.io.IOException
import java.io.InputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * SMB2/3 client backed by smbj. [NetworkConnection.path] holds a share name or `/` to browse
 * the server's disk shares. Server-root browse paths include the share as their first segment;
 * paths for a named-share connection remain relative to that share.
 *
 * smbj hands out one cached [DiskShare] per share and session, so an operation must not close it:
 * that would break every other file open on the share. Closing the session closes the shares.
 */
class SmbClient internal constructor(
    private val connection: NetworkConnection,
    private val createClient: (SmbConfig) -> SMBClient,
    private val listShares: (Session) -> List<NetworkFile>,
) : NetworkClient {

    constructor(connection: NetworkConnection) : this(
        connection,
        ::SMBClient,
        ::listSmbShares,
    )

    /** The objects of one login. [lost] is set once an operation finds the connection unusable. */
    private class Link(val client: SMBClient, val connection: Connection, val session: Session) {
        @Volatile
        var lost = false
    }

    private val linkLock = Any()

    @Volatile
    private var link: Link? = null

    private val shareName: String get() = connection.path.trim('/')
    private val isServerRoot: Boolean get() = connection.path == "/"

    override val rootPath: String = ""

    override suspend fun connect(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            // Another operation may have logged in again while this one waited for the lock.
            synchronized(linkLock) { if (!isConnected()) openLink() }
            Unit
        }
    }

    /** Replaces the current link. Must be called while holding [linkLock]. */
    private fun openLink(): Link {
        require(
            value =
                isServerRoot || (shareName.isNotEmpty() && !shareName.contains(char = '/')),
        ) { "Path must be / or just the share name (e.g. Media), without any folders." }
        closeLink()
        val config = SmbConfig.builder()
            .withTimeout(
                30,
                TimeUnit.SECONDS,
            )
            // A socket timeout would drop the connection whenever playback is paused or buffered
            // for that long. Unanswered requests are already limited by the timeout above.
            .withSoTimeout(
                0,
                TimeUnit.SECONDS,
            )
            .withDialects(
                SMB2Dialect.SMB_3_1_1,
                SMB2Dialect.SMB_3_0_2,
                SMB2Dialect.SMB_3_0,
                SMB2Dialect.SMB_2_1,
                SMB2Dialect.SMB_2_0_2,
            )
            .withDfsEnabled(false)
            .withMultiProtocolNegotiate(true)
            .withSigningRequired(false)
            .withEncryptData(false)
            // Add large buffer sizes (e.g., 8MB)
            .withReadBufferSize(8 * 1024 * 1024)
            .withWriteBufferSize(8 * 1024 * 1024)
            .build()

        val smbClient = createClient(config)
        var smbConnection: Connection? = null
        var session: Session? = null
        try {
            val conn = smbClient.connect(
                connection.host,
                connection.effectivePort,
            )
            smbConnection = conn
            val sess = authenticate(conn = conn)
            session = sess
            if (isServerRoot) {
                // Test enumeration as well as authentication before saving a server root.
                listShares(sess)
            } else {
                (sess.connectShare(shareName) as? DiskShare)?.list("")
                    ?: error(message = "Share '$shareName' is not a disk share")
            }
            return Link(
                client = smbClient,
                connection = conn,
                session = sess,
            ).also { link = it }
        } catch (error: Throwable) {
            if (error is SMBRuntimeException && error.isConnectionLoss()) {
                // Logging off would wait for answers that no longer come.
                runCatching { smbConnection?.close(true) }
            } else {
                runCatching { session?.close() }
                runCatching { smbConnection?.close() }
            }
            runCatching { smbClient.close() }
            throw error
        }
    }

    private fun authenticate(conn: Connection): Session {
        if (!connection.isAnonymous) {
            return conn.authenticate(
                AuthenticationContext(
                    connection.username,
                    connection.password.toCharArray(),
                    null,
                ),
            )
        }

        return try {
            // SMBJ's anonymous exchange can leave SMB3 without a session key on Samba.
            conn.authenticate(AuthenticationContext.guest())
        } catch (error: SMBApiException) {
            when (error.status) {
                NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_ACCESS_DENIED ->
                    conn.authenticate(AuthenticationContext.anonymous())

                else -> throw error
            }
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        synchronized(linkLock) { closeLink() }
    }

    private fun closeLink() {
        val old = link ?: return
        link = null
        if (old.lost) {
            // Logging off would wait for answers that no longer come.
            runCatching { old.connection.close(true) }
        } else {
            runCatching { old.session.close() }
            runCatching { old.connection.close() }
        }
        runCatching { old.client.close() }
    }

    override fun isConnected(): Boolean =
        link?.let { !it.lost && it.connection.isConnected } == true

    /** Runs [block] on the current link, and once more on a new one if the connection was lost. */
    private fun <T> withLink(block: (Link) -> T): T {
        // The link is briefly missing while another operation logs in again, so wait for that.
        val current = link ?: synchronized(linkLock) { link }
            ?: error(message = "Not connected")
        try {
            return block(current)
        } catch (error: Exception) {
            if (!error.isConnectionLoss()) throw error
            current.lost = true
        }
        val fresh = synchronized(linkLock) {
            val latest = link ?: error(message = "Not connected")
            // Another operation may have replaced the link already.
            if (latest.lost) openLink() else latest
        }
        return block(fresh)
    }

    override suspend fun listFiles(path: String): Result<List<NetworkFile>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val relative = path.trim('/')
                if (isServerRoot && relative.isEmpty()) {
                    return@runCatching withLink { listShares(it.session) }
                }
                val (selectedShare, sharePath) = shareAndPath(path = path)
                withLink {
                    it.diskShare(name = selectedShare).list(smbPath(relative = sharePath))
                }.mapNotNull { info ->
                    val name = info.fileName
                    if (name == "." || name == ".." ||
                        name.endsWith(suffix = "$")
                    ) {
                        return@mapNotNull null
                    }
                    // FILE_ATTRIBUTE_DIRECTORY
                    val isDirectory = info.fileAttributes and 0x10L != 0L
                    NetworkFile(
                        name = name,
                        path = if (relative.isEmpty()) name else "$relative/$name",
                        isDirectory = isDirectory,
                        size = if (isDirectory) 0 else info.endOfFile,
                        modified = info.lastWriteTime?.toEpochMillis(),
                    )
                }
            }
        }

    override suspend fun fileSize(path: String): Long = withContext(Dispatchers.IO) {
        runCatching {
            val (selectedShare, sharePath) = shareAndPath(path = path)
            withLink { link ->
                val file = openReadFile(
                    share = link.diskShare(name = selectedShare),
                    path = sharePath,
                )
                try {
                    file.fileInformation.standardInformation.endOfFile
                } finally {
                    file.closeWithoutWaiting()
                }
            }
        }.getOrDefault(defaultValue = -1L)
    }

    override suspend fun openStream(path: String, offset: Long): InputStream = open(
        path = path,
        offset = offset,
        readSize = false,
    ).stream

    /** Asks for the size on the file that is read afterwards, instead of opening it twice. */
    override suspend fun openSizedStream(path: String, offset: Long): NetworkStream = open(
        path = path,
        offset = offset,
        readSize = true,
    )

    private suspend fun open(path: String, offset: Long, readSize: Boolean): NetworkStream {
        var opened: InputStream? = null
        try {
            return withContext(Dispatchers.IO) {
                val (selectedShare, sharePath) = shareAndPath(path = path)
                val (link, file, fileSize) = withLink { link ->
                    val file = openReadFile(
                        share = link.diskShare(name = selectedShare),
                        path = sharePath,
                    )
                    try {
                        ensureActive()
                        Triple(
                            link,
                            file,
                            if (readSize) file.sizeOrUnknown() else -1L,
                        )
                    } catch (error: Throwable) {
                        file.closeWithoutWaiting()
                        throw error
                    }
                }
                if (!isActive) {
                    // Nobody will receive the stream, so the file must be closed here.
                    file.closeWithoutWaiting()
                    ensureActive()
                }

                val stream = SmbFileStream(
                    file = file,
                    position = offset,
                    onConnectionLost = { link.lost = true },
                )
                opened = stream
                NetworkStream(
                    stream = stream,
                    fileSize = fileSize,
                )
            }
        } catch (error: Throwable) {
            // The caller was cancelled while the finished stream was being handed over.
            opened?.close()
            throw error
        }
    }

    private fun Link.diskShare(name: String) = session.connectShare(name) as DiskShare

    private fun openReadFile(share: DiskShare, path: String) = share.openFile(
        smbPath(path.trim('/')),
        EnumSet.of(AccessMask.GENERIC_READ),
        null,
        // Playing a file must not stop others from writing, renaming or deleting it.
        SMB2ShareAccess.ALL,
        SMB2CreateDisposition.FILE_OPEN,
        null,
    )

    private fun smbPath(relative: String): String = relative.replace(
        oldChar = '/',
        newChar = '\\',
    )

    private fun shareAndPath(path: String): Pair<String, String> {
        val relative = path.trim('/')
        if (!isServerRoot) return shareName to relative
        require(relative.isNotEmpty()) { "Select a share before opening a file." }
        return relative.substringBefore(delimiter = '/') to
            relative.substringAfter(
                delimiter = '/',
                missingDelimiterValue = "",
            )
    }
}

/** Answers that mean the server has forgotten this login or share connection. */
private val LOST_SESSION_STATUSES = setOf(
    NtStatus.STATUS_USER_SESSION_DELETED,
    NtStatus.STATUS_NETWORK_NAME_DELETED,
    NtStatus.STATUS_NETWORK_SESSION_EXPIRED,
)

/**
 * Whether the connection itself failed, rather than the server refusing one request. A seek
 * interrupts the read it replaces, which says nothing about the connection.
 */
private fun Throwable.isConnectionLoss(): Boolean {
    // Depending on where smbj was interrupted, it keeps either the thread flag or the cause.
    if (Thread.currentThread().isInterrupted) return false
    if (generateSequence(this) { it.cause }.any { it is InterruptedException }) return false
    return when (this) {
        is SMBApiException -> status in LOST_SESSION_STATUSES
        is SMBRuntimeException, is IOException -> true
        else -> false
    }
}

/** The size in bytes, or `-1` if the server refuses to tell. Any other failure is thrown. */
private fun SmbFile.sizeOrUnknown(): Long = try {
    fileInformation.standardInformation.endOfFile
} catch (error: SMBApiException) {
    if (error.isConnectionLoss()) throw error
    -1L
}

/**
 * Closes the file on the server without waiting for the answer. The player interrupts the thread
 * of a cancelled read, and smbj sends nothing from an interrupted thread, which would leave the
 * file open on the server. The interrupt is restored afterwards.
 */
private fun SmbFile.closeWithoutWaiting() {
    val interrupted = Thread.interrupted()
    runCatching { closeNoWait() }
    if (interrupted) Thread.currentThread().interrupt()
}

/**
 * Reads a file in blocks that start small, so that playback resumes quickly after a seek, and grow
 * while reading continues, so that few requests are needed.
 */
private class SmbFileStream(
    private val file: SmbFile,
    private var position: Long,
    private val onConnectionLost: () -> Unit,
) : InputStream() {
    private var buffer = ByteArray(size = 0)
    private var bufferPosition = 0
    private var bufferLimit = 0
    private var blockSize = FIRST_BLOCK_SIZE

    override fun read(): Int {
        if (bufferPosition == bufferLimit && !fill()) return -1
        return buffer[bufferPosition++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (bufferPosition == bufferLimit && !fill()) return -1
        val count = minOf(
            len,
            bufferLimit - bufferPosition,
        )
        buffer.copyInto(
            b,
            off,
            bufferPosition,
            bufferPosition + count,
        )
        bufferPosition += count
        return count
    }

    /** Reads the next block. Returns false at the end of the file. */
    private fun fill(): Boolean {
        if (buffer.size < blockSize) buffer = ByteArray(size = blockSize)
        bufferPosition = 0
        bufferLimit = 0
        val count = try {
            file.read(
                buffer,
                position,
                0,
                blockSize,
            )
        } catch (error: SMBRuntimeException) {
            if (error.isConnectionLoss()) onConnectionLost()
            // The player only retries failures reported as IOException.
            throw IOException(
                "SMB read failed",
                error,
            )
        }
        if (count <= 0) return false
        bufferLimit = count
        position += count
        blockSize = minOf(
            blockSize * 2,
            MAX_BLOCK_SIZE,
        )
        return true
    }

    override fun close() = file.closeWithoutWaiting()

    private companion object {
        const val FIRST_BLOCK_SIZE = 256 * 1024
        const val MAX_BLOCK_SIZE = 2 * 1024 * 1024
    }
}

private fun listSmbShares(session: Session): List<NetworkFile> =
    (session.connectShare("IPC$") as PipeShare).use { share ->
        NamedPipe(
            session,
            share,
            "srvsvc",
        ).use { pipe ->
            val transport = SMBTransport(pipe)
            transport.bind(
                Interface.SRVSVC_V3_0,
                Interface.NDR_32BIT_V2,
            )
            ServerService(transport).shares1
                .filter { it.type and 0xFFFF == 0 && !it.netName.endsWith(suffix = "$") }
                .map {
                    NetworkFile(
                        name = it.netName,
                        path = it.netName,
                        isDirectory = true,
                    )
                }
        }
    }
