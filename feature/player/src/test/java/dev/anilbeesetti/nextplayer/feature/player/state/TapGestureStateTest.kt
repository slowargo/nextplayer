package dev.anilbeesetti.nextplayer.feature.player.state

import androidx.compose.runtime.mutableStateOf
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import dev.anilbeesetti.nextplayer.core.model.DoubleTapGesture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class TapGestureStateTest {
    @Test
    fun swipeAdjustsTheConfiguredSpeedAndReleaseRestoresPreviousPlaybackSpeed() = runTest {
        val player = mock(Player::class.java)
        `when`(player.isPlaying).thenReturn(true)
        `when`(player.playbackParameters).thenReturn(PlaybackParameters(1.25f))
        val gestures = TapGestureState(
            player = player,
            seekIncrementMillis = 10_000L,
            coroutineScope = this,
            longPressSpeed = 2.5f,
            doubleTapGesture = DoubleTapGesture.NONE,
        )

        assertTrue(gestures.canStartLongPress())
        gestures.handleLongPress()
        assertFalse(gestures.updateLongPressSpeed(0.001f))
        assertTrue(gestures.updateLongPressSpeed(0.1f))
        assertTrue(gestures.updateLongPressSpeed(0.5f))
        assertFalse(gestures.updateLongPressSpeed(0.6f))
        assertTrue(gestures.updateLongPressSpeed(-0.5f))
        gestures.handleOnLongPressRelease()
        assertFalse(gestures.isLongPressGestureInAction)

        gestures.handleLongPress()
        gestures.handleOnLongPressRelease()
        gestures.handleOnLongPressRelease()
        assertFalse(gestures.updateLongPressSpeed(0.2f))

        val calls = inOrder(player)
        calls.verify(player).setPlaybackSpeed(2.5f)
        calls.verify(player).setPlaybackSpeed(3.3f)
        calls.verify(player).setPlaybackSpeed(4f)
        calls.verify(player).setPlaybackSpeed(0.5f)
        calls.verify(player).setPlaybackSpeed(1.25f)
        calls.verify(player).setPlaybackSpeed(2.5f)
        calls.verify(player).setPlaybackSpeed(1.25f)
        verify(
            player,
            times(2),
        ).setPlaybackSpeed(1.25f)
    }

    @Test
    fun lockedSpeedAlwaysReturnsToTheSpeedBeforeTheFirstLock() = runTest {
        val player = mock(Player::class.java)
        var speed = 1.7f
        `when`(player.playbackParameters).thenAnswer { PlaybackParameters(speed) }
        `when`(player.setPlaybackSpeed(anyFloat())).thenAnswer {
            speed = it.getArgument(0)
            null
        }
        val gestures = TapGestureState(
            player = player,
            seekIncrementMillis = 10_000L,
            coroutineScope = this,
            longPressSpeed = 4f,
            doubleTapGesture = DoubleTapGesture.NONE,
        )

        gestures.handleLongPress()
        gestures.updateLongPressSpeed(-0.2f)
        gestures.handleReleaseActionChange(SpeedReleaseAction.LOCK)
        gestures.handleOnLongPressRelease()
        assertEquals(
            2.4f,
            speed,
        )

        // A plain hold returns to the locked speed, and so does an interrupted one.
        gestures.handleLongPress()
        assertEquals(
            4f,
            speed,
        )
        gestures.handleOnLongPressRelease()
        assertEquals(
            2.4f,
            speed,
        )
        gestures.handleLongPress()
        gestures.handleReleaseActionChange(SpeedReleaseAction.LOCK)
        gestures.cancelLongPress()
        assertEquals(
            2.4f,
            speed,
        )
        assertEquals(
            2.4f,
            gestures.activeLongPressSpeed,
        )

        gestures.handleLongPress()
        gestures.handleReleaseActionChange(SpeedReleaseAction.LOCK)
        gestures.handleOnLongPressRelease()
        assertEquals(
            4f,
            speed,
        )

        gestures.unlockSpeed()
        assertEquals(
            1.7f,
            speed,
        )
        assertNull(gestures.speedLock)
    }

    @Test
    fun unlockingWithALongPressSkipsTheLockedSpeed() = runTest {
        val player = mock(Player::class.java)
        var speed = 1.7f
        `when`(player.playbackParameters).thenAnswer { PlaybackParameters(speed) }
        `when`(player.setPlaybackSpeed(anyFloat())).thenAnswer {
            speed = it.getArgument(0)
            null
        }
        val gestures = TapGestureState(
            player = player,
            seekIncrementMillis = 10_000L,
            coroutineScope = this,
            longPressSpeed = 4f,
            doubleTapGesture = DoubleTapGesture.NONE,
        )
        gestures.handleLongPress()
        gestures.updateLongPressSpeed(-0.2f)
        gestures.handleReleaseActionChange(SpeedReleaseAction.LOCK)
        gestures.handleOnLongPressRelease()

        // An interrupted hold keeps the lock.
        gestures.handleLongPress()
        gestures.handleReleaseActionChange(SpeedReleaseAction.UNLOCK)
        gestures.cancelLongPress()
        assertEquals(
            2.4f,
            gestures.speedLock?.speed,
        )

        gestures.handleLongPress()
        gestures.handleReleaseActionChange(SpeedReleaseAction.UNLOCK)
        gestures.handleOnLongPressRelease()
        assertNull(gestures.speedLock)

        val calls = inOrder(player)
        calls.verify(player).setPlaybackSpeed(4f)
        calls.verify(player).setPlaybackSpeed(2.4f)
        calls.verify(player).setPlaybackSpeed(4f)
        calls.verify(player).setPlaybackSpeed(2.4f)
        calls.verify(player).setPlaybackSpeed(4f)
        calls.verify(player).setPlaybackSpeed(1.7f)
        verify(
            player,
            times(6),
        ).setPlaybackSpeed(anyFloat())
    }

    @Test
    fun aSecondWindowTakesOverTheLockedSpeed() = runTest {
        val player = mock(Player::class.java)
        `when`(player.playbackParameters).thenReturn(PlaybackParameters(1.7f))
        val speedLock = mutableStateOf<SpeedLock?>(null)
        fun window() = TapGestureState(
            player = player,
            seekIncrementMillis = 10_000L,
            coroutineScope = this,
            longPressSpeed = 2.5f,
            doubleTapGesture = DoubleTapGesture.NONE,
            speedLockState = speedLock,
        )
        val first = window()
        first.handleLongPress()
        first.updateLongPressSpeed(0.1f)
        first.handleReleaseActionChange(SpeedReleaseAction.LOCK)
        first.handleOnLongPressRelease()

        val second = window()
        assertEquals(
            3.3f,
            second.activeLongPressSpeed,
        )
        second.unlockSpeed()

        verify(player).setPlaybackSpeed(1.7f)
        assertNull(first.speedLock)
    }

    @Test
    fun disabledLongPressDoesNotStartWhilePlaying() = runTest {
        val player = mock(Player::class.java)
        `when`(player.isPlaying).thenReturn(true)
        val gestures = TapGestureState(
            player = player,
            seekIncrementMillis = 10_000L,
            useLongPressGesture = false,
            coroutineScope = this,
            doubleTapGesture = DoubleTapGesture.NONE,
        )

        assertFalse(gestures.canStartLongPress())
    }
}
