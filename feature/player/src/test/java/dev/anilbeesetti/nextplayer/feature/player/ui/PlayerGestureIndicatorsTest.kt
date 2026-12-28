package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import dev.anilbeesetti.nextplayer.core.model.DoubleTapGesture
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.feature.player.state.SpeedReleaseAction
import dev.anilbeesetti.nextplayer.feature.player.state.TapGestureState
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [36],
    qualifiers = "w800dp-h400dp-land",
)
class PlayerGestureIndicatorsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val scope = MainScope()
    private val gestures = TapGestureState(
        player = mock(Player::class.java).also {
            `when`(it.playbackParameters).thenReturn(PlaybackParameters(1.7f))
        },
        seekIncrementMillis = 10_000L,
        coroutineScope = scope,
        longPressSpeed = 2.5f,
        doubleTapGesture = DoubleTapGesture.NONE,
    )
    private var titleBarHeight by mutableStateOf<Dp?>(null)
    private var canUnlockSpeed by mutableStateOf(true)

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun lockedLabelRestsAtTheEdgeAndMovesBelowTheTitleBar() {
        showIndicators()
        composeRule.runOnIdle { gestures.handleLongPress() }
        // The label's own padding comes on top of its distance to the edge.
        speedLabel().assertTopPositionInRootIsEqualTo(32.dp)

        lockSpeed()
        speedLabel(isUnlockable = true).assertTopPositionInRootIsEqualTo(8.dp)

        composeRule.runOnIdle { titleBarHeight = 100.dp }
        speedLabel(isUnlockable = true).assertTopPositionInRootIsEqualTo(108.dp)
    }

    @Test
    fun holdingWhileTheControlsAreShownStartsAtTheUsualPlace() {
        titleBarHeight = 100.dp
        showIndicators()

        composeRule.runOnIdle { gestures.handleLongPress() }
        speedLabel().assertTopPositionInRootIsEqualTo(32.dp)
    }

    @Test
    fun touchingJustBelowTheRestingLabelStillUnlocks() {
        showIndicators()
        composeRule.runOnIdle { gestures.handleLongPress() }
        lockSpeed()

        tapCentreAt(80.dp)
        composeRule.runOnIdle { assertNotNull(gestures.speedLock) }
        tapCentreAt(50.dp)
        composeRule.runOnIdle { assertNull(gestures.speedLock) }
    }

    @Test
    fun lockedScreenKeepsTheLabelAtTheEdgeButIgnoresTaps() {
        canUnlockSpeed = false
        showIndicators()
        composeRule.runOnIdle { gestures.handleLongPress() }
        lockSpeed()

        speedLabel().assertTopPositionInRootIsEqualTo(8.dp).assertHasNoClickAction()
        tapCentreAt(10.dp)
        composeRule.runOnIdle { assertNotNull(gestures.speedLock) }
    }

    @Test
    fun labelDoesNotMoveWhileItFadesOutOrWhenItAppearsAgain() {
        showIndicators()
        composeRule.runOnIdle { gestures.handleLongPress() }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false

        change { gestures.handleOnLongPressRelease() }
        composeRule.mainClock.advanceTimeBy(100)
        speedLabel().assertTopPositionInRootIsEqualTo(32.dp)
        composeRule.mainClock.advanceTimeBy(1_000)
        speedLabel().assertDoesNotExist()

        change { gestures.handleLongPress() }
        composeRule.mainClock.advanceTimeBy(1_000)
        change {
            gestures.handleReleaseActionChange(SpeedReleaseAction.LOCK)
            gestures.handleOnLongPressRelease()
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        change { gestures.unlockSpeed() }
        composeRule.mainClock.advanceTimeBy(100)
        speedLabel().assertTopPositionInRootIsEqualTo(8.dp)
        composeRule.mainClock.advanceTimeBy(1_000)

        change { gestures.handleLongPress() }
        composeRule.mainClock.advanceTimeBy(100)
        speedLabel().assertTopPositionInRootIsEqualTo(32.dp)
    }

    @Test
    fun labelKeepsShowingTheRestoredSpeedAsItFadesOut() {
        showIndicators()
        composeRule.runOnIdle { gestures.handleLongPress() }
        lockSpeed()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false

        change { gestures.handleLongPress() }
        composeRule.mainClock.advanceTimeBy(500)
        val unlockHint = composeRule.activity.getString(
            R.string.swipe_to_adjust_or_unlock_playback_speed,
        )
        composeRule.onNodeWithText(unlockHint).assertExists()
        change { gestures.handleReleaseActionChange(SpeedReleaseAction.UNLOCK) }
        composeRule.mainClock.advanceTimeBy(50)
        speedLabel(speed = 1.7f).assertExists()

        change { gestures.handleOnLongPressRelease() }
        composeRule.mainClock.advanceTimeBy(100)
        speedLabel(speed = 1.7f).assertTopPositionInRootIsEqualTo(32.dp)
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.swipe_to_adjust_playback_speed),
        ).assertDoesNotExist()
    }

    /** With a stopped clock, recomposition needs to be told about the change. */
    private fun change(block: () -> Unit) = composeRule.runOnUiThread {
        block()
        Snapshot.sendApplyNotifications()
    }

    private fun showIndicators() = composeRule.setContent {
        Box(Modifier.fillMaxSize()) {
            PlayerGestureIndicators(
                tapGestureState = gestures,
                titleBarHeight = titleBarHeight,
                canUnlockSpeed = canUnlockSpeed,
                isInPictureInPicture = false,
            )
        }
    }

    private fun lockSpeed() = composeRule.runOnIdle {
        gestures.handleReleaseActionChange(SpeedReleaseAction.LOCK)
        gestures.handleOnLongPressRelease()
    }

    private fun speedLabel(isUnlockable: Boolean = false, speed: Float = 2.5f) =
        composeRule.onNodeWithContentDescription(
            composeRule.activity.getString(
                if (isUnlockable) R.string.unlock_playback_speed else R.string.fast_playback_speed,
                speed,
            ),
            useUnmergedTree = true,
        )

    private fun tapCentreAt(y: Dp) = composeRule.onRoot().performTouchInput {
        click(
            Offset(
                centerX,
                y.toPx(),
            ),
        )
    }
}
