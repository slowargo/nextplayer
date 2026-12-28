package dev.anilbeesetti.nextplayer.feature.player.extensions

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import dev.anilbeesetti.nextplayer.core.media.network.asNetworkSubtitle
import dev.anilbeesetti.nextplayer.core.media.network.isForcedSubtitle
import dev.anilbeesetti.nextplayer.core.media.network.subtitleTags
import java.util.Locale

private val chineseTags = setOf(
    "chs",
    "cht",
    "sc",
    "tc",
    "gb",
    "big5",
    "cn",
    "chi",
    "简",
    "繁",
    "简体",
    "繁体",
    "简中",
    "繁中",
    "中文",
)

/** Common tags that [Locale] does not know, mostly the older ISO 639-2 codes. */
private val otherTags = mapOf(
    "jp" to "ja",
    "kr" to "ko",
    "ger" to "de",
    "fre" to "fr",
    "dut" to "nl",
    "cze" to "cs",
    "gre" to "el",
    "rum" to "ro",
    "slo" to "sk",
    "per" to "fa",
    "may" to "ms",
    "ice" to "is",
)

/** Name parts after the language that describe the kind of subtitle. */
private val kindTags = setOf(
    "forced",
    "foreign",
    "default",
    "full",
    "sdh",
    "cc",
)

/** Attaches a subtitle that stays on the server until the player reads it. */
internal fun Uri.toNetworkSubtitleConfiguration(
    videoName: String,
    encoding: String,
    isSelected: Boolean,
): MediaItem.SubtitleConfiguration {
    val name = lastPathSegment.orEmpty()
    val tags = subtitleTags(
        name,
        videoName,
    )
    return MediaItem.SubtitleConfiguration.Builder(asNetworkSubtitle(encoding = encoding))
        .setId(toString())
        .setMimeType(Uri.encode(name.lowercase()).toUri().getSubtitleMime())
        // A preferred language outranks the default flag, so a forced subtitle with a language would
        // be chosen over a complete one without.
        .setLanguage(if (tags.isForcedSubtitle) null else subtitleLanguage(tags = tags))
        .setLabel(name)
        .setSelectionFlags(if (isSelected) C.SELECTION_FLAG_DEFAULT else 0)
        .build()
}

/** Language from the [subtitleTags] of a name such as `movie.zh-CN.srt` or `movie.chs&eng.sdh.ass`. */
internal fun subtitleLanguage(tags: List<String>): String? {
    val languageTags = tags.dropLastWhile { it in kindTags }
    val language = languageTags.lastOrNull()?.let(::languageOfTag)
    // `hi` also stands for hearing impaired, as in `movie.en.hi.srt`.
    if (language != "hi" || languageTags.size < 2) return language
    return languageOfTag(languageTags[languageTags.lastIndex - 1]) ?: language
}

private fun languageOfTag(text: String): String? {
    val tag = text.split(
        '&',
        '-',
        '_',
        '+',
    ).first()
    return when {
        tag in chineseTags -> "zh"
        tag.length == 2 && tag in Locale.getISOLanguages() -> tag
        tag.length == 3 && Locale.getISOLanguages().any { Locale(it).isO3Language == tag } -> tag
        else -> otherTags[tag]
    }
}
