package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Back from a screen something opened puts focus back on that thing, not on the rail or the top. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class FocusReturnTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun startOnRail() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { JbosNavHost(container) } }
        }
        compose.awaitFocusOn("Play", 10_000)
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitFocusOn("Home")
    }

    /** Presses [key] until [text] has focus. */
    private fun pressUntil(key: Int, text: String, max: Int = 12) {
        repeat(max) {
            if (text in compose.focusedTexts()) return
            compose.press(key)
        }
        compose.awaitFocusOn(text, 1_000)
    }

    @Test fun searchSection_backFromAResult_focusesThatResult() {
        startOnRail()
        pressUntil(KeyEvent.KEYCODE_DPAD_DOWN, "Search")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(hasSetTextAction()).performTextReplacement("movie 1")
        compose.awaitText("Action Movie 11", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN) // the keyboard
        repeat(8) { if (compose.focusedTexts().all { it.length == 1 }) compose.press(KeyEvent.KEYCODE_DPAD_RIGHT) } // past the keys to the results
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Action Movie 10")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("Play", 10_000) // the film's page
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitFocusOn("Action Movie 10", 5_000)
        // And it stays there: the shell's safety net doesn't pull it to the rail.
        compose.waitFor(1_000) { false }
        compose.awaitFocusOn("Action Movie 10")
    }

    @Test fun backTwiceAtOnce_fromAFilm_leavesHomeShowing() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { JbosNavHost(container) } }
        }
        compose.awaitFocusOn("Play", 10_000) // Home's banner
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Details")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Add to Watchlist", 10_000) // the film's page
        // Two Backs in the same instant: the second must not pop Home too (an empty, black screen).
        compose.press(KeyEvent.KEYCODE_BACK, times = 2, settleMs = 0)
        compose.awaitText("Recently added movies", 5_000, substring = true)
        compose.waitFor(1_000) { false }
        compose.awaitText("Recently added movies", 1_000, substring = true)
    }

    @Test fun settings_backFromTheCategoryManager_focusesItsButton() {
        startOnRail()
        pressUntil(KeyEvent.KEYCODE_DPAD_DOWN, "Settings")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Account")
        pressUntil(KeyEvent.KEYCODE_DPAD_DOWN, "Catalog")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Sync now")
        pressUntil(KeyEvent.KEYCODE_DPAD_DOWN, "Live categories")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Movie categories")
        compose.screenshot("45_settings_categories")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Showing", 5_000, substring = true) // the category manager
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitFocusOn("Movie categories", 5_000)
        compose.waitFor(1_000) { false }
        compose.awaitFocusOn("Movie categories")
    }
}
