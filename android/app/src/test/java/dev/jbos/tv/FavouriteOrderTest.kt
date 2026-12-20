package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.MOVE_HINT
import dev.jbos.tv.ui.home.BrowseTab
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
    @After fun tearDown() { container.database.close() }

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

    @Test fun guide_holdOnAFavourite_movesIt() {
        compose.showBrowse(container, BrowseTab.GUIDE)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("★ Favourites")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")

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
        compose.awaitFocusOn("3  News 3")
        assertEquals(listOf(1002L, 1003L, 1001L), favouriteIds())
    }

    @Test fun movies_holdOnAFavourite_movesIt() {
        runBlocking { listOf(5001L, 5002L).forEach { container.libraryRepository.setFavorite(ContentType.MOVIE, it, true) } }
        fun movieIds() = runBlocking { container.catalogRepository.movies(Category.FAVORITES_ID).first().map { it.id } }
        compose.showBrowse(container, BrowseTab.MOVIES)
        compose.awaitFocusOn("★ Favourites", 5_000)
        compose.awaitText("Action Movie 1 (2011)", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 1 (2011)")

        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("↕  Move")
        compose.onNode(androidx.compose.ui.test.hasText("↕  Move")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.awaitText(MOVE_HINT)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, settleMs = 400)
        check(compose.waitFor(3_000) { movieIds() == listOf(5002L, 5001L) })
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitText("Placed Action Movie 1 (2011)")
    }
}
