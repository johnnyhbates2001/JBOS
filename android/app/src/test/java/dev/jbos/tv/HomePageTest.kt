package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.shell.Section
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import dev.jbos.tv.ui.common.UNDO_WINDOW_MS
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The home page: featured film, Continue watching, Live now and recently added rows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class HomePageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    private var played: PlayerRoute? = null
    private var openedMovie: Movie? = null

    private fun showHome() {
        compose.showSection(container, Section.HOME, onPlay = { played = it }, onOpenMovie = { openedMovie = it })
    }

    @Test
    fun rows_andBackGoesToTheRail() {
        showHome()
        compose.awaitFocusOn("Play", 10_000)
        compose.awaitText("Recently added movies", 5_000)
        compose.screenshot("20_home")

        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitFocusOn("Home")
    }

    @Test
    fun recentlyAddedMovies_newestFirst_opensDetail() {
        showHome()
        compose.awaitFocusOn("Play", 10_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Action Movie 12")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { openedMovie != null })
        assertEquals(5012L, openedMovie?.id)
    }

    @Test
    fun continueWatching_movie_resumes_andMenuRemovesIt() {
        container.pendingRemovals.windowMs = 300 // so the removal happens within the test
        runBlocking { container.libraryRepository.savePosition(5003, 30 * 60_000L, 77 * 60_000L) }
        showHome()
        compose.awaitText("Continue watching", 10_000)
        compose.awaitText("47 min left")
        compose.awaitFocusOn("Action Movie 3")
        compose.screenshot("21_home_continue_watching")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(3_000) { played != null })
        assertEquals(PlayerKind.MOVIE, played?.kind)
        assertEquals(5003L, played?.streamId)
        assertEquals(30 * 60_000L, played?.startPositionMs)

        // Menu, then Remove, takes it off Continue watching; focus moves on, not into nowhere.
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.clickInMenu("Remove from Continue watching")
        compose.awaitText("Removed Action Movie 3 from Continue watching")
        check(compose.waitFor(3_000) { compose.onAllNodes(hasText("Continue watching")).fetchSemanticsNodes().isEmpty() })
        compose.awaitFocusOn("Action Movie 12")
        // The removal itself waits out the undo window (made short here).
        check(compose.waitFor(8_000) { runBlocking { container.libraryRepository.resumePoint(5003) } == null })
    }

    @Test
    fun continueWatching_removal_canBeUndoneWithRewind() {
        runBlocking { container.libraryRepository.savePosition(5003, 30 * 60_000L, 77 * 60_000L) }
        showHome()
        compose.awaitText("Continue watching", 10_000)
        compose.awaitFocusOn("Action Movie 3")
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.clickInMenu("Remove from Continue watching")
        compose.awaitText("Undo")
        check(compose.waitFor(3_000) { compose.onAllNodes(hasText("Continue watching")).fetchSemanticsNodes().isEmpty() })

        compose.press(KeyEvent.KEYCODE_MEDIA_REWIND)
        compose.awaitText("Undone")
        compose.awaitText("Continue watching", 3_000)
        // Past the window it is still there: the removal never ran.
        Thread.sleep(UNDO_WINDOW_MS + 1_000)
        assertNotNull(runBlocking { container.libraryRepository.resumePoint(5003) })
    }

    @Test
    fun playKey_resumesTheFirstContinueWatchingItem() {
        runBlocking { container.libraryRepository.savePosition(5003, 30 * 60_000L, 77 * 60_000L) }
        showHome()
        compose.awaitText("Continue watching", 10_000)
        compose.awaitFocusOn("Action Movie 3")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        // Focus is elsewhere: ▶ still resumes the first Continue watching item.
        compose.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        check(compose.waitFor(3_000) { played != null })
        assertEquals(5003L, played?.streamId)
        assertEquals(30 * 60_000L, played?.startPositionMs)
    }

    @Test
    fun liveNow_showsFavouriteChannels_andTunesThem() {
        runBlocking { container.libraryRepository.setFavorite(ContentType.LIVE, 1001, true) }
        showHome()
        compose.awaitText("Live now", 10_000)
        compose.awaitText("Morning Bulletin", 5_000, substring = true)
        compose.awaitFocusOn("Play")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        compose.screenshot("22_home_live_now")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(PlayerKind.LIVE, played?.kind)
        assertEquals(1001L, played?.streamId)
        assertEquals(dev.jbos.domain.Category.FAVORITES_ID, played?.categoryId)
        assertNull(openedMovie)
    }
}
