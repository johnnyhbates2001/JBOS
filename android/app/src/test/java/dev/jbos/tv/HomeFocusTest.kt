package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import android.view.KeyEvent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.Channel
import dev.jbos.domain.Movie
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.movies.MovieDetailScreen
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * D-pad focus behaviour of the home shell, exercised with real key events.
 * Runs on the JVM via Robolectric, configured as a 1080p TV (960x540dp @ xhdpi).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class HomeFocusTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private fun back() = compose.press(KeyEvent.KEYCODE_BACK)

    @Test
    fun liveTab_dpadNavigation() {
        var played: Channel? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    HomeScreen(
                        onPlayChannel = { channel, _ -> played = channel },
                        onOpenMovie = {}, onOpenSeries = {},
                        onChangeAccount = {},
                        onResync = {},
                        onManageCategories = {},
                        onSignedOut = {},
                    )
                }
            }
        }
        compose.awaitText("News 1", 5_000)

        // Initial focus: the selected tab.
        compose.awaitFocusOn("Live")
        compose.screenshot("01_home_live")

        // Down enters the content at the selected category.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | News")

        // Right moves into the channel list at the first channel; Down moves through channels.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("News 3")
        compose.screenshot("02_live_channel_focused")

        // Select plays the focused channel.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(1003L, played?.id)

        // Left returns to the categories; Down changes category and its channels.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | Sport")
        compose.awaitText("Sport 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Sport 1")

        // Back from inside the content jumps to the tab bar.
        back()
        compose.awaitFocusOn("Live")

        // Down again restores the last focused item in the content.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Sport 1")

        // Up from the top of a list reaches the tab bar.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | Sport")
        compose.press(KeyEvent.KEYCODE_DPAD_UP, 3) // past "★ Favourites" at the top
        compose.awaitFocusOn("Live")
    }

    @Test
    fun moviesTab_dpadNavigation() {
        var opened: Movie? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    HomeScreen(onPlayChannel = { _, _ -> }, onOpenMovie = { opened = it }, onOpenSeries = {}, onChangeAccount = {}, onResync = {}, onManageCategories = {}, onSignedOut = {})
                }
            }
        }
        compose.awaitFocusOn("Live")

        // Moving across tabs switches content immediately (Live, Guide, Movies…).
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        compose.awaitFocusOn("Movies")
        compose.awaitText("Action Movie 1 (2011)", 5_000)

        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 1 (2011)")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 2 (2012)")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 7 (2017)") // 5 columns
        compose.screenshot("03_movies_grid")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(5007L, opened?.id)

        // Settings tab renders and stays reachable.
        back()
        compose.awaitFocusOn("Movies")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 3) // Series, Search, Settings
        compose.awaitFocusOn("Settings")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Refresh")
        compose.screenshot("04_settings")
    }

    @Test
    fun returningFromPlayer_restoresFocusOnChannel() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { JbosNavHost(container) }
            }
        }
        // Account + cached catalog -> starts on Home.
        compose.awaitFocusOn("Live", timeoutMs = 10_000)
        compose.awaitText("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | News")
        compose.awaitText("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 4)
        compose.awaitFocusOn("News 5")

        // Play: the stream host doesn't exist, so the player must show a readable error, not crash.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("Retry", timeoutMs = 15_000)
        compose.screenshot("05_player_error")

        // Up on the error screen zaps to the next channel. Its error panel must come back with
        // Retry focused again: the remote must never end up with nothing focused.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitText("News 6", 20_000) // error panel shows the channel name once tuning fails
        compose.awaitFocusOn("Retry", timeoutMs = 5_000)

        // Back to Home: focus returns to the channel we left from.
        back()
        compose.awaitFocusOn("News 5", timeoutMs = 5_000)
    }

    @Test
    fun movieDetail_focusesPlay_evenWhenDetailsFail() {
        var played: Movie? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { MovieDetailScreen(streamId = 5003, onPlay = { movie, _ -> played = movie }, onBack = {}) }
            }
        }
        // get_vod_info can't reach the (fake) server; the cached catalog entry still allows playback.
        compose.awaitText("Action Movie 3 (2013)")
        compose.awaitFocusOn("▶  Play", timeoutMs = 15_000)
        compose.waitFor(15_000) { compose.onAllNodes(hasText("Retry details")).fetchSemanticsNodes().isNotEmpty() }
        compose.screenshot("06_movie_detail")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals("mp4", played?.containerExtension)
    }
}
