package dev.jbos.tv.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Select clicks a card; holding Select long-clicks it instead, without a click as well. */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class CardKeysTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var clicks = 0
    private var longClicks = 0

    private fun card() {
        val focus = FocusRequester()
        compose.setContent {
            PosterCard("Film", null, onClick = { clicks++ }, onLongClick = { longClicks++ }, modifier = Modifier.width(120.dp).focusRequester(focus))
        }
        compose.runOnIdle { focus.requestFocus() }
        compose.waitForIdle()
    }

    @Test fun select_clicks() {
        card()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(1, clicks)
        assertEquals(0, longClicks)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals(2, clicks)
    }

    @Test fun holdingSelect_longClicks() {
        card()
        compose.onNode(isFocused()).performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(900)
            keyUp(Key.DirectionCenter)
        }
        compose.waitForIdle()
        assertEquals(1, longClicks)
        assertEquals(0, clicks)
    }
}
