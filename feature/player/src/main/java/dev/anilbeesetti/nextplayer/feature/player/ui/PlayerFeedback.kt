package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import dev.anilbeesetti.nextplayer.core.ui.R as coreUiR
import dev.anilbeesetti.nextplayer.core.ui.components.thenIf
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.extensions.copy
import dev.anilbeesetti.nextplayer.feature.player.extensions.formatted
import dev.anilbeesetti.nextplayer.feature.player.state.SpeedReleaseAction
import dev.anilbeesetti.nextplayer.feature.player.state.TapGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.VerticalGesture
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

@Composable
internal fun InfoView(
    modifier: Modifier = Modifier,
    info: String,
    textStyle: TextStyle = MaterialTheme.typography.headlineMedium.copy(
        fontWeight = FontWeight.Bold,
    ),
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = info,
            style = textStyle,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Shows the cumulative amount skipped by repeated D-pad left/right seeks while the controls are
 * hidden, along with the resulting position. Fades out shortly after the last seek.
 */
@Composable
internal fun BoxScope.DpadSeekIndicator(visible: Boolean, offsetMs: Long, positionMs: Long) {
    AnimatedVisibility(
        modifier = Modifier.align(Alignment.Center),
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black.copy(alpha = 0.6f),
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = 20.dp,
                    vertical = 12.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    painter = painterResource(coreUiR.drawable.ic_fast),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(28.dp)
                        .rotate(degrees = if (offsetMs < 0) 180f else 0f),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${if (offsetMs >= 0) "+" else "-"}${abs(
                            n = offsetMs,
                        ).milliseconds.inWholeSeconds}s",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        text = positionMs.milliseconds.formatted(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.8f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.PlayerGestureIndicators(
    tapGestureState: TapGestureState,
    titleBarHeight: Dp?,
    canUnlockSpeed: Boolean,
    isInPictureInPicture: Boolean,
) {
    DoubleTapIndicator(tapGestureState = tapGestureState)

    val isAdjusting = tapGestureState.isLongPressGestureInAction
    val releaseAction = tapGestureState.releaseAction
    val speedLock = tapGestureState.speedLock
    val isLocked = speedLock != null && !isAdjusting
    // Once locked, the label stays on the picture, so it moves out of the way unless the controls
    // are shown. The insets keep it clear of a camera hole in portrait.
    val isResting = isLocked && titleBarHeight == null
    val cutoutHeight = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    PlaybackSpeedGestureIndicator(
        modifier = Modifier.align(Alignment.TopCenter),
        visible = (isAdjusting || isLocked) && !isInPictureInPicture,
        speed = speedLock?.originalSpeed.takeIf { releaseAction == SpeedReleaseAction.UNLOCK }
            ?: tapGestureState.activeLongPressSpeed,
        hasSwiped = tapGestureState.hasSwipedDuringLongPress ||
            releaseAction != SpeedReleaseAction.RESTORE,
        icon = when {
            releaseAction == SpeedReleaseAction.UNLOCK -> NextIcons.LockOpen
            releaseAction == SpeedReleaseAction.LOCK || isLocked -> NextIcons.Lock
            else -> NextIcons.FastForward
        },
        hint = if (speedLock != null) {
            coreUiR.string.swipe_to_adjust_or_unlock_playback_speed
        } else {
            coreUiR.string.swipe_to_adjust_playback_speed
        },
        isAdjusting = isAdjusting,
        isFaded = isResting,
        topPadding = if (isResting) {
            cutoutHeight + 4.dp
        } else {
            maxOf(
                SpeedLabelTopPadding,
                // A hold hides the controls a moment later, so do not start below them.
                titleBarHeight?.takeIf { !isAdjusting } ?: 0.dp,
            )
        },
        onUnlock = tapGestureState::unlockSpeed.takeIf { isLocked && canUnlockSpeed },
    )
}

private val SpeedLabelTopPadding = 24.dp

/** Everything about the label that must not change any more while it fades out. */
private data class SpeedLabelLook(
    val speed: Float,
    val icon: ImageVector,
    val isFaded: Boolean,
    val topPadding: Dp,
)

@Composable
internal fun PlaybackSpeedGestureIndicator(
    visible: Boolean,
    speed: Float,
    hasSwiped: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector = NextIcons.FastForward,
    @StringRes hint: Int = coreUiR.string.swipe_to_adjust_playback_speed,
    isAdjusting: Boolean = visible,
    isFaded: Boolean = false,
    topPadding: Dp = SpeedLabelTopPadding,
    onUnlock: (() -> Unit)? = null,
) {
    var hintWithinTimeout by remember { mutableStateOf(false) }
    // Letting go may lock or unlock the speed, which must not change the hint as it fades out.
    var shownHint by remember { mutableIntStateOf(hint) }
    if (isAdjusting) shownHint = hint
    LaunchedEffect(isAdjusting) {
        if (isAdjusting) {
            hintWithinTimeout = true
            delay(3.seconds)
            hintWithinTimeout = false
        }
    }

    val showHint = hintWithinTimeout && isAdjusting && !hasSwiped
    val cornerPercent by animateIntAsState(targetValue = if (showHint) 30 else 50)
    var look by remember {
        mutableStateOf(
            SpeedLabelLook(
                speed,
                icon,
                isFaded,
                topPadding,
            ),
        )
    }
    if (visible) {
        look = SpeedLabelLook(
            speed,
            icon,
            isFaded,
            topPadding,
        )
    }
    AnimatedVisibility(
        modifier = modifier,
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        // Animated in here so that a label that appears again starts in the right place.
        val fade by animateFloatAsState(targetValue = if (look.isFaded) 1f else 0f)
        val animatedTopPadding by animateDpAsState(targetValue = look.topPadding)
        val touchPaddingTop = minOf(
            8.dp,
            animatedTopPadding,
        )
        Surface(
            // Everything after the click belongs to the touch target. Its size does not follow the
            // shrinking label, so the label stays as easy to hit.
            modifier = Modifier
                .padding(top = animatedTopPadding - touchPaddingTop)
                .thenIf(condition = onUnlock != null) {
                    clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Button,
                        onClick = { onUnlock?.invoke() },
                    )
                }
                .heightIn(min = 52.dp)
                .wrapContentHeight(align = Alignment.Top)
                .padding(top = touchPaddingTop)
                .padding(horizontal = if (look.isFaded) 14.dp else 8.dp)
                .padding(bottom = 8.dp),
            shape = RoundedCornerShape(percent = cornerPercent),
            color = Color.Black.copy(
                alpha = lerp(
                    0.56f,
                    0.2f,
                    fade,
                ),
            ),
            contentColor = Color.White.copy(
                alpha = lerp(
                    1f,
                    0.6f,
                    fade,
                ),
            ),
        ) {
            val shadowColor = Color.Black.copy(alpha = 0.5f * fade)
            Column(
                modifier = Modifier.padding(
                    horizontal = lerp(
                        16.dp,
                        10.dp,
                        fade,
                    ),
                    vertical = lerp(
                        8.dp,
                        4.dp,
                        fade,
                    ),
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val speedLabel = stringResource(
                    if (onUnlock != null) {
                        coreUiR.string.unlock_playback_speed
                    } else {
                        coreUiR.string.fast_playback_speed
                    },
                    look.speed,
                )
                Row(
                    modifier = Modifier.clearAndSetSemantics { contentDescription = speedLabel },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RollingPlaybackSpeed(
                        speed = look.speed,
                        shadowColor = shadowColor,
                    )
                    Box {
                        Icon(
                            imageVector = look.icon,
                            contentDescription = null,
                            modifier = Modifier
                                .offset(
                                    x = 0.5.dp,
                                    y = 0.5.dp,
                                )
                                .size(18.dp),
                            tint = shadowColor,
                        )
                        Icon(
                            imageVector = look.icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = showHint,
                    enter = fadeIn(),
                    exit = fadeOut() + shrinkOut(shrinkTowards = Alignment.TopCenter),
                ) {
                    Text(
                        text = stringResource(shownHint),
                        modifier = Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun RollingPlaybackSpeed(speed: Float, shadowColor: Color) {
    val label = stringResource(
        coreUiR.string.playback_speed_multiplier,
        speed,
    )
    val style = MaterialTheme.typography.titleSmall.copy(
        fontFeatureSettings = "tnum",
        shadow = Shadow(
            color = shadowColor,
            offset = Offset(
                1f,
                1f,
            ),
            blurRadius = 4f,
        ),
    )

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.Bottom) {
            label.forEach { character ->
                if (character.isDigit()) {
                    AnimatedContent(
                        targetState = character to speed,
                        modifier = Modifier.clipToBounds(),
                        contentKey = { it.first },
                        transitionSpec = {
                            // Use the whole speed for direction, including when a digit wraps.
                            val direction = if (targetState.second > initialState.second) 1 else -1
                            val enter = slideInVertically(animationSpec = tween(160)) {
                                it * direction
                            }
                            val exit = slideOutVertically(animationSpec = tween(160)) {
                                -it * direction
                            }
                            enter togetherWith exit
                        },
                    ) { (digit, _) ->
                        Text(
                            text = digit.toString(),
                            style = style,
                        )
                    }
                } else {
                    Text(
                        text = character.toString(),
                        style = style,
                    )
                }
            }
        }
    }
}

@Composable
internal fun BoxScope.PlayerVerticalGestureIndicators(
    activeGesture: VerticalGesture?,
    volumePercentage: Int,
    maxVolumePercentage: Int,
    brightnessPercentage: Int,
    useMaterialYouControls: Boolean,
) {
    val systemBarsPadding = WindowInsets.systemBars.asPaddingValues()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .padding(
                systemBarsPadding.copy(
                    top = 0.dp,
                    bottom = 0.dp,
                ),
            )
            .padding(24.dp),
    ) {
        AnimatedVisibility(
            modifier = Modifier.align(Alignment.CenterStart),
            visible = activeGesture == VerticalGesture.VOLUME,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            VerticalProgressView(
                useMaterialYouControls = useMaterialYouControls,
                value = volumePercentage,
                maxValue = maxVolumePercentage,
                icon = painterResource(coreUiR.drawable.ic_volume),
            )
        }

        AnimatedVisibility(
            modifier = Modifier.align(Alignment.CenterEnd),
            visible = activeGesture == VerticalGesture.BRIGHTNESS,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            VerticalProgressView(
                useMaterialYouControls = useMaterialYouControls,
                value = brightnessPercentage,
                icon = painterResource(coreUiR.drawable.ic_brightness),
            )
        }
    }
}
