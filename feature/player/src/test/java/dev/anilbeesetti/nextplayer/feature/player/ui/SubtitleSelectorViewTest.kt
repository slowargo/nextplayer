package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.feature.player.ui.preview.rememberPreviewPlayer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w915dp-h411dp-land")
class SubtitleSelectorViewTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var preferences by mutableStateOf(PlayerPreferences())

    @Test
    fun textStyleCanBeChangedFromThePanel() {
        showPanel()

        val slider = composeRule.onNodeWithContentDescription(string(R.string.subtitle_text_size))
        slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(32f) }
        composeRule.runOnIdle {
            assertEquals(
                32,
                preferences.subtitleTextSize,
            )
        }

        composeRule.onNodeWithContentDescription(string(R.string.reset)).performClick()
        composeRule.runOnIdle {
            assertEquals(
                PlayerPreferences.DEFAULT_SUBTITLE_TEXT_SIZE,
                preferences.subtitleTextSize,
            )
        }

        composeRule.onNodeWithText(string(R.string.subtitle_text_bold))
            .performScrollTo().assertIsOn().performClick().assertIsOff()
        composeRule.onNodeWithText(string(R.string.subtitle_background))
            .performScrollTo().assertIsOff().performClick().assertIsOn()
    }

    @Test
    fun movedSubtitlesCanBeResetFromThePanel() {
        preferences = PlayerPreferences(
            useSystemCaptionStyle = true,
            subtitleOffsetY = -0.3f,
        )
        showPanel()

        composeRule.onNodeWithText(string(R.string.reset_subtitle_position))
            .performScrollTo().assertIsEnabled().performClick().assertIsNotEnabled()
    }

    @Test
    fun styleOptionsAreHiddenWithTheSystemCaptionStyle() {
        preferences = PlayerPreferences(useSystemCaptionStyle = true)
        showPanel()

        composeRule.onNodeWithText(string(R.string.open_subtitle)).assertExists()
        composeRule.onNodeWithText(string(R.string.subtitle_color)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.subtitle_text_size)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.subtitle_text_bold)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.subtitle_background)).assertDoesNotExist()
    }

    private fun showPanel() {
        composeRule.setContent {
            NextPlayerTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    SubtitleSelectorView(
                        show = true,
                        player = rememberPreviewPlayer(),
                        onSelectSubtitleClick = {},
                        playerPreferences = preferences,
                        onSubtitleColorChanged = {
                            preferences = preferences.copy(subtitleColor = it)
                        },
                        onSubtitleTextSizeChanged = {
                            preferences = preferences.copy(subtitleTextSize = it)
                        },
                        onSubtitleTextBoldChanged = {
                            preferences = preferences.copy(subtitleTextBold = it)
                        },
                        onSubtitleBackgroundChanged = {
                            preferences = preferences.copy(subtitleBackground = it)
                        },
                        onResetSubtitlePosition = {
                            preferences = preferences.copy(subtitleOffsetY = 0f)
                        },
                        onDismiss = {},
                    )
                }
            }
        }
    }

    private fun string(id: Int): String = composeRule.activity.getString(id)
}
