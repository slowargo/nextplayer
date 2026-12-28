package dev.anilbeesetti.nextplayer.core.media.network

import android.net.Uri
import dev.anilbeesetti.nextplayer.core.common.Logger
import dev.anilbeesetti.nextplayer.core.model.NetworkProtocol
import dev.anilbeesetti.nextplayer.core.model.Sort
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.annotation.Single

private const val TAG = "NextFolderFinder"

/**
 * Finds the videos to continue with after the last one of an SMB folder.
 *
 * Like [SmbSubtitleFinder], this uses its own short-lived connection so that the one playing the
 * current video is left alone.
 */
@Single
class NextFolderFinder(
    private val resolver: NetworkConnectionResolver,
    private val clientFactory: NetworkClientFactory,
) {
    internal var lookupTimeout = 15.seconds

    /**
     * Returns the videos of the first folder after the one holding [videoUri] that has any. Only
     * folders with the same parent count, and both they and the videos are in the order of [sort].
     *
     * The list is empty if no such folder is left, and null if the server could not tell.
     */
    suspend fun find(videoUri: Uri, sort: Sort): List<Uri>? {
        // A blocked network call cannot be interrupted, so it is left behind to finish by itself.
        val lookup = CoroutineScope(Dispatchers.IO).async {
            try {
                findOnServer(
                    videoUri,
                    sort,
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Logger.logError(
                    TAG,
                    "Could not look for the next folder: ${error.javaClass.simpleName}",
                )
                null
            }
        }
        try {
            return withTimeoutOrNull(lookupTimeout) { lookup.await() }
        } finally {
            lookup.cancel()
        }
    }

    private suspend fun CoroutineScope.findOnServer(videoUri: Uri, sort: Sort): List<Uri>? {
        val connection = NetworkUri.connectionIdOf(videoUri)?.let { resolver.connection(it) }
            ?.takeIf { it.protocol == NetworkProtocol.SMB }
            ?: return null
        val folder = NetworkUri.filePathOf(
            videoUri,
            connection.protocol,
        ).parentPath
        if (folder.isEmpty()) return emptyList()

        val client = clientFactory.create(connection)
        try {
            client.connect().getOrThrow()
            val order = sort.networkFileComparator()
            val folders = client.listFiles(folder.parentPath).getOrThrow()
                .filter { it.isDirectory }
                .sortedWith(order)
            val current = folders.indexOfFirst { it.path == folder }
            if (current < 0) return null

            var skippedUnreadable = false
            for (next in folders.drop(current + 1)) {
                ensureActive()
                val files = client.listFiles(next.path)
                    .onFailure { skippedUnreadable = true }
                    .getOrDefault(emptyList())
                val videos = files.filter { !it.isDirectory && isNetworkVideoFile(it.name) }
                if (videos.isNotEmpty()) {
                    return videos.sortedWith(order).map {
                        NetworkUri.build(
                            connection,
                            it.path,
                        )
                    }
                }
            }
            return if (skippedUnreadable) null else emptyList()
        } finally {
            withContext(NonCancellable) { client.disconnect() }
        }
    }
}

private val String.parentPath: String
    get() = substringBeforeLast(
        '/',
        "",
    )
