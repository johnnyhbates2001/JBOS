package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.Movie
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.movies.MovieDetailScreen
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.shell.Section
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.flow.first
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
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun back() = compose.press(KeyEvent.KEYCODE_BACK)

    /** Home takes initial focus (the featured film's Play); Back goes to the rail's Home. */
    private fun startOnHomeThenRail(timeoutMs: Long = 10_000) {
        compose.awaitFocusOn("Play", timeoutMs)
        back()
        compose.awaitFocusOn("Home")
    }

    /** The banner turns over with Right from its last button; Left from its first goes to the rail. */
    @Test
    fun banner_rightAndLeft_stepThroughTheTitles() {
        var opened: Movie? = null
        compose.showSection(container, Section.HOME, onOpenMovie = { opened = it })
        compose.awaitFocusOn("Play", 10_000)
        compose.awaitText("NEW FILM")

        // Play → Details → the next title (the second newest film); focus stays on Details.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Details")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Details")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(5011L, opened?.id)

        // Back to Play, then Left: the rail, whichever title is showing (not the title before).
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Play")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Home")
    }

    @Test
    fun home_featuredFilmAndRecentlyAdded() {
        var opened: Movie? = null
        var played: PlayerRoute? = null
        compose.showSection(container, Section.HOME, onPlay = { played = it }, onOpenMovie = { opened = it })

        // No resume points: initial focus is the newest film's Play.
        compose.awaitFocusOn("Play", 10_000)
        compose.awaitText("Recently added movies")
        compose.screenshot("00_home")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Details")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(5012L, opened?.id)

        // Down reaches Recently added movies, newest first.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 12")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 11")
        compose.screenshot("00b_home_recently_added")

        // Up returns to the banner; Play starts from the beginning.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("Play")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(5012L to 0L, played!!.streamId to played!!.startPositionMs)

        // Left from the banner reaches the rail.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Home")
    }

    @Test
    fun home_recentlyAddedSeeAll_opensTheCategory() {
        // Recently added is a genre category: with the provider's own categories there is no See all.
        runBlocking { container.settingsStore.setProviderCategories(TEST_CREDS.accountId, false) }
        compose.showSection(container, Section.HOME)
        compose.awaitFocusOn("Play", 10_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 12")
        // Past the films: See all, which opens Movies on Recently added, at its newest film.
        repeat(20) { if ("See all" !in compose.focusedTexts()) compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, settleMs = 300) }
        compose.awaitFocusOn("See all")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Recently added", 5_000)
        check(compose.waitFor(8_000) { compose.focusedTexts().any { it.contains("Action Movie 12") } }) { "focus: ${compose.focusedTexts()}" }
    }

    @Test
    fun home_recentlyAdded_hasNoSeeAll_withTheProvidersCategories() {
        compose.showSection(container, Section.HOME)
        compose.awaitFocusOn("Play", 10_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 12")
        repeat(16) { compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, settleMs = 300) }
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasText("See all")).fetchSemanticsNodes().size)
    }

    @Test
    fun home_continueWatchingIsInitialFocus_andResumes() {
        runBlocking {
            container.libraryRepository.savePosition(5003, positionMs = 20 * 60_000L, durationMs = 100 * 60_000L)
            container.catalogRepository.setLastChannel(1001)
        }
        var played: PlayerRoute? = null
        compose.showSection(container, Section.HOME, onPlay = { played = it })

        compose.awaitText("Continue watching", 10_000)
        compose.awaitFocusOn("Action Movie 3", 10_000)
        compose.awaitText("Live now")
        compose.awaitText("News 1")
        compose.screenshot("00c_home_continue")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(5003L to 20 * 60_000L, played!!.streamId to played!!.startPositionMs)

        // Down: Live now, starting with the last channel's preview tile.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        compose.screenshot("00d_home_live_now")
    }

    @Test
    fun liveSection_dpadNavigation() {
        var played: Long? = null
        compose.showSection(container, Section.HOME, onPlayChannel = { id, _ -> played = id })
        startOnHomeThenRail()
        // Moving down the rail switches section at once.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Live")
        compose.awaitText("News 1", 5_000)
        compose.screenshot("01_live")

        // Right enters the content at the selected category, Right again the channels.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("News 3")
        compose.screenshot("02_live_channel_focused")

        // Select plays the focused channel.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(1003L, played)

        // Left returns to the categories; Down changes category and its channels.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | Sport")
        compose.awaitText("Sport 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Sport 1")

        // Back from inside the content jumps to the rail; Right restores the last channel.
        back()
        compose.awaitFocusOn("Live")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Sport 1")
    }

    @Test
    fun moviesSection_dpadNavigation() {
        var opened: Movie? = null
        compose.showSection(container, Section.HOME, onOpenMovie = { opened = it })
        startOnHomeThenRail()

        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("Movies")
        compose.awaitText("Action Movie 1", 5_000)

        // Right lands on the selected category; Right again enters the poster grid.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 1")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 2")
        compose.screenshot("03_movies_grid")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(5002L, opened?.id)

        // Back to the rail; Settings is reachable past Series, Sport and Search.
        back()
        compose.awaitFocusOn("Movies")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 4)
        compose.awaitFocusOn("Settings")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Account") // the page shown, on the left of two panes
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
        startOnHomeThenRail()
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Live")
        compose.awaitText("News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 4)
        compose.awaitFocusOn("News 5")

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
        compose.awaitFocusOn("News 5", timeoutMs = 5_000)

        // Back: the rail. Up to Home: the last channel is Live now's preview, News 5 a recent channel.
        back()
        compose.awaitFocusOn("Live")
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("Home")
        compose.awaitText("Live now", 5_000)
        compose.awaitText("News 6")
        compose.awaitText("Recent channels")
        compose.awaitText("News 5")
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
        compose.awaitText("Action Movie 3")
        compose.awaitFocusOn("Play", timeoutMs = 15_000)
        compose.waitFor(15_000) { compose.onAllNodes(hasText("Retry details")).fetchSemanticsNodes().isNotEmpty() }
        compose.screenshot("06_movie_detail")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals("mp4", played?.containerExtension)
    }

    @Test
    fun movieDetail_watchedButton_saysWhatItDoes_whenFocused() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { MovieDetailScreen(streamId = 5003, onPlay = { _, _ -> }, onBack = {}) }
            }
        }
        compose.awaitFocusOn("Play", timeoutMs = 15_000)
        // Unfocused it is a bare tick; Right twice (past the Watchlist) and it says what it does.
        assertEquals(0, compose.onAllNodes(hasText("Mark as watched")).fetchSemanticsNodes().size)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, times = 2)
        compose.awaitFocusOn("Mark as watched")
        compose.screenshot("06b_movie_detail_watched_focused")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("Watched: OK to unmark")
        check(compose.waitFor(3_000) { 5003L in runBlocking { container.libraryRepository.watchedMovieIds().first() } })
    }

    @Test
    fun searchKey_opensSearch() {
        compose.showSection(container, Section.HOME)
        compose.awaitFocusOn("Play", 10_000)
        compose.press(android.view.KeyEvent.KEYCODE_SEARCH)
        compose.awaitFocusOn("Search", 5_000)
        check(compose.waitFor(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }) { "no search box" }
    }

    @Test
    fun guideKey_opensLiveTv() {
        compose.showSection(container, Section.HOME)
        compose.awaitFocusOn("Play", 10_000)
        compose.press(android.view.KeyEvent.KEYCODE_GUIDE)
        compose.awaitFocusOn("Live", 5_000)
        compose.awaitText("News 1", 5_000, substring = true)
        // Pressed again while in the guide: the place is kept, not thrown back to the rail.
        compose.press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.press(android.view.KeyEvent.KEYCODE_GUIDE)
        compose.waitFor(500) { false }
        compose.awaitFocusOn("UK | News")
    }
}
