package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.search.only
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.runBlocking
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

/** Item 46: search from inside Movies and Series, limited to that kind. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SectionSearchTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    @Test fun moviesSearchButton_searchesOnlyMovies_andBackReturns() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { JbosNavHost(container) } }
        }
        compose.awaitFocusOn("Play", 10_000)
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitFocusOn("Home")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        compose.awaitFocusOn("Movies")
        // The categories must be there before Right can reach them (slow when the whole suite runs).
        compose.awaitText("Action", 10_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action")
        // The grid must be there before Right can reach it.
        compose.awaitText("Action Movie 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 1")

        // Up from the posters reaches Sort; Search sits beside it.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("⇅  Sort: Popular")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Search movies")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)

        compose.awaitText("Search movies", 5_000)
        compose.onNode(hasSetTextAction()).performTextReplacement("movie 1")
        compose.awaitText("Action Movie 1", 5_000)
        compose.screenshot("40_movies_search")
        // Channels and series aren't searched here: "news" finds nothing.
        compose.onNode(hasSetTextAction()).performTextReplacement("news")
        compose.awaitText("Nothing found", 5_000, substring = true)
        assertTrue(compose.onAllNodes(hasText("Channels", substring = true)).fetchSemanticsNodes().isEmpty())

        // Back returns to Movies.
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitText("⇅  Sort: Popular", 5_000)
    }

    @Test fun liveSearch_atTheTopOfTheCategories_searchesChannels_andBackReturns() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { JbosNavHost(container) } }
        }
        compose.awaitFocusOn("Play", 10_000)
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitFocusOn("Home")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Live")
        compose.awaitText("UK | News", 10_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News", 5_000)
        // Above Favourites, at the top of the list.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("★ Favourites")
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("Search")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)

        compose.awaitText("Search channels and TV programmes", 5_000)
        compose.onNode(hasSetTextAction()).performTextReplacement("news")
        compose.awaitText("News 1", 5_000)
        // Films aren't searched here.
        compose.onNode(hasSetTextAction()).performTextReplacement("movie 1")
        compose.awaitText("Nothing found", 5_000, substring = true)

        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitText("★ Favourites", 5_000)
    }

    @Test fun only_keepsOneKind() {
        // "s 1" matches News 1 (a channel) and Drama Series 1.
        val all = runBlocking { container.catalogRepository.search("s 1") }
        assertTrue(all.channels.isNotEmpty() && all.series.isNotEmpty())
        val series = all.only(ContentType.SERIES)
        assertEquals(all.series, series.series)
        assertTrue(series.channels.isEmpty() && series.movies.isEmpty() && series.programmes.isEmpty())
        val live = all.only(ContentType.LIVE)
        assertEquals(all.channels, live.channels)
        assertTrue(live.movies.isEmpty() && live.series.isEmpty())
        assertTrue(all.only(ContentType.MOVIE).isEmpty)
        assertEquals(all, all.only(null))
    }
}
