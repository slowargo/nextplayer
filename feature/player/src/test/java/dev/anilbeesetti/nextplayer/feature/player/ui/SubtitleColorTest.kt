package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.LayoutDirection
import dev.anilbeesetti.nextplayer.core.model.Font
import dev.anilbeesetti.nextplayer.core.model.SubtitleColor
import dev.anilbeesetti.nextplayer.core.ui.components.PreferenceSubtitleColor
import dev.anilbeesetti.nextplayer.core.ui.components.SubtitleColorSelector
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubtitleColorTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun oneTapSelectsAColor() {
        var color by mutableStateOf(SubtitleColor.WHITE)
        composeRule.setContent {
            SubtitleColorSelector(
                selected = color,
                onSelect = { color = it },
            )
        }
        composeRule.onNodeWithContentDescription("White").assertIsSelected()

        composeRule.onNodeWithContentDescription("Yellow").performClick().assertIsSelected()

        composeRule.onNodeWithContentDescription("White").assertIsNotSelected()
        composeRule.runOnIdle {
            assertEquals(
                SubtitleColor.YELLOW,
                color,
            )
        }
    }

    @Test
    fun colorsCannotBeChosenWhileDisabled() {
        composeRule.setContent {
            Box {
                SubtitleColorSelector(
                    selected = SubtitleColor.WHITE,
                    onSelect = {},
                    enabled = false,
                )
            }
        }
        composeRule.onNodeWithContentDescription("Yellow").assertIsNotEnabled()
    }

    @Test
    fun leftAndRightKeysFollowTheLayoutDirection() {
        var color by mutableStateOf(SubtitleColor.YELLOW)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                ColorPreference(
                    color = color,
                    onSelect = { color = it },
                )
            }
        }
        val item = composeRule.onNodeWithTag("item")
        item.performSemanticsAction(SemanticsActions.RequestFocus)

        item.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.runOnIdle {
            assertEquals(
                SubtitleColor.CYAN,
                color,
            )
        }

        composeRule.runOnIdle { direction = LayoutDirection.Rtl }
        item.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.runOnIdle {
            assertEquals(
                SubtitleColor.YELLOW,
                color,
            )
        }
    }

    @Test
    fun theChosenColorIsUsedForTheSubtitleText() {
        for (color in SubtitleColor.entries) {
            val style = createCaptionStyle(
                context = composeRule.activity,
                configuration = configuration(color),
                highlighted = false,
            )
            assertEquals(
                color.argb.toInt(),
                style.foregroundColor,
            )
        }
    }

    @Composable
    private fun ColorPreference(color: SubtitleColor, onSelect: (SubtitleColor) -> Unit) {
        PreferenceSubtitleColor(
            title = "Color",
            description = null,
            icon = NextIcons.Appearance,
            selected = color,
            onSelect = onSelect,
            font = Font.DEFAULT,
            bold = true,
            showBackground = false,
            modifier = Modifier.testTag("item"),
        )
    }

    private fun configuration(color: SubtitleColor) = SubtitleConfiguration(
        useSystemCaptionStyle = false,
        showBackground = false,
        font = Font.DEFAULT,
        textSize = 20,
        textBold = true,
        textColor = color,
        applyEmbeddedStyles = true,
        useMaterialYouControls = false,
        controlsVisible = false,
    )
}
