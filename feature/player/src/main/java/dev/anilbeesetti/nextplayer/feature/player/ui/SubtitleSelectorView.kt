package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.model.SubtitleColor
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.NextOutlinedTextField
import dev.anilbeesetti.nextplayer.core.ui.components.NextSwitch
import dev.anilbeesetti.nextplayer.core.ui.components.SubtitleColorSelector
import dev.anilbeesetti.nextplayer.feature.player.extensions.getName
import dev.anilbeesetti.nextplayer.feature.player.state.SubtitleOptionsEvent
import dev.anilbeesetti.nextplayer.feature.player.state.rememberSubtitleOptionsState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberTracksState
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MIN_TEXT_SIZE = 10
private const val MAX_TEXT_SIZE = 60

@OptIn(UnstableApi::class)
@Composable
fun BoxScope.SubtitleSelectorView(
    modifier: Modifier = Modifier,
    show: Boolean,
    player: Player,
    onSelectSubtitleClick: () -> Unit,
    playerPreferences: PlayerPreferences,
    onSubtitleColorChanged: (SubtitleColor) -> Unit,
    onSubtitleTextSizeChanged: (Int) -> Unit,
    onSubtitleTextBoldChanged: (Boolean) -> Unit,
    onSubtitleBackgroundChanged: (Boolean) -> Unit,
    onResetSubtitlePosition: () -> Unit,
    onEvent: (SubtitleOptionsEvent) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val subtitleTracksState = rememberTracksState(
        player = player,
        C.TRACK_TYPE_TEXT,
    )
    val subtitleOptionsState = rememberSubtitleOptionsState(
        player = player,
        onEvent = onEvent,
    )

    OverlayView(
        modifier = modifier,
        show = show,
        title = stringResource(R.string.select_subtitle_track),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(state = rememberScrollState())
                .padding(bottom = 24.dp)
                .padding(horizontal = 24.dp)
                .selectableGroup(),
        ) {
            subtitleTracksState.tracks.forEachIndexed { index, track ->
                RadioButtonRow(
                    selected = track.isSelected,
                    text = track.mediaTrackGroup.getName(
                        C.TRACK_TYPE_TEXT,
                        index = index,
                    ),
                    onClick = {
                        subtitleTracksState.switchTrack(index = index)
                        onDismiss()
                    },
                )
            }
            RadioButtonRow(
                selected = subtitleTracksState.tracks.none { it.isSelected },
                text = stringResource(R.string.disable),
                onClick = {
                    subtitleTracksState.switchTrack(index = -1)
                    onDismiss()
                },
            )
            Spacer(modifier = Modifier.size(16.dp))
            FilledTonalButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onSelectSubtitleClick()
                    onDismiss()
                },
            ) { Text(text = stringResource(R.string.open_subtitle)) }
            // The system caption style brings its own look.
            if (!playerPreferences.useSystemCaptionStyle) {
                // The panel stays open so that the styles can be compared on the picture.
                Spacer(modifier = Modifier.size(16.dp))
                SubtitleStyleOptions(
                    playerPreferences = playerPreferences,
                    onColorChanged = onSubtitleColorChanged,
                    onTextSizeChanged = onSubtitleTextSizeChanged,
                    onTextBoldChanged = onSubtitleTextBoldChanged,
                    onBackgroundChanged = onSubtitleBackgroundChanged,
                )
            }
            Spacer(modifier = Modifier.size(16.dp))
            FilledTonalButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = playerPreferences.subtitleOffsetY != 0f,
                onClick = onResetSubtitlePosition,
            ) { Text(text = stringResource(R.string.reset_subtitle_position)) }
            Spacer(modifier = Modifier.size(16.dp))
            DelayInput(
                value = subtitleOptionsState.delayMilliseconds,
                onValueChange = { subtitleOptionsState.setDelay(delayMillis = it) },
            )
            Spacer(modifier = Modifier.size(16.dp))
            SpeedInput(
                value = subtitleOptionsState.speedMultiplier,
                onValueChange = { subtitleOptionsState.setSpeed(speed = it) },
            )
        }
    }
}

@Composable
private fun SubtitleStyleOptions(
    playerPreferences: PlayerPreferences,
    onColorChanged: (SubtitleColor) -> Unit,
    onTextSizeChanged: (Int) -> Unit,
    onTextBoldChanged: (Boolean) -> Unit,
    onBackgroundChanged: (Boolean) -> Unit,
) {
    Text(text = stringResource(R.string.subtitle_color))
    if (playerPreferences.applyEmbeddedStyles) {
        EmbeddedStyleHint(text = stringResource(R.string.subtitle_color_desc))
    }
    SubtitleColorSelector(
        selected = playerPreferences.subtitleColor,
        onSelect = onColorChanged,
    )
    Spacer(modifier = Modifier.size(16.dp))
    TextSizeSlider(
        value = playerPreferences.subtitleTextSize,
        onValueChange = onTextSizeChanged,
    )
    if (playerPreferences.applyEmbeddedStyles) {
        EmbeddedStyleHint(text = stringResource(R.string.subtitle_text_size_desc))
    }
    SwitchRow(
        text = stringResource(R.string.subtitle_text_bold),
        checked = playerPreferences.subtitleTextBold,
        onCheckedChange = onTextBoldChanged,
    )
    SwitchRow(
        text = stringResource(R.string.subtitle_background),
        checked = playerPreferences.subtitleBackground,
        onCheckedChange = onBackgroundChanged,
    )
}

