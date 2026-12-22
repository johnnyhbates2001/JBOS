package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.player.PauseScreen
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Item 24: what the pause screen shows. (The test streams never play, so the 5-minute timer
 * and waking it with a key are checked on the TV.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PauseScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun showsTitleTimeLeftClockAndHint() {
        compose.setContent {
            JbosTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF335577))) {
                    PauseScreen(visible = true, title = "Drama Series 1 · S1 E3 · The Return", remainingMs = 47 * 60_000L)
                }
            }
        }
        compose.awaitText("Drama Series 1 · S1 E3 · The Return")
        compose.awaitText("47 min left", substring = true)
        compose.awaitText("ends at ", substring = true)
        compose.awaitText("Press ▶ to continue")
        compose.awaitText(Format.time(System.currentTimeMillis()))
        compose.waitFor(1_600) { false } // let the slow fade-in finish
        compose.screenshot("24_pause_screen")
    }
}
