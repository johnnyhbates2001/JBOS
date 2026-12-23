package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.MOVE_HINT
import dev.jbos.tv.ui.shell.Section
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

/** Item 15: favourites keep the order the user gives them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class FavouriteOrderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() {
        container = seededContainer()
        runBlocking { listOf(1001L, 1002L, 1003L).forEach { container.libraryRepository.setFavorite(ContentType.LIVE, it, true) } }
    }
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun favouriteIds() = runBlocking { container.catalogRepository.channels(Category.FAVORITES_ID).first().map { it.id } }

    @Test fun newFavouritesGoToTheEnd_andMovesAreSaved() = runBlocking {
        assertEquals(listOf(1001L, 1002L, 1003L), favouriteIds())
        container.libraryRepository.setFavorite(ContentType.LIVE, 1004, true)
        assertEquals(listOf(1001L, 1002L, 1003L, 1004L), favouriteIds())

        container.libraryRepository.moveFavorite(ContentType.LIVE, favouriteIds(), 1004, -2)
        assertEquals(listOf(1001L, 1004L, 1002L, 1003L), favouriteIds())
        // The player's zap order follows it too.
        assertEquals(listOf(1001L, 1004L, 1002L, 1003L), container.catalogRepository.channelsInCategory(Category.FAVORITES_ID).map { it.id })
    }

    @Test fun aFavouriteTheCatalogueNoLongerHas_keepsItsPlace_throughMoves() = runBlocking {
        val lib = container.libraryRepository
        // 999 isn't in the catalogue, so it isn't shown; it sits between 1002 and 1003.
        lib.setFavorite(ContentType.LIVE, 999, true)
        lib.setFavorite(ContentType.LIVE, 1003, false)
        lib.setFavorite(ContentType.LIVE, 1003, true)
        assertEquals(listOf(1001L, 1002L, 1003L), favouriteIds())

        lib.moveFavorite(ContentType.LIVE, favouriteIds(), 1003, -1)
        assertEquals(listOf(1001L, 1003L, 1002L), favouriteIds())
        val db = container.database.favoriteDao()
        val all = db.idsInOrder(TEST_CREDS.accountId, ContentType.LIVE.name)
        // No ties: every favourite has its own place.
        assertEquals(listOf(1001L, 1003L, 999L, 1002L), all)
    }

    @Test fun undo_putsAFavouriteBackAheadOfOneAddedSince() = runBlocking {
        val lib = container.libraryRepository
        val putBack = lib.removeFavorite(ContentType.LIVE, 1003)!!
        lib.setFavorite(ContentType.LIVE, 1004, true) // takes 1003's old place at the end
        putBack()
        assertEquals(listOf(1001L, 1002L, 1003L, 1004L), favouriteIds())
    }

    @Test fun aFilmWatchedToTheEnd_comesOffTheWatchlist() = runBlocking {
        val lib = container.libraryRepository
        lib.setFavorite(ContentType.MOVIE, 2001, true)
        lib.savePosition(2001, 600_000, 6_000_000)
        lib.markMovieWatched(2001)
        assertEquals(null, lib.resumePoint(2001))
        assertEquals(false, container.database.favoriteDao().exists(TEST_CREDS.accountId, ContentType.MOVIE.name, 2001))
    }

    @Test fun guide_holdOnAFavourite_movesIt() {
        compose.showSection(container, Section.LIVE)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("★ Favourites")
        compose.awaitText("News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")

        compose.press(KeyEvent.KEYCODE_MENU)
        // The menu is a dialog (its own window); key presses here go to the activity, so click it.
        compose.awaitText("↕  Move")
        compose.onNode(androidx.compose.ui.test.hasText("↕  Move")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.awaitText(MOVE_HINT)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, settleMs = 400)
        check(compose.waitFor(3_000) { favouriteIds() == listOf(1002L, 1001L, 1003L) })
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, settleMs = 400)
        check(compose.waitFor(3_000) { favouriteIds() == listOf(1002L, 1003L, 1001L) })
        compose.screenshot("15_moving_favourite")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Placed News 1")

        // Placed: Up/Down move focus again, and the order stays.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("News 3")
        assertEquals(listOf(1002L, 1003L, 1001L), favouriteIds())
    }

    @Test fun guide_removingAFavourite_canBeUndone_inItsOldPlace() {
        compose.showSection(container, Section.LIVE)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("★ Favourites")
        compose.awaitText("News 2", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 2")

        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Remove from Favourites")
        compose.onNode(androidx.compose.ui.test.hasText("Remove from Favourites")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.awaitText("Removed News 2 from Favourites")
        compose.awaitText("Undo")
        check(compose.waitFor(3_000) { favouriteIds() == listOf(1001L, 1003L) })
        compose.screenshot("16_favourite_undo")

        compose.press(KeyEvent.KEYCODE_MEDIA_REWIND)
        compose.awaitText("Undone")
        check(compose.waitFor(3_000) { favouriteIds() == listOf(1001L, 1002L, 1003L) }) // back in the middle
    }

    @Test fun movies_holdOnAWatchlistPoster_movesIt() {
        runBlocking { listOf(5001L, 5002L).forEach { container.libraryRepository.setFavorite(ContentType.MOVIE, it, true) } }
        fun movieIds() = runBlocking { container.catalogRepository.movies(Category.FAVORITES_ID).first().map { it.id } }
        compose.showSection(container, Section.MOVIES)
        // For you comes first, with the Watchlist (the favourites) as a row above its picks.
        compose.awaitFocusOn("For you", 5_000)
        compose.awaitText("Action Movie 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 1")

        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("↔  Move")
        compose.onNode(androidx.compose.ui.test.hasText("↔  Move")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.awaitText(MOVE_HINT)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, settleMs = 400)
        check(compose.waitFor(3_000) { movieIds() == listOf(5002L, 5001L) })
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitText("Placed Action Movie 1")
    }
}
