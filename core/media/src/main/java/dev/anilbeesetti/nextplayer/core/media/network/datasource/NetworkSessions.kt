package dev.anilbeesetti.nextplayer.core.media.network.datasource

import android.net.Uri
import dev.anilbeesetti.nextplayer.core.media.network.NetworkClient
import dev.anilbeesetti.nextplayer.core.media.network.NetworkClientFactory
import dev.anilbeesetti.nextplayer.core.media.network.NetworkConnectionResolver
import dev.anilbeesetti.nextplayer.core.media.network.NetworkUri
import dev.anilbeesetti.nextplayer.core.model.NetworkConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.annotation.Single

/** A connected client and the path to read on it. */
class NetworkTarget(val client: NetworkClient, val filePath: String)

/**
 * Keeps the connected [NetworkClient] for the connection currently being played.
 *
 * Only one network item plays at a time, so switching connections disconnects the previous client
 * instead of accumulating them. A single client is shared by every [NetworkDataSource] opened for
 * that connection — the player opens a fresh source on each seek, and each one asks the client for
 * its own stream at an offset.
 */
@Single
class NetworkSessions(
    private val resolver: NetworkConnectionResolver,
    private val clientFactory: NetworkClientFactory,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var connection: NetworkConnection? = null
    private var client: NetworkClient? = null

    /**
     * Resolves [uri] to a connected client, reusing the current one when it already fits.
     *
     * Runs detached from the caller: a seek often cancels it halfway, and a login that nobody
     * waits for any more would otherwise be lost without ever being disconnected. A login that has
     * not started yet is skipped, or those of many cancelled seeks would run one after another.
     */
    suspend fun target(uri: Uri): NetworkTarget {
        val caller = currentCoroutineContext()[Job]
        return scope.async {
            mutex.withLock {
                caller?.ensureActive()
                val target = resolve(uri = uri)
                NetworkTarget(
                    client = clientFor(target.connection),
                    target.filePath,
                )
            }
        }.await()
    }

    /** Disconnects the active client. The cache stays usable — the next [target] reconnects. */
    suspend fun release() = mutex.withLock {
        client?.let(block = ::disconnectDetached)
        connection = null
        client = null
    }

    private suspend fun resolve(uri: Uri): NetworkUri.Target {
        val connectionId = NetworkUri.connectionIdOf(uri = uri)
            ?: return NetworkUri.adHocTargetOf(uri = uri)
                ?: error(message = "Not a playable network uri: $uri")

        val saved = resolver.connection(id = connectionId)
            ?: error(message = "No saved network connection with id $connectionId")
        return NetworkUri.Target(
            connection = saved,
            NetworkUri.filePathOf(
                uri = uri,
                saved.protocol,
            ),
        )
    }

    private suspend fun clientFor(target: NetworkConnection): NetworkClient {
        client?.takeIf { connection == target }?.let { existing ->
            if (!existing.isConnected()) existing.connect().getOrThrow()
            return existing
        }

        val fresh = clientFactory.create(connection = target)
        fresh.connect().getOrThrow()

        client?.let(block = ::disconnectDetached)
        connection = target
        client = fresh
        return fresh
    }

    private fun disconnectDetached(client: NetworkClient) {
        scope.launch { runCatching { client.disconnect() } }
    }
}
