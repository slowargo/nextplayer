package dev.anilbeesetti.nextplayer.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.anilbeesetti.nextplayer.core.model.Font
import dev.anilbeesetti.nextplayer.core.model.SubtitleColor
import dev.anilbeesetti.nextplayer.core.ui.R

/** Chooses the subtitle color and shows it, in the chosen [font], over a dark and a bright scene. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PreferenceSubtitleColor(
    title: String,
    description: String?,
    icon: ImageVector,
    selected: SubtitleColor,
    onSelect: (SubtitleColor) -> Unit,
    font: Font,
    bold: Boolean,
    showBackground: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    NextSegmentedListItem(
        // The item takes the D-pad focus as a whole, like a slider.
        modifier = modifier.onPreviewKeyEvent { event ->
            if (!enabled || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val step = when (event.key) {
                Key.DirectionLeft -> if (isRtl) 1 else -1
                Key.DirectionRight -> if (isRtl) -1 else 1
                else -> return@onPreviewKeyEvent false
            }
            SubtitleColor.entries.getOrNull(selected.ordinal + step)?.let(onSelect)
            true
        },
        enabled = enabled,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                description?.let { Text(text = it) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (enabled) 1f else 0.38f)
                        .clip(MaterialTheme.shapes.small)
                        .clearAndSetSemantics {},
                ) {
                    for (scene in listOf(
                        Color(0xFF1C1C1C),
                        Color(0xFFD6D6D6),
                    )) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(scene)
                                .padding(12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.subtitle_color_sample),
                                modifier = Modifier.background(
                                    if (showBackground) Color.Black else Color.Transparent,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    color = Color(selected.argb),
                                    fontSize = 18.sp,
                                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                                    fontFamily = font.toFontFamily(),
                                    shadow = Shadow(
                                        color = Color.Black,
                                        offset = Offset(
                                            2f,
                                            2f,
                                        ),
                                        blurRadius = 4f,
                                    ),
                                ),
                            )
                        }
                    }
                }
                SubtitleColorSelector(
                    selected = selected,
                    onSelect = onSelect,
                    enabled = enabled,
                )
            }
        },
        content = { Text(text = title) },
    )
}

private fun Font.toFontFamily(): FontFamily = when (this) {
    Font.DEFAULT -> FontFamily.Default
    Font.MONOSPACE -> FontFamily.Monospace
    Font.SANS_SERIF -> FontFamily.SansSerif
    Font.SERIF -> FontFamily.Serif
}