@Composable
private fun EmbeddedStyleHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TextSizeSlider(value: Int, onValueChange: (Int) -> Unit) {
    val title = stringResource(R.string.subtitle_text_size)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = title,
            modifier = Modifier.weight(weight = 1f),
        )
        Text(text = value.toString())
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = value.toFloat(),
            valueRange = MIN_TEXT_SIZE.toFloat()..MAX_TEXT_SIZE.toFloat(),
            // One stop for each size, so that the arrow keys on a remote move by one.
            steps = MAX_TEXT_SIZE - MIN_TEXT_SIZE - 1,
            onValueChange = {
                val size = it.roundToInt()
                if (size != value) onValueChange(size)
            },
            modifier = Modifier
                .weight(weight = 1f)
                .semantics { contentDescription = title },
        )
        IconButton(onClick = { onValueChange(PlayerPreferences.DEFAULT_SUBTITLE_TEXT_SIZE) }) {
            Icon(
                painter = painterResource(R.drawable.ic_reset),
                contentDescription = stringResource(R.string.reset),
            )
        }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape = RoundedCornerShape(4.dp))
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(weight = 1f),
        )
        NextSwitch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

@Composable
private fun DelayInput(value: Long, onValueChange: (Long) -> Unit) {
    var valueString by remember {
        mutableStateOf(value = if (value == 0L) "0" else "%.2f".format(value / 1000.0))
    }

    LaunchedEffect(key1 = value) {
        val currentValue = valueString.toDoubleOrNull() ?: 0.0
        if (currentValue == (value / 1000.0)) return@LaunchedEffect
        valueString = if (value == 0L) "0" else "%.2f".format(value / 1000.0)
    }

    NumberChooserInput(
        title = stringResource(R.string.delay),
        value = valueString,
        suffix = { Text(text = "sec") },
        onValueChange = { newValue ->
            if (newValue.isBlank()) {
                valueString = ""
                onValueChange(0)
                return@NumberChooserInput
            }

            val cleanedValue = newValue.trimStart()

            if (cleanedValue == "-" || cleanedValue == ".") {
                valueString = cleanedValue
                return@NumberChooserInput
            }

            val decimalPattern = "^-?\\d*\\.?\\d{0,2}$".toRegex()
            if (!cleanedValue.matches(regex = decimalPattern)) {
                return@NumberChooserInput
            }

            valueString = cleanedValue

            runCatching {
                val doubleValue = cleanedValue.toDoubleOrNull() ?: 0.0
                val milliseconds = (doubleValue * 1000).roundToLong()
                onValueChange(milliseconds)
            }
        },
        onIncrement = { onValueChange(value + 100) },
        onDecrement = { onValueChange(value - 100) },
    )
}

@Composable
private fun SpeedInput(value: Float, onValueChange: (Float) -> Unit) {
    var valueString by remember {
        mutableStateOf(value = if (value == 1f) "1" else "%.2f".format(value))
    }

    LaunchedEffect(key1 = value) {
        val currentValue = valueString.toFloatOrNull() ?: 0.0
        if (currentValue == value) return@LaunchedEffect
        valueString = if (value == 1f) "1" else "%.2f".format(value)
    }

    NumberChooserInput(
        title = stringResource(R.string.speed),
        value = valueString,
        suffix = { Text(text = "x") },
        onValueChange = { newValue ->
            if (newValue.isBlank()) {
                valueString = ""
                onValueChange(1f)
                return@NumberChooserInput
            }

            val cleanedValue = newValue.trimStart()

            if (cleanedValue == ".") {
                valueString = cleanedValue
                return@NumberChooserInput
            }

            val decimalPattern = "^\\d*\\.?\\d{0,2}$".toRegex()
            if (!cleanedValue.matches(regex = decimalPattern)) {
                return@NumberChooserInput
            }

            valueString = cleanedValue

            runCatching {
                val floatValue = cleanedValue.toFloatOrNull() ?: 1f
                onValueChange(floatValue)
            }
        },
        onIncrement = { onValueChange(value + 0.1f) },
        onDecrement = { onValueChange(value - 0.1f) },
    )
}

@Composable
private fun NumberChooserInput(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    onIncrement: () -> Unit = {},
    onDecrement: () -> Unit = {},
    suffix: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        FilledTonalIconButton(
            onClick = {},
            modifier = Modifier.repeatingClickable(onClick = onDecrement),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_remove),
                contentDescription = null,
            )
        }
        NextOutlinedTextField(
            label = { Text(text = title) },
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(weight = 1f),
            suffix = suffix,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
            ),
        )
        FilledTonalIconButton(
            onClick = {},
            modifier = Modifier.repeatingClickable(onClick = onIncrement),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = null,
            )
        }
    }
}

private fun Modifier.repeatingClickable(
    enabled: Boolean = true,
    maxDelayMillis: Long = 200,
    minDelayMillis: Long = 5,
    delayDecayFactor: Float = .20f,
    onClick: () -> Unit,
): Modifier = composed {
    val updatedOnClick by rememberUpdatedState(newValue = onClick)

    this.pointerInput(key1 = enabled) {
        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val heldButtonJob = launch {
                    var currentDelayMillis = maxDelayMillis
                    while (enabled && down.pressed) {
                        updatedOnClick()
                        delay(timeMillis = currentDelayMillis)
                        val nextMillis =
                            currentDelayMillis - (currentDelayMillis * delayDecayFactor)
                        currentDelayMillis =
                            nextMillis.toLong().coerceAtLeast(minimumValue = minDelayMillis)
                    }
                }
                waitForUpOrCancellation()
                heldButtonJob.cancel()
            }
        }
    }
}
