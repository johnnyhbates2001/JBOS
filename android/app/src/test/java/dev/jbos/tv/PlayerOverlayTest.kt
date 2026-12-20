package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.Channel
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.components.GuideProgramme
import dev.jbos.tv.ui.player.LiveBar
import dev.jbos.tv.ui.player.PlayerScrim
import dev.jbos.tv.ui.player.PlayerUiState
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerOverlayTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun liveBar_withNowNextAndActions() {
        val now = System.currentTimeMillis()
        val state = PlayerUiState(
            title = "Northline News",
            isLive = true,
            channel = Channel(1, 101, "Northline News", null, "1", "nn", null, false, 0),
            channelPosition = "3 / 40",
            now = GuideProgramme("Evening Bulletin", now - 20 * 60_000, now + 10 * 60_000, "The day's headlines."),
            next = GuideProgramme("Weather", now + 10 * 60_000, now + 15 * 60_000),
        )
        compose.setContent {
            JbosTheme {
                val focus = remember { FocusRequester() }
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF2E4A6B), Color(0xFF6B3A2E))))) {
                    PlayerScrim()
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        LiveBar(state, showActions = true, primaryFocus = focus, infoExpanded = false, onGuide = {}, onTracks = {}, onInfo = {})
                    }
                }
                InitialFocus(focus)
            }
        }
        compose.awaitText("Evening Bulletin", substring = true)
        compose.awaitFocusOn("Guide")
        compose.screenshot("07_player_live_bar")
    }
}
