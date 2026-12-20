package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.home.BrowseTab
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The home page: tiles, Settings cog, Continue watching, On now and recently added rows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class HomePageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private var section: BrowseTab? = null
    private var settingsOpened = false
    private var played: PlayerRoute? = null
    private var openedMovie: Movie? = null

    private fun showHome() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    HomeScreen(
                        onOpenSection = { section = it },
                        onOpenSettings = { settingsOpened = true },
                        onPlay = { played = it },
                        onOpenMovie = { openedMovie = it },
                        onOpenSeries = {},
                    )
                }
            }
        }
        compose.awaitFocusOn("TV Guide", 5_000)
    }

    @Test
    fun tiles_openSections_cogOpensSettings_backDoesNothing() {
        showHome()
        compose.awaitText("Recently added movies", 5_000)
        compose.screenshot("20_home")

        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        compose.awaitFocusOn("TV Shows")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { section == BrowseTab.SERIES })

        // Back on the home page neither leaves the app nor moves focus.
        compose.press(KeyEvent.KEYCODE_BACK)
        check(!compose.activity.isFinishing)
        compose.awaitFocusOn("TV Shows")

        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("⚙")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { settingsOpened })
    }

    @Test
    fun recentlyAddedMovies_newestFirst_opensDetail() {
        showHome()
        compose.awaitText("Recently added movies", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 12 (2022)")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { openedMovie != null })
        assertEquals(5012L, openedMovie?.id)
    }

    @Test
    fun continueWatching_movie_resumes_andMenuRemovesIt() {
        runBlocking { container.libraryRepository.savePosition(5003, 30 * 60_000L, 77 * 60_000L) }
        showHome()
        compose.awaitText("Continue watching", 5_000)
        compose.awaitText("47 min left")

        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 3 (2013)")
        compose.screenshot("21_home_continue_watching")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(3_000) { played != null })
        assertEquals(PlayerKind.MOVIE, played?.kind)
        assertEquals(5003L, played?.streamId)
        assertEquals(30 * 60_000L, played?.startPositionMs)

        // Menu removes it from Continue watching; focus moves to a tile, not into nowhere.
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Removed Action Movie 3 (2013) from Continue watching")
        check(compose.waitFor(3_000) { runBlocking { container.libraryRepository.resumePoint(5003) } == null })
        check(compose.waitFor(3_000) { compose.onAllNodes(hasText("Continue watching")).fetchSemanticsNodes().isEmpty() })
        compose.awaitFocusOn("TV Guide")
    }

    @Test
    fun playKey_resumesTheFirstContinueWatchingItem() {
        runBlocking { container.libraryRepository.savePosition(5003, 30 * 60_000L, 77 * 60_000L) }
        showHome()
        compose.awaitText("Continue watching", 5_000)
        // Focus is on the first tile, not the card: ▶ still resumes.
        compose.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        check(compose.waitFor(3_000) { played != null })
        assertEquals(5003L, played?.streamId)
        assertEquals(30 * 60_000L, played?.startPositionMs)
    }

    @Test
    fun onNow_showsFavouriteChannels_andTunesThem() {
        runBlocking { container.libraryRepository.setFavorite(ContentType.LIVE, 1001, true) }
        showHome()
        compose.awaitText("On now", 5_000)
        compose.awaitText("Morning Bulletin", 5_000, substring = true)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        compose.screenshot("22_home_on_now")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(PlayerKind.LIVE, played?.kind)
        assertEquals(1001L, played?.streamId)
        assertEquals(dev.jbos.domain.Category.FAVORITES_ID, played?.categoryId)
        assertNull(openedMovie)
    }
}
