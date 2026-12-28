package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.media3.common.ForwardingPlayer
import androidx.media3.exoplayer.ExoPlayer
import dev.anilbeesetti.nextplayer.core.model.DoubleTapGesture
import dev.anilbeesetti.nextplayer.core.model.VideoContentScale
import dev.anilbeesetti.nextplayer.feature.player.PlayerActivity
import dev.anilbeesetti.nextplayer.feature.player.state.BrightnessState
import dev.anilbeesetti.nextplayer.feature.player.state.ControlsVisibilityState
import dev.anilbeesetti.nextplayer.feature.player.state.PictureInPictureState
import dev.anilbeesetti.nextplayer.feature.player.state.SeekGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.SubtitlePositionState
import dev.anilbeesetti.nextplayer.feature.player.state.TapGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.VolumeAndBrightnessGestureState
import dev.anilbeesetti.nextplayer.feature.player.state.VolumeState
import dev.anilbeesetti.nextplayer.feature.player.state.rememberVideoZoomAndContentScaleState
import kotlin.time.Duration.Companion.seconds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlayerTapAndHoldGesturesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var exoPlayer: ExoPlayer
    private lateinit var volumeAndBrightness: VolumeAndBrightnessGestureState
    private val speeds = mutableListOf<Float>()
    private var seeks = 0
    private var isPlaying = true
    private var showGestures by mutableStateOf(true)
    private var tapCenterToPause by mutableStateOf(false)
    private lateinit var controls: ControlsVisibilityState

    @Before
    fun setUp() {
        exoPlayer = composeRule.runOnIdle { ExoPlayer.Builder(composeRule.activity).build() }
        setGestureContent()
    }

    @After
    fun tearDown() {
        composeRule.runOnIdle { exoPlayer.release() }
    }

    @Test
    fun movingSidewaysWhileHoldingChangesTheSpeedUntilRelease() {
        holdThenMoveBy(
            Offset(
                120f,
                0f,
            ),
        )

        composeRule.runOnIdle {
            assertEquals(
                0,
                seeks,
            )
            assertEquals(
                3f,
                speeds.first(),
            )
            assertEquals(
                4f,
                speeds.last(),
            )
        }
        release()
        composeRule.runOnIdle {
            assertEquals(
                1f,
                speeds.last(),
            )
        }
    }

    @Test
    fun movingUpWhileHoldingOnlyKeepsTheSpeed() {
        holdThenMoveBy(
            Offset(
                0f,
                -120f,
            ),
        )

        composeRule.runOnIdle {
            assertNull(volumeAndBrightness.activeGesture)
            assertEquals(
                listOf(3f),
                speeds,
            )
        }
        release()
        composeRule.runOnIdle {
            assertEquals(
                listOf(
                    3f,
                    1f,
                ),
                speeds,
            )
        }
    }

    @Test
    fun swipesWorkAgainAfterTheHoldIsReleased() {
        holdThenMoveBy(
            Offset(
                120f,
                0f,
            ),
        )
        release()

        moveWithoutHoldingBy(
            Offset(
                120f,
                0f,
            ),
        )
        release()
        composeRule.runOnIdle { assertTrue(seeks > 0) }

        moveWithoutHoldingBy(
            Offset(
                0f,
                -120f,
            ),
        )
        composeRule.runOnIdle { assertNotNull(volumeAndBrightness.activeGesture) }
        release()
    }

    @Test
    fun removingTheGesturesDuringAHoldRestoresTheSpeed() {
        composeRule.onNodeWithTag("gestures").performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnIdle {
            assertEquals(
                listOf(3f),
                speeds,
            )
            showGestures = false
        }

        composeRule.runOnIdle {
            assertEquals(
                listOf(
                    3f,
                    1f,
                ),
                speeds,
            )
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun tappingTheMiddlePausesAndResumesAtOnceWithoutTogglingControls() {
        enableTapToPause()

        tapAt(
            0.5f,
            0.3f,
        )
        composeRule.runOnIdle { assertFalse(exoPlayer.playWhenReady) }
        tapAt(
            0.5f,
            0.3f,
        )
        composeRule.runOnIdle { assertTrue(exoPlayer.playWhenReady) }

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnIdle {
            assertTrue(controls.controlsVisible)
            assertEquals(
                0,
                seeks,
            )
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun tappingBelowOrBesideTheMiddleStillTogglesControls() {
        enableTapToPause()

        listOf(
            0.5f to 0.8f,
            0.1f to 0.3f,
            0.9f to 0.3f,
        ).forEach { (x, y) ->
            val wasVisible = controls.controlsVisible
            tapAt(
                x,
                y,
            )
            composeRule.mainClock.advanceTimeBy(1_000)
            composeRule.runOnIdle {
                assertEquals(
                    !wasVisible,
                    controls.controlsVisible,
                )
                assertTrue(exoPlayer.playWhenReady)
            }
        }

        composeRule.onNodeWithTag("gestures").performTouchInput {
            doubleClick(
                percentOffset(
                    0.9f,
                    0.3f,
                ),
            )
        }
        composeRule.runOnIdle {
            assertEquals(
                1,
                seeks,
            )
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun holdingOrUsingTwoFingersInTheMiddleDoesNotPause() {
        enableTapToPause()
        val gestures = composeRule.onNodeWithTag("gestures")
        val middle = Offset(
            0.5f,
            0.3f,
        )

        gestures.performTouchInput {
            down(
                percentOffset(
                    middle.x,
                    middle.y,
                ),
            )
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        release()
        // A paused video has no speed gesture to take over the hold.
        composeRule.runOnIdle {
            isPlaying = false
            exoPlayer.playWhenReady = false
        }
        gestures.performTouchInput {
            down(
                percentOffset(
                    middle.x,
                    middle.y,
                ),
            )
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        release()
        composeRule.runOnIdle {
            assertFalse(exoPlayer.playWhenReady)
            assertTrue(controls.controlsVisible)
            exoPlayer.playWhenReady = true
        }

        gestures.performTouchInput {
            down(
                0,
                percentOffset(
                    middle.x,
                    middle.y,
                ),
            )
            down(
                1,
                percentOffset(
                    middle.x + 0.05f,
                    middle.y,
                ),
            )
            up(0)
            up(1)
        }
        composeRule.runOnIdle { assertTrue(exoPlayer.playWhenReady) }

        composeRule.runOnIdle { controls.lockControls() }
        tapAt(
            middle.x,
            middle.y,
        )
        composeRule.runOnIdle { assertTrue(exoPlayer.playWhenReady) }
    }

    @Test
    fun tappingTheMiddleTogglesControlsInPortrait() {
        enableTapToPause()
        tapAt(
            0.5f,
            0.3f,
        )
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnIdle {
            assertTrue(exoPlayer.playWhenReady)
            assertFalse(controls.controlsVisible)
        }
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun tappingTheMiddleTogglesControlsWhenTheOptionIsOff() {
        composeRule.runOnIdle { exoPlayer.playWhenReady = true }
        tapAt(
            0.5f,
            0.3f,
        )
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.runOnIdle {
            assertTrue(exoPlayer.playWhenReady)
            assertFalse(controls.controlsVisible)
        }
    }

    private fun enableTapToPause() {
        composeRule.runOnIdle {
            tapCenterToPause = true
            exoPlayer.playWhenReady = true
        }
    }

    private fun tapAt(x: Float, y: Float) {
        composeRule.onNodeWithTag("gestures").performTouchInput {
            click(
                percentOffset(
                    x,
                    y,
                ),
            )
        }
    }

    private fun holdThenMoveBy(distance: Offset) {
        composeRule.onNodeWithTag("gestures").performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(1_000)
        moveBy(distance)
    }

    private fun moveWithoutHoldingBy(distance: Offset) {
        composeRule.onNodeWithTag("gestures").performTouchInput { down(center) }
        moveBy(distance)
    }

    private fun moveBy(distance: Offset) {
        composeRule.onNodeWithTag("gestures").performTouchInput {
            repeat(6) { moveBy(distance / 6f) }
        }
    }

    private fun release() {
        composeRule.onNodeWithTag("gestures").performTouchInput { up() }
    }

    private fun setGestureContent() {
        val player = object : ForwardingPlayer(exoPlayer) {
            override fun getDuration(): Long = 60_000
            override fun getCurrentPosition(): Long = 30_000
            override fun isPlaying(): Boolean = this@PlayerTapAndHoldGesturesTest.isPlaying
            override fun getPlaybackState(): Int = STATE_READY
            override fun isCurrentMediaItemSeekable(): Boolean = true
            override fun seekTo(positionMs: Long) {
                seeks++
            }

            override fun setPlaybackSpeed(speed: Float) {
                speeds += speed
            }
        }
        android.provider.Settings.System.putFloat(
            composeRule.activity.contentResolver,
            android.provider.Settings.System.SCREEN_BRIGHTNESS,
            128f,
        )
        val brightnessActivity = Robolectric.buildActivity(PlayerActivity::class.java).get()
        composeRule.setContent {
            val scope = rememberCoroutineScope()
            val zoom = rememberVideoZoomAndContentScaleState(
                player = player,
                initialContentScale =
                    VideoContentScale.BEST_FIT,
                enableZoomGesture = true,
                enablePanGesture = true,
                onEvent = {},
            )
            val volumeState = remember {
                VolumeAndBrightnessGestureState(
                    VolumeState(
                        player,
                        composeRule.activity,
                        false,
                        scope,
                    ),
                    BrightnessState(brightnessActivity),
                    volumeGestureSensitivity = 1f,
                    brightnessGestureSensitivity = 1f,
                    coroutineScope = scope,
                ).also { volumeAndBrightness = it }
            }
            if (!showGestures) return@setContent
            PlayerGestures(
                modifier = Modifier.testTag("gestures"),
                controlsVisibilityState = remember {
                    ControlsVisibilityState(
                        player,
                        5.seconds,
                        scope,
                    ).also { controls = it }
                },
                tapGestureState = remember {
                    TapGestureState(
                        player,
                        10_000,
                        coroutineScope = scope,
                        longPressSpeed = 3f,
                        doubleTapGesture = DoubleTapGesture.BOTH,
                    )
                },
                pictureInPictureState = remember {
                    PictureInPictureState(
                        player,
                        composeRule.activity,
                    )
                },
                seekGestureState = remember { SeekGestureState(player) },
                videoZoomAndContentScaleState = zoom,
                volumeAndBrightnessGestureState = volumeState,
                subtitlePositionState = remember { SubtitlePositionState(0f) {} },
                hasSubtitles = false,
                canRepositionSubtitles = false,
                tapCenterToPause = tapCenterToPause,
            )
        }
    }
}
