package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.categories.CategoryManagerScreen
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.home.HomeScreen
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

/** Favourites and the category manager, driven with remote key presses. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class LibraryFocusTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private fun liveCategoryNames() = runBlocking {
        container.catalogRepository.categories(ContentType.LIVE).first { it.isNotEmpty() }.map { it.name }
    }

    @Test
    fun menuKey_addsChannelToFavourites() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    HomeScreen(
                        onPlayChannel = { _, _ -> }, onOpenMovie = {}, onOpenSeries = {}, onChangeAccount = {},
                        onResync = {}, onManageCategories = {}, onSignedOut = {},
                    )
                }
            }
        }
        compose.awaitText("News 1", 5_000)
        compose.awaitFocusOn("Live")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | News") // empty Favourites is not the default category
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 2")

        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("★ Added News 2 to Favourites")
        check(compose.waitFor(3_000) { runBlocking { container.libraryRepository.favoriteIds(ContentType.LIVE).first() } == setOf(1002L) })
        compose.screenshot("07_favourite_added")

        // The Favourites category now lists it.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("★ Favourites")
        // Wait for the Favourites list itself (News 1 gone, News 2 shown), not just the loading state.
        check(compose.waitFor(5_000) { compose.onAllNodes(hasText("News 1")).fetchSemanticsNodes().isEmpty() && compose.onAllNodes(hasText("News 2")).fetchSemanticsNodes().isNotEmpty() })
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 2")

        // Menu again removes it; focus must stay on something in the list area.
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Removed News 2 from Favourites")
        check(compose.waitFor(3_000) { runBlocking { container.libraryRepository.favoriteIds(ContentType.LIVE).first() }.isEmpty() })
        compose.awaitFocusOn("★ Favourites")
    }

    @Test
    fun right_whileChannelsLoad_keepsFocusInCategories() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    HomeScreen(
                        onPlayChannel = { _, _ -> }, onOpenMovie = {}, onOpenSeries = {}, onChangeAccount = {},
                        onResync = {}, onManageCategories = {}, onSignedOut = {},
                    )
                }
            }
        }
        compose.awaitText("News 1", 5_000)
        compose.awaitFocusOn("Live")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | Sport")
        compose.press(KeyEvent.KEYCODE_DPAD_UP, settleMs = 1) // one frame: well inside the 120 ms debounce
        // Straight away, before UK | News has loaded: Right must not throw focus to the tab bar.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News")
        // Same on the empty Favourites category.
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("★ Favourites")
        compose.awaitText("No favourite channels yet")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("★ Favourites")
        // Once channels are there, Right enters them as usual.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitText("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
    }

    @Test
    fun categoryManager_hidesAndShowsCountry() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { CategoryManagerScreen(type = ContentType.LIVE, onBack = {}) }
            }
        }
        compose.awaitText("Showing 3 of 3", 5_000, substring = true)
        compose.awaitFocusOn("UK")

        // Menu on a country: show only that one. (Kids has no tag, so it stays.)
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Showing only UK", 5_000, substring = true)
        compose.awaitText("Showing only UK. Other countries are hidden")
        assertEquals(listOf("UK | News", "UK | Sport", "Kids"), liveCategoryNames().filterNot { it.startsWith("★") })
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("Show all")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Showing 3 of 3", 5_000, substring = true)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | News") // Show all sits above the category list
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK")

        // Hide the whole UK group.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Showing 1 of 3", 5_000, substring = true)
        assertEquals(listOf("Kids"), liveCategoryNames().filterNot { it.startsWith("★") })
        compose.screenshot("08_categories_uk_hidden")

        // A single category inside a hidden group explains what to do instead.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Show UK first, on the left")

        // Show UK again, then hide only UK | Sport.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Showing 3 of 3", 5_000, substring = true)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | Sport")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Showing 2 of 3", 5_000, substring = true)
        assertEquals(listOf("UK | News", "Kids"), liveCategoryNames().filterNot { it.startsWith("★") })

        // Show all resets everything.
        compose.press(KeyEvent.KEYCODE_DPAD_UP, 3)
        compose.awaitFocusOn("Show all")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Showing 3 of 3", 5_000, substring = true)
        check(compose.onAllNodes(hasText("Hidden")).fetchSemanticsNodes().isEmpty())
    }
}
