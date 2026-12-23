package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.ui.player.NextUpCard
import dev.jbos.tv.ui.player.NextUpUi
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The "Next episode" pop-up, counting down or (autoplay off in Settings) waiting for OK. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class NextUpCardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(nextUp: NextUpUi) = compose.setContent {
        JbosTheme { Box(Modifier.fillMaxSize().background(Color(0xFF203040))) { NextUpCard(nextUp) } }
    }

    @Test fun autoplay_countsDown() {
        show(NextUpUi(title = "What the Gulls Saw", secondsLeft = 7, code = "S1 E4", showName = "Harbour Lights"))
        compose.awaitText("NEXT EPISODE IN 7")
        compose.awaitText("Play now")
        // Both key hints fit whole: "Keep watching  Back" was once cut to "Bac".
        for (text in listOf("Play now", "OK", "Keep watching", "Back")) {
            assertFalse("\"$text\" is cut off", isCut(text))
        }
    }

    /** Whether [text]'s laid-out line overflows the room it was given. */
    private fun isCut(text: String): Boolean {
        val node = compose.onNode(androidx.compose.ui.test.hasText(text)).fetchSemanticsNode()
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        node.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single().hasVisualOverflow
    }

    @Test fun autoplayOff_waitsForOk_evenAtTheEnd() {
        show(NextUpUi(title = "What the Gulls Saw", secondsLeft = 0, code = "S1 E4", autoplay = false))
        compose.awaitText("NEXT EPISODE")
        compose.awaitText("Play now")
        compose.awaitText("Close")
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Starting…")).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("NEXT EPISODE IN", substring = true)).fetchSemanticsNodes().isEmpty())
        compose.screenshot("63_next_up_waits")
    }
}
