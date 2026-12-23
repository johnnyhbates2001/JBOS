package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.shell.Section
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Movies and Series: For you first, holding the Watchlist (what used to be their Favourites). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class WatchlistTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun watchlistIds() = runBlocking { container.libraryRepository.favoriteIds(ContentType.MOVIE).first() }

    @Test fun moviesAndSeries_startWithForYou_withoutFavouritesOrContinueWatching() = runBlocking {
        // Something to resume, which used to add a Continue watching list.
        container.libraryRepository.savePosition(5001, 600_000, 6_000_000)
        container.libraryRepository.setFavorite(ContentType.MOVIE, 5002, true)
        for (type in listOf(ContentType.MOVIE, ContentType.SERIES)) {
            val ids = container.catalogRepository.categories(type).first().map { it.id }
            assertEquals(Category.FOR_YOU_ID, ids.first())
            assertFalse(Category.FAVORITES_ID in ids)
            assertFalse(Category.CONTINUE_WATCHING_ID in ids)
        }
        // Live keeps its Favourites.
        assertEquals(Category.FAVORITES_ID, container.catalogRepository.categories(ContentType.LIVE).first().first().id)
    }

    @Test fun aFilmWatchedToTheEnd_leavesTheWatchlist_butNotOneStoppedPartWay() = runBlocking {
        listOf(5001L, 5002L).forEach { container.libraryRepository.setFavorite(ContentType.MOVIE, it, true) }
        container.libraryRepository.savePosition(5001, 3_000_000, 6_000_000) // half way
        container.libraryRepository.savePosition(5002, 5_900_000, 6_000_000) // into the credits
        assertEquals(setOf(5001L), watchlistIds())
    }

    @Test fun forYou_showsTheWatchlistRow() {
        runBlocking { container.libraryRepository.setFavorite(ContentType.MOVIE, 5003, true) }
        compose.showSection(container, Section.MOVIES)
        // With something on the Watchlist, Movies opens on For you.
        compose.awaitFocusOn("For you", 5_000)
        compose.awaitText("Watchlist", 5_000)
        compose.awaitText("Action Movie 3", 5_000)
        compose.press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 3")
        compose.screenshot("60_for_you_watchlist")
        // The row's posters are the grid's size (about 94 dp) in seven columns as in five, not a narrower
        // one worked out from the old width and the new column count.
        val node = compose.onNode(androidx.compose.ui.test.isFocused()).fetchSemanticsNode()
        val widthDp = node.size.width / node.layoutInfo.density.density
        assertTrue("watchlist poster $widthDp dp", widthDp > 88f)
    }

    @Test fun anEmptyForYou_isNotWhereMoviesOpens() {
        compose.showSection(container, Section.MOVIES)
        // No Trakt picks and nothing on the Watchlist: the next list instead.
        compose.awaitFocusOn("Action", 5_000)
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("For you")).fetchSemanticsNodes().isNotEmpty())
    }
}
