package dev.anilbeesetti.nextplayer.feature.player.state

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.media3.common.listen
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import dev.anilbeesetti.nextplayer.core.model.DoubleTapGesture
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Opening a video while another one is in picture-in-picture adds a second player window. Both
 * control the same session, so they share the lock.
 */
private val sharedSpeedLock = mutableStateOf<SpeedLock?>(value = null)

@UnstableApi
@Composable
fun rememberTapGestureState(
    player: Player,
    doubleTapGesture: DoubleTapGesture,
    seekIncrementMillis: Long,
    useLongPressGesture: Boolean,
    longPressSpeed: Float,
): TapGestureState {
    val coroutineScope = rememberCoroutineScope()
    val state = remember(
        player,
        doubleTapGesture,
        seekIncrementMillis,
        useLongPressGesture,
        longPressSpeed,
    ) {
        TapGestureState(
            player = player,
            doubleTapGesture = doubleTapGesture,
            seekIncrementMillis = seekIncrementMillis,
            useLongPressGesture = useLongPressGesture,
            longPressSpeed = longPressSpeed,
            coroutineScope = coroutineScope,
            speedLockState = sharedSpeedLock,
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(
        state,
        lifecycle,
    ) {
        // Only the window in use knows whether a change comes from its own long press.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { state.observe() }
    }
    LifecycleResumeEffect(key1 = state) {
        // Restore speed before the activity stops and releases the media controller.
        onPauseOrDispose { state.cancelLongPress() }
    }
    LifecycleStartEffect(key1 = state) {
        // Picture-in-picture only pauses the activity, so a locked speed survives there.
        onStopOrDispose { state.unlockSpeed() }
    }
    return state
}

@Stable
class TapGestureState(
    private val player: Player,
    private val seekIncrementMillis: Long,
    private val useLongPressGesture: Boolean = true,
    private val coroutineScope: CoroutineScope,
    private val longPressSpeed: Float = 2.0f,
    val doubleTapGesture: DoubleTapGesture,
    val interactionSource: MutableInteractionSource = MutableInteractionSource(),
    speedLockState: MutableState<SpeedLock?> = mutableStateOf(value = null),
) {
    var seekMillis by mutableLongStateOf(value = 0L)
    var isLongPressGestureInAction by mutableStateOf(value = false)
        private set
    var hasSwipedDuringLongPress by mutableStateOf(false)
        private set
    var releaseAction by mutableStateOf(SpeedReleaseAction.RESTORE)
        private set
    var speedLock: SpeedLock? by speedLockState
        private set
    var activeLongPressSpeed by mutableStateOf(speedLock?.speed ?: longPressSpeed)
        private set

    private var resetJob: Job? = null
    private var previousPlaybackSpeed = 1f

    fun handleDoubleTap(offset: Offset, size: IntSize) {
        if (!player.isCurrentMediaItemSeekable) return

        val action = when (doubleTapGesture) {
            DoubleTapGesture.FAST_FORWARD_AND_REWIND -> {
                val viewCenterX = size.width / 2
                when {
                    offset.x < viewCenterX -> DoubleTapAction.SEEK_BACKWARD
                    else -> DoubleTapAction.SEEK_FORWARD
                }
            }

            DoubleTapGesture.BOTH -> {
                val eventPositionX = offset.x / size.width
                when {
                    eventPositionX < 0.35 -> DoubleTapAction.SEEK_BACKWARD
                    eventPositionX > 0.65 -> DoubleTapAction.SEEK_FORWARD
                    else -> DoubleTapAction.PLAY_PAUSE
                }
            }

            DoubleTapGesture.PLAY_PAUSE -> DoubleTapAction.PLAY_PAUSE

            DoubleTapGesture.NONE -> return
        }

        when (action) {
            DoubleTapAction.SEEK_BACKWARD -> {
                player.seekTo(player.currentPosition - seekIncrementMillis)
                if (seekMillis > 0L) {
                    seekMillis = 0L
                }
                seekMillis -= seekIncrementMillis
                interactionSource.tryEmit(PressInteraction.Press(pressPosition = offset))
            }

            DoubleTapAction.SEEK_FORWARD -> {
                player.seekTo(player.currentPosition + seekIncrementMillis)
                if (seekMillis < 0L) {
                    seekMillis = 0L
                }
                seekMillis += seekIncrementMillis
                interactionSource.tryEmit(PressInteraction.Press(pressPosition = offset))
            }

            DoubleTapAction.PLAY_PAUSE -> {
                when (player.isPlaying) {
                    true -> player.pause()
                    false -> player.play()
                }
            }
        }
        resetDoubleTapSeekState()
    }

    /** Also pauses while the video is still buffering. */
    fun togglePlayPause() {
        Util.handlePlayPauseButtonAction(player)
    }

    fun canStartLongPress(): Boolean = useLongPressGesture && player.isPlaying

    fun handleLongPress() {
        previousPlaybackSpeed = player.playbackParameters.speed
        activeLongPressSpeed = longPressSpeed
        hasSwipedDuringLongPress = false
        releaseAction = SpeedReleaseAction.RESTORE
        isLongPressGestureInAction = true
        player.setPlaybackSpeed(longPressSpeed)
    }

    fun handleLongPressSwipe() {
        if (isLongPressGestureInAction) hasSwipedDuringLongPress = true
    }

    fun updateLongPressSpeed(horizontalFraction: Float): Boolean {
        if (!isLongPressGestureInAction) return false

        val minimumSpeed = minOf(
            0.5f,
            longPressSpeed,
        )
        val speed = (longPressSpeed + horizontalFraction * 8.1f).coerceIn(
            minimumSpeed,
            4f,
        )
        val roundedSpeed = (speed * 10).roundToInt() / 10f
        if (roundedSpeed == activeLongPressSpeed) return false

        activeLongPressSpeed = roundedSpeed
        player.setPlaybackSpeed(roundedSpeed)
        return true
    }

    fun handleReleaseActionChange(action: SpeedReleaseAction) {
        if (isLongPressGestureInAction) releaseAction = action
    }

    fun handleOnLongPressRelease() {
        if (!isLongPressGestureInAction) return

        when (releaseAction) {
            SpeedReleaseAction.RESTORE -> cancelLongPress()

            SpeedReleaseAction.LOCK -> lockSpeed()

            SpeedReleaseAction.UNLOCK -> {
                // Return straight to the original speed, without passing through the locked one.
                speedLock?.let { previousPlaybackSpeed = it.originalSpeed }
                speedLock = null
                cancelLongPress()
            }
        }
    }

    private fun lockSpeed() {
        isLongPressGestureInAction = false
        releaseAction = SpeedReleaseAction.RESTORE
        val originalSpeed = speedLock?.originalSpeed ?: previousPlaybackSpeed
        speedLock = SpeedLock(
            speed = activeLongPressSpeed,
            originalSpeed = originalSpeed,
        ).takeIf { it.speed != originalSpeed }
    }

    fun cancelLongPress() {
        if (!isLongPressGestureInAction) return

        isLongPressGestureInAction = false
        releaseAction = SpeedReleaseAction.RESTORE
        speedLock?.let { activeLongPressSpeed = it.speed }
        player.setPlaybackSpeed(previousPlaybackSpeed)
    }

    fun unlockSpeed() {
        val lock = speedLock ?: return
        speedLock = null
        player.setPlaybackSpeed(lock.originalSpeed)
    }

    /** Drops the lock without touching the speed once the user picks another one elsewhere. */
    suspend fun observe() {
        player.listen { events ->
            if (events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) &&
                !isLongPressGestureInAction &&
                player.playbackParameters.speed != speedLock?.speed
            ) {
                speedLock = null
            }
        }
    }

    private fun resetDoubleTapSeekState() {
        resetJob?.cancel()
        resetJob = coroutineScope.launch {
            delay(750.milliseconds)
            seekMillis = 0L
        }
    }
}

/** A speed kept after a long press, and the one to return to. */
data class SpeedLock(val speed: Float, val originalSpeed: Float)

/** What lifting the finger does to the speed at the end of a long press. */
enum class SpeedReleaseAction {
    /** Returns to the speed before the long press, which may be a locked one. */
    RESTORE,
    LOCK,
    UNLOCK,
}

enum class DoubleTapAction {
    SEEK_BACKWARD,
    SEEK_FORWARD,
    PLAY_PAUSE,
}
