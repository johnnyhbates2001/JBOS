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
import dev.jbos.tv.ui.home.BrowseTab
import dev.jbos.tv.ui.movies.MovieDetailScreen
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.settings.SettingsScreen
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
 * D-pad focus behaviour of the sections (opened from the home page), exercised with real key events.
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
    fun guideTab_dpadNavigation() {
        var played: Channel? = null
        var backedOut = false
        compose.showBrowse(container, BrowseTab.GUIDE, onPlayChannel = { channel, _ -> played = channel }, onBack = { backedOut = true })

        // Opening a section puts focus straight into its content.
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("1  News 1", 5_000)
        compose.screenshot("01_guide_opened")

        // Right moves into the channels at the first one; Down moves through them.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("3  News 3")

        // Select plays the focused channel.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(1003L, played?.id)

        // Left returns to the categories; Down changes category and its channels.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | Sport")
        compose.awaitText("101  Sport 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("101  Sport 1")

        // Back from inside the content jumps to the tab bar; Down restores the last item.
        back()
        compose.awaitFocusOn("TV Guide")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("101  Sport 1")

        // The other sections are tabs: switch without going home.
        back()
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Movies")
        compose.awaitText("Action Movie 1 (2011)", 5_000)

        // Back on the tab bar returns to the home page.
        check(!backedOut)
        back()
        check(compose.waitFor(2_000) { backedOut })
    }

    @Test
    fun moviesTab_dpadNavigation() {
        var opened: Movie? = null
        compose.showBrowse(container, BrowseTab.MOVIES, onOpenMovie = { opened = it })
        compose.awaitText("Action Movie 1 (2011)", 5_000)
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
    }

    @Test
    fun settings_focusesRefresh_andBackLeaves() {
        var backedOut = false
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    SettingsScreen(onBack = { backedOut = true }, onChangeAccount = {}, onResync = {}, onManageCategories = {}, onSignedOut = {})
                }
            }
        }
        compose.awaitText("Settings")
        compose.awaitFocusOn("Refresh")
        compose.screenshot("04_settings")
        back()
        check(compose.waitFor(2_000) { backedOut })
    }

    @Test
    fun returningFromPlayer_restoresFocusOnChannel() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { JbosNavHost(container) }
            }
        }
        // Account + cached catalog -> starts on the home page, on the first tile.
        compose.awaitFocusOn("TV Guide", timeoutMs = 10_000)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 4)
        compose.awaitFocusOn("5  News 5")

        // Play: the stream host doesn't exist, so the player must show a readable error, not crash.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("Retry", timeoutMs = 60_000) // after the quiet reconnect attempts
        compose.screenshot("05_player_error")

        // Up on the error screen zaps to the next channel. Its error panel must come back with
        // Retry focused again: the remote must never end up with nothing focused.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitText("News 6", 60_000) // error panel shows the channel name once tuning fails
        compose.awaitFocusOn("Retry", timeoutMs = 60_000)

        // Back to the guide: focus returns to the channel we left from.
        back()
        compose.awaitFocusOn("5  News 5", timeoutMs = 5_000)

        // Back twice: tab bar, then the home page, back on the tile we opened, with the last
        // channel under Continue watching.
        back()
        compose.awaitFocusOn("TV Guide")
        back()
        compose.awaitText("Continue watching", 5_000)
        compose.awaitText("News 6")
        compose.awaitFocusOn("TV Guide")
        // News 5, watched before News 6, is under Recent channels.
        compose.awaitText("Recent channels")
        compose.awaitText("News 5")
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
