package dev.jbos.tv.ui.components

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Moving focus along a row must not move what's below it. Focused cards grow and drop their
 * caption, but only where they're drawn: a row's height (the tallest card in it) never changes
 * mid-animation, which made the next row on Home, and every grid line below, jiggle.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SteadyRowsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun movingAlongARow_leavesTheRowBelowStill() {
        JbosMotion.ambient = false
        val first = FocusRequester()
        compose.setContent {
            JbosTheme {
                Column {
                    JbosRow("Films") {
                        items((1..12).toList()) { i ->
                            PosterCard(
                                title = "Film $i",
                                imageUrl = null,
                                onClick = {},
                                width = 120.dp,
                                modifier = if (i == 1) Modifier.focusRequester(first) else Modifier,
                            )
                        }
                    }
                    Text("Below")
                }
            }
        }
        compose.runOnIdle { first.requestFocus() }
        compose.waitForIdle()
        val top = { compose.onNodeWithText("Below").fetchSemanticsNode().boundsInRoot.top }
        val rest = top()
        compose.mainClock.autoAdvance = false
        repeat(3) {
            compose.onRoot().performKeyPress(ComposeKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
            compose.onRoot().performKeyPress(ComposeKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
            repeat(30) { frame ->
                compose.mainClock.advanceTimeByFrame()
                assertEquals("press $it, frame $frame", rest, top(), 0.01f)
            }
        }
        compose.mainClock.autoAdvance = true
    }
}
