package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.player.PlayerScreen
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The episode player's ☰ menu offers the intro and recap controls. (Playback itself can't run here: the host is fake.) */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerEpisodeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    @Test
    fun menu_showsIntroAndRecapControls_forEpisodes() {
        val route = PlayerRoute(PlayerKind.EPISODE, streamId = 9001, title = "Pilot", containerExtension = "mkv", seriesId = 7001, season = 1, episodeNumber = 1, seriesName = "Drama Series 1")
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { PlayerScreen(route = route, onExit = {}) }
            }
        }
        compose.awaitFocusOn("Retry", timeoutMs = 60_000) // the fake host can't play; allow for the quiet reconnect attempts
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Intro: not set", 5_000)
        compose.awaitText("Intro ends here")
        compose.awaitText("Recap: not set")
        compose.awaitText("Recap ends here")
        compose.screenshot("30_episode_menu_intro")
    }
}
