package dev.anilbeesetti.nextplayer.feature.player.extensions

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import dev.anilbeesetti.nextplayer.core.media.network.asNetworkSubtitle
import java.util.Locale

private val chineseTags = setOf(
    "chs",
    "cht",
    "sc",
    "tc",
    "gb",
    "big5",
)

/** Attaches a subtitle that stays on the server until the player reads it. */
internal fun Uri.toNetworkSubtitleConfiguration(
    encoding: String,
    isSelected: Boolean,
): MediaItem.SubtitleConfiguration {
    val name = lastPathSegment.orEmpty()
    return MediaItem.SubtitleConfiguration.Builder(asNetworkSubtitle(encoding = encoding))
        .setId(toString())
        .setMimeType(Uri.encode(name.lowercase()).toUri().getSubtitleMime())
        .setLanguage(subtitleLanguage(name = name))
        .setLabel(name)
        .setSelectionFlags(if (isSelected) C.SELECTION_FLAG_DEFAULT else 0)
        .build()
}

/** Language from a name such as `movie.zh-CN.srt` or `movie.chs&eng.ass`, or null. */
internal fun subtitleLanguage(name: String): String? {
    val tag = name.substringBeforeLast('.')
        .substringAfterLast(
            '.',
            "",
        )
        .lowercase()
        .split(
            '&',
            '-',
            '_',
            '+',
        )
        .first()
    return when {
        tag in chineseTags -> "zh"
        tag.length == 2 && tag in Locale.getISOLanguages() -> tag
        tag.length == 3 && Locale.getISOLanguages().any { Locale(it).isO3Language == tag } -> tag
        tag == "chi" -> "zh"
        else -> null
    }
}
