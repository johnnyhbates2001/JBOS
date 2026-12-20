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
import dev.jbos.tv.ui.shell.AppShell
import dev.jbos.tv.ui.movies.MovieDetailScreen
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.runBlocking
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
 * D-pad focus behaviour of the app shell (side rail + sections), exercised with real key events.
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

    /** Home takes initial focus (the featured film's Play); Back goes to the rail's Home. */
    private fun startOnHomeThenRail(timeoutMs: Long = 5_000) {
        compose.awaitFocusOn("Play", timeoutMs)
        back()
        compose.awaitFocusOn("Home")
    }

    private fun setShell(onOpenMovie: (Movie) -> Unit = {}, onPlayMovie: (Movie, Long) -> Unit = { _, _ -> }) {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    AppShell(
                        onPlayChannel = {},
                        onOpenMovie = onOpenMovie,
                        onPlayMovie = onPlayMovie,
                        onChangeAccount = {},
                        onResync = {},
                        onSignedOut = {},
                    )
                }
            }
        }
    }

    @Test
    fun home_featuredFilmAndRecentlyAdded() {
        var opened: Movie? = null
        var played: Pair<Movie, Long>? = null
        setShell(onOpenMovie = { opened = it }, onPlayMovie = { m, at -> played = m to at })

        // No resume points: initial focus is the newest film's Play.
        compose.awaitFocusOn("Play", 10_000)
        compose.awaitText("Recently added")
        compose.screenshot("00_home")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Details")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(5012L, opened?.id)

        // Down reaches Recently added, newest first.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 12 (2022)")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 11 (2021)")
        compose.screenshot("00b_home_recently_added")

        // Up returns to the banner (nearest button); Play starts from the beginning.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("Play")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(5012L to 0L, played!!.first.id to played!!.second)

        // Left from the banner reaches the rail.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Home")
    }

    @Test
    fun home_continueWatchingIsInitialFocus_andResumes() {
        runBlocking {
            container.libraryRepository.savePosition(5003, positionMs = 20 * 60_000L, durationMs = 100 * 60_000L)
            container.libraryRepository.recordChannelWatched(1001)
        }
        var played: Pair<Movie, Long>? = null
        setShell(onPlayMovie = { m, at -> played = m to at })

        compose.awaitText("Continue watching", 10_000)
        compose.awaitFocusOn("Action Movie 3 (2013)", 10_000)
        compose.awaitText("Live now")
        compose.awaitText("News 1")
        compose.screenshot("00c_home_continue")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(5003L to 20 * 60_000L, played!!.first.id to played!!.second)

        // Down: Live now, starting with the last channel's preview tile.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        compose.screenshot("00d_home_live_now")
    }

    @Test
    fun liveSection_dpadNavigation() {
        var played: Channel? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    AppShell(
                        onPlayChannel = { played = it },
                        onOpenMovie = {},
                        onChangeAccount = {},
                        onResync = {},
                        onSignedOut = {},
                    )
                }
            }
        }
        // Initial focus: Home's featured film; Back reaches the rail.
        startOnHomeThenRail()
        // Moving down the rail switches section at once.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Live")
        compose.awaitText("News 1", 5_000)
        compose.screenshot("01_home_live")

        // Right enters the content at the selected category.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News")

        // Down enters the guide at the first channel and moves through channels.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("News 3")
        compose.screenshot("02_live_channel_focused")

        // Select plays the focused channel.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(1003L, played?.id)

        // Up from the first row returns to the pills; Right changes category and its channels.
        compose.press(KeyEvent.KEYCODE_DPAD_UP, 3)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | Sport")
        compose.awaitText("Sport 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Sport 1")

        // Back from inside the content jumps to the rail.
        back()
        compose.awaitFocusOn("Live")

        // Right again restores the last focused channel.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Sport 1")

        // Left from a guide row reaches the rail.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Live")
    }

    @Test
    fun guide_menuKeyTogglesFavourite() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { AppShell(onPlayChannel = {}, onOpenMovie = {}, onChangeAccount = {}, onResync = {}, onSignedOut = {}) }
            }
        }
        startOnHomeThenRail()
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Live")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("News 2")

        // Menu (≡) adds the channel to favourites: a Favourites pill appears and lists it.
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Favourites")
        compose.awaitFocusOn("News 2")
        compose.press(KeyEvent.KEYCODE_DPAD_UP, 2)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Favourites")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 2")
        compose.screenshot("02b_live_favourites")
    }

    @Test
    fun moviesSection_dpadNavigation() {
        var opened: Movie? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    AppShell(onPlayChannel = {}, onOpenMovie = { opened = it }, onChangeAccount = {}, onResync = {}, onSignedOut = {})
                }
            }
        }
        startOnHomeThenRail()

        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("Movies")
        compose.awaitText("Action Movie 1 (2011)", 5_000)

        // Right lands on the selected category pill; Down enters the poster grid.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 1 (2011)")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 2 (2012)")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 8 (2018)") // 6 columns
        compose.screenshot("03_movies_grid")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(5008L, opened?.id)

        // Up from the top row returns to the pills, on the selected category.
        compose.press(KeyEvent.KEYCODE_DPAD_UP, 2)
        compose.awaitFocusOn("Action")
        // Back to the rail and Right again returns to where you were (the pills).
        back()
        compose.awaitFocusOn("Movies")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action")

        // Settings renders and stays reachable (past Series and Search).
        back()
        compose.awaitFocusOn("Movies")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 3)
        compose.awaitFocusOn("Settings")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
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
        startOnHomeThenRail(timeoutMs = 10_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Live")
        compose.awaitText("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News")
        compose.awaitText("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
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
                JbosTheme { MovieDetailScreen(streamId = 5003, onPlay = { m, _ -> played = m }, onBack = {}) }
            }
        }
        // get_vod_info can't reach the (fake) server; the cached catalog entry still allows playback.
        compose.awaitText("Action Movie 3 (2013)")
        compose.awaitFocusOn("Play", timeoutMs = 15_000)
        compose.waitFor(15_000) { compose.onAllNodes(hasText("Retry details")).fetchSemanticsNodes().isNotEmpty() }
        compose.screenshot("06_movie_detail")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals("mp4", played?.containerExtension)
    }
}
