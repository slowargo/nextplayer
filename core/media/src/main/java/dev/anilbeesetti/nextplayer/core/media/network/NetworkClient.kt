package dev.anilbeesetti.nextplayer.core.media.network

import dev.anilbeesetti.nextplayer.core.model.NetworkFile
import java.io.InputStream

/** An open read stream and the size in bytes of its whole file, or `-1` if that is unknown. */
class NetworkStream(val stream: InputStream, val fileSize: Long)

/**
 * Client for browsing and reading files over a network protocol (SMB, FTP, SFTP, WebDAV).
 *
 * Implementations must be able to [openStream] at an arbitrary byte [offset] so the local
 * streaming proxy can satisfy HTTP range requests (seeking) from the media player.
 */
interface NetworkClient {

    /** The path at which browsing should start for this connection. */
    val rootPath: String

    suspend fun connect(): Result<Unit>

    suspend fun disconnect()

    fun isConnected(): Boolean

    suspend fun listFiles(path: String): Result<List<NetworkFile>>

    /** Size in bytes of the file at [path], or `-1` if it can't be determined. */
    suspend fun fileSize(path: String): Long

    /** Opens a read stream starting at [offset] bytes. The caller is responsible for closing it. */
    suspend fun openStream(path: String, offset: Long = 0L): InputStream

    /**
     * Opens a read stream starting at [offset] bytes and reports the file size with it. Clients
     * that can do both on one open file should override this to save requests.
     */
    suspend fun openSizedStream(path: String, offset: Long): NetworkStream {
        val fileSize = fileSize(path = path)
        return NetworkStream(
            stream = openStream(
                path,
                offset,
            ),
            fileSize = fileSize,
        )
    }
}
