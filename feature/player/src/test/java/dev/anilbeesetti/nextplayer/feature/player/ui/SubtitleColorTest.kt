package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.anilbeesetti.nextplayer.core.model.Font
import dev.anilbeesetti.nextplayer.core.model.SubtitleColor
import dev.anilbeesetti.nextplayer.core.ui.components.SubtitleColorSelector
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
