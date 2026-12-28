package dev.anilbeesetti.nextplayer.core.media.network

import android.net.Uri
import dev.anilbeesetti.nextplayer.core.common.Logger
import dev.anilbeesetti.nextplayer.core.media.network.datasource.NetworkSessions
import dev.anilbeesetti.nextplayer.core.model.NetworkFile
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.annotation.Single

private const val TAG = "SmbSubtitleFinder"
private const val SUBTITLE_FRAGMENT = "subtitle"

private val subtitleExtensions = setOf(
    "srt",
    "ssa",
    "ass",
    "vtt",
    "ttml",
)

/**
 * Finds subtitle files stored next to SMB videos.
 *
 * Playing one file queues its whole folder, so each folder is listed once and no subtitle is read
 * here; the player reads a subtitle when its video is prepared. The lookup uses its own short-lived
 * connection because [NetworkSessions] keeps one client, and switching it to another server would
 * disconnect the video that is playing.
 */
@Single
class SmbSubtitleFinder(
    private val resolver: NetworkConnectionResolver,
    private val clientFactory: NetworkClientFactory,
) {
    internal var lookupTimeout = 8.seconds

    /**
     * Maps each SMB uri in [videoUris] to its subtitles. Videos without any are left out.
     *
     * Playback waits for this, so a slow server only gets [lookupTimeout] and what was found by
     * then is used. The lookup itself cannot be interrupted; it runs detached and disconnects when
     * it is done.
     */
    suspend fun find(videoUris: List<Uri>): Map<Uri, List<Uri>> {
        val found = ConcurrentHashMap<Uri, List<Uri>>()
        val lookup = CoroutineScope(Dispatchers.IO).async {
            find(
                videoUris,
                found,
            )
        }
        try {
            withTimeoutOrNull(lookupTimeout) { lookup.await() }
        } finally {
            lookup.cancel()
        }
        return found.toMap()
    }

    private suspend fun find(videoUris: List<Uri>, subtitles: MutableMap<Uri, List<Uri>>) {
        val folders = videoUris.distinct()
            .filter { NetworkUri.isSmbUri(it) && it.pathSegments.isNotEmpty() }
            .groupBy { it.sibling("") }
        if (folders.isEmpty()) return

        val sessions = NetworkSessions(
            resolver,
            clientFactory,
        )
        val unreachable = mutableSetOf<String>()
        try {
            for ((folder, videos) in folders) {
                val server = "${folder.encodedAuthority}?${folder.encodedQuery}"
                if (server in unreachable) continue
                val target = try {
                    sessions.target(videos.first())
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    Logger.logError(
                        TAG,
                        "Could not connect to look for subtitles: ${error.javaClass.simpleName}",
                    )
                    unreachable += server
                    continue
                }
                val files = target.client
                    .listFiles(
                        target.filePath.substringBeforeLast(
                            '/',
                            "",
                        ),
                    )
                    .onFailure {
                        Logger.logError(
                            TAG,
                            "Could not list subtitles: ${it.javaClass.simpleName}",
                        )
                    }
                    .getOrDefault(emptyList())
                for (video in videos) {
                    val matches = subtitlesFor(
                        video.lastPathSegment.orEmpty(),
                        files,
                    )
                    if (matches.isNotEmpty()) {
                        subtitles[video] = matches.map { video.sibling(it.name) }
                    }
                }
            }
        } finally {
            withContext(NonCancellable) { sessions.release() }
        }
    }
}

/**
 * Subtitles in [files] named after [videoName]: `movie.srt` or `movie.<anything>.srt`. A subtitle
 * that also fits a video with a longer name, such as `movie.2.srt` for `movie.2.mkv`, belongs to
 * that video only. Exact names come first, because the first one is selected by default, and forced
 * subtitles last, because they skip most of the dialogue.
 */
internal fun subtitlesFor(videoName: String, files: List<NetworkFile>): List<NetworkFile> {
    val videoBase = videoName.baseName
    val longerVideoBases = files
        .filter { !it.isDirectory && isNetworkVideoFile(it.name) }
        .map { it.name.baseName }
        .filter { it.length > videoBase.length && it.isNamedAfter(videoBase) }
    return files
        .filter { file ->
            val base = file.name.baseName
            !file.isDirectory &&
                file.name.substringAfterLast(
                    '.',
                    "",
                ).lowercase() in subtitleExtensions &&
                base.isNamedAfter(videoBase) &&
                longerVideoBases.none { base.isNamedAfter(it) }
        }
        .sortedWith(
            compareBy(
                {
                    !it.name.baseName.equals(
                        videoBase,
                        true,
                    )
                },
                {
                    subtitleTags(
                        it.name,
                        videoName,
                    ).isForcedSubtitle
                },
                { it.name.lowercase() },
            ),
        )
}

/** The parts of [subtitleName] after the name of its video: `en`, `forced` for `a.en.forced.srt`. */
fun subtitleTags(subtitleName: String, videoName: String): List<String> = subtitleName.baseName
    .drop(videoName.baseName.length)
    .lowercase()
    .split('.')
    .filter { it.isNotEmpty() }

/** Whether these [subtitleTags] mark a subtitle that only covers some of the dialogue. */
val List<String>.isForcedSubtitle: Boolean
    get() = any { tag ->
        tag.split(
            '-',
            '_',
        ).any { it == "forced" || it == "foreign" }
    }

private val String.baseName: String get() = substringBeforeLast('.')

private fun String.isNamedAfter(base: String): Boolean = equals(
    base,
    ignoreCase = true,
) || startsWith(
    "$base.",
    ignoreCase = true,
)

/** The same location with its last path segment replaced by [name]. */
private fun Uri.sibling(name: String): Uri = buildUpon()
    .path(null)
    .apply {
        pathSegments.dropLast(1).forEach { appendPath(it) }
        appendPath(name)
    }
    .build()

/**
 * Marks a network uri as a subtitle to be served as UTF-8. The fragment never reaches the server;
 * it only tells the data source to convert the file, from [encoding] unless that is blank.
 */
fun Uri.asNetworkSubtitle(encoding: String = ""): Uri = buildUpon()
    .fragment(if (encoding.isBlank()) SUBTITLE_FRAGMENT else "$SUBTITLE_FRAGMENT=$encoding")
    .build()

internal val Uri.isNetworkSubtitle: Boolean
    get() = NetworkUri.isNetworkUri(this) &&
        fragment?.substringBefore('=') == SUBTITLE_FRAGMENT

internal val Uri.networkSubtitleEncoding: String
    get() = fragment.orEmpty().substringAfter(
        '=',
        "",
    )
