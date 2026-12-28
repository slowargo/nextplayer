package dev.anilbeesetti.nextplayer.core.model

/** Text colors for subtitles. All are light, because the text is drawn with a black shadow. */
enum class SubtitleColor(val argb: Long) {
    WHITE(argb = 0xFFFFFFFF),
    LIGHT_GRAY(argb = 0xFFBDBDBD),
    YELLOW(argb = 0xFFFFEB3B),
    CYAN(argb = 0xFF80DEEA),
    GREEN(argb = 0xFFA5D6A7),
    ORANGE(argb = 0xFFFFB74D),
}
