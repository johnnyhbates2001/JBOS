package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression test for "IllegalStateException: Release should only be called once", seen on the
 * Fire TV. Compose's focusRestorer pinned the item focus left from; when the list then dropped
 * that item, the pin was released twice on the way back in.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class FocusRestoreCrashTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    @Test
    fun itemRemovedWhileFocusIsElsewhere_reenteringListDoesNotCrash() {
        runBlocking {
            // Favourites list newest first: News 2, then News 1.
            container.libraryRepository.setFavorite(ContentType.LIVE, 1001, true)
            Thread.sleep(5)
            container.libraryRepository.setFavorite(ContentType.LIVE, 1002, true)
        }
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
        compose.awaitFocusOn("Live")
        compose.awaitText("News 1", 5_000) // the content has loaded
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("★ Favourites") // non-empty Favourites is the default category
        compose.awaitText("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 2")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")

        // Leave the list, then the item we left disappears from it.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("★ Favourites")
        runBlocking { container.libraryRepository.setFavorite(ContentType.LIVE, 1001, false) }
        check(compose.waitFor(5_000) { compose.onAllNodes(hasText("News 1")).fetchSemanticsNodes().isEmpty() })

        // Going back in must not crash, and lands on what's left.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 2")
        // And leaving again and switching category (the list is replaced) is fine too.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | News")
        compose.awaitText("News 3")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
    }
}
