package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.ui.player.StillWatchingCard
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** How the sleep timer's last-minute question looks over the picture. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class StillWatchingCardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun showsTheCountdown() {
        compose.setContent {
            JbosTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) { StillWatchingCard(42) }
            }
        }
        compose.awaitText("Still watching?")
        compose.awaitText("Sleep timer: stopping in 42 s")
        compose.screenshot("62_still_watching")
    }

    @Test fun afterEpisodesInARow_saysSo() {
        compose.setContent {
            JbosTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF203040))) { StillWatchingCard(42, reason = "3 episodes have played in a row.") }
            }
        }
        compose.awaitText("3 episodes have played in a row.")
        compose.awaitText("Stopping in 42 s")
        compose.screenshot("62_still_watching_episodes")
    }
}
