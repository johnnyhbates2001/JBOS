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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * From the player to the film's details or the show's page. (Playback can't run here: the host
 * is fake, so the buttons are reached on the error panel, which offers them too.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerDetailsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun open(route: PlayerRoute, onDetails: () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { PlayerScreen(route = route, onExit = {}, onOpenDetails = onDetails) }
            }
        }
        compose.awaitFocusOn("Retry", timeoutMs = 60_000) // the fake host can't play
    }

    @Test fun anEpisode_offersTheSeriesPage() {
        var opened = 0
        open(PlayerRoute(PlayerKind.EPISODE, streamId = 9001, title = "Pilot", containerExtension = "mkv", seriesId = 7001, season = 1, episodeNumber = 1, seriesName = "Drama Series 1")) { opened++ }
        compose.awaitText("Series page")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Series page")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(compose.waitFor(3_000) { opened == 1 })
    }

    @Test fun aFilm_offersItsDetails_once() {
        var opened = 0
        open(PlayerRoute(PlayerKind.MOVIE, streamId = 5001, title = "Action Movie 1", containerExtension = "mkv")) { opened++ }
        compose.awaitText("Film details")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Film details")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitFor(1_000) { false }
        assertEquals(1, opened)
    }
}
