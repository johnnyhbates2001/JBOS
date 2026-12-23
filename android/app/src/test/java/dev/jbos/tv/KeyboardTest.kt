package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.search.SearchScreen
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Item 47: the keyboard opens only on OK, is QWERTY, and Back / Search close it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class KeyboardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    private val label = "Search everything"

    private fun showSearch() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    val entry = rememberEntryFocus()
                    SearchScreen(entry = entry, onPlayChannel = {}, onOpenMovie = {}, onOpenSeries = {})
                    LaunchedEffect(Unit) { repeat(10) { if (!entry.tryFocus()) kotlinx.coroutines.delay(50) else return@LaunchedEffect } }
                }
            }
        }
        compose.awaitFocusOn(label, 5_000)
    }

    private fun keyboardShown() = compose.onAllNodes(hasText("qwerty".take(1))).fetchSemanticsNodes().isNotEmpty() &&
        compose.onAllNodes(hasText("Space")).fetchSemanticsNodes().isNotEmpty()

    @Test fun aPassword_isMaskedForAccessibility() {
        compose.setContent {
            JbosTheme {
                dev.jbos.tv.ui.components.JbosInputField(value = "hunter22", onValueChange = {}, label = "Password", isPassword = true)
            }
        }
        val node = compose.onNode(hasSetTextAction()).fetchSemanticsNode()
        val text = node.config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        org.junit.Assert.assertEquals("••••••••", text)
        org.junit.Assert.assertTrue(androidx.compose.ui.semantics.SemanticsProperties.Password in node.config)
    }

    @Test fun focusDoesNotOpenIt_okDoes_andKeysType() {
        showSearch()
        // Resting on the box opens nothing.
        compose.waitFor(500) { false }
        check(!keyboardShown()) { "keyboard opened on focus" }

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("q", 5_000)
        compose.screenshot("41_keyboard")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER) // q
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("w")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER) // w
        compose.awaitText("qw▏")

        // The rows are QWERTY: Down from q is a, then z (Shift is left of z).
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("a")

        // Back closes the keyboard only, and focus returns to the box with the text kept.
        compose.press(KeyEvent.KEYCODE_BACK)
        check(compose.waitFor(3_000) { !keyboardShown() })
        compose.awaitFocusOn(label)
        compose.awaitText("qw")
    }

    @Test fun searchKey_closesIt_andGoesToTheResults() {
        showSearch()
        compose.onNode(hasSetTextAction()).performTextReplacement("news 1")
        compose.awaitText("News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("q", 5_000)
        // q → a → Shift → the bottom row's #+= key, then along to Search.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, 3)
        compose.awaitFocusOn("#+=")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 3)
        compose.awaitFocusOn("Search")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(3_000) { !keyboardShown() })
        compose.awaitFocusOn("News 1")
    }
}
