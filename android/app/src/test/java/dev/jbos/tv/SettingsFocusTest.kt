package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.settings.SettingsScreen
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Up and Down at the ends of a Settings page stay on it, rather than landing on another page's entry. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SettingsFocusTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }

    @After fun tearDown() { compose.closeDatabase(container) }

    private fun focused(text: String) = compose.onAllNodes(isFocused() and hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    /** On the Trakt page's button, rather than an entry in the list (which has the blurb too). */
    private fun onPage() = focused("Trakt") && !focused("History and For you")

    @Test fun downPastAPagesLastButton_staysOnThePage() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { SettingsScreen(EntryFocus(), onChangeAccount = {}, onResync = {}, onManageCategories = {}, onSignedOut = {}) }
            }
        }
        compose.awaitText("Login, status and servers")
        // Onto Trakt in the list, then into its page: one button.
        compose.onNode(hasText("History and For you")).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(compose.waitFor(3_000) { focused("Trakt") && !focused("History and For you") })

        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, times = 3)
        assertTrue("Down left the page", onPage())
        compose.press(KeyEvent.KEYCODE_DPAD_UP, times = 2)
        assertTrue("Up left the page", onPage())

        // Left still goes back to the page's own entry.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(compose.waitFor(3_000) { focused("History and For you") })
    }

    /** A reminder fires (and leaves the list) while its Cancel has focus: focus stays on the page. */
    @Test fun reminderFiringUnderFocus_keepsFocusOnThePage() {
        val repo = container.catalogRepository
        val hit = runBlocking { repo.searchProgrammes("Weather Watch").first() }
        runBlocking { repo.setReminder(hit, true) }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { SettingsScreen(EntryFocus(), onChangeAccount = {}, onResync = {}, onManageCategories = {}, onSignedOut = {}) }
            }
        }
        compose.awaitText("Login, status and servers")
        compose.onNode(hasText("Rows and things you follow")).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitText("Weather Watch")
        compose.onNode(hasText("Cancel")).performSemanticsAction(SemanticsActions.RequestFocus)
        assertTrue(compose.waitFor(3_000) { focused("Cancel") })

        // What popping it up does: the reminder is used up.
        runBlocking { repo.clearReminders(repo.reminders().first().map { it.key }) }
        assertTrue("Focus left the page", compose.waitFor(3_000) { focused("Off") })
    }

    /** Signing out wipes the login (hard to type again on a TV): it takes a second OK. */
    @Test fun signOut_takesASecondOk() {
        var signedOut = false
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { SettingsScreen(EntryFocus(), onChangeAccount = {}, onResync = {}, onManageCategories = {}, onSignedOut = { signedOut = true }) }
            }
        }
        compose.awaitText("Login, status and servers")
        compose.onNode(hasText("Login, status and servers")).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT) // into the page: Refresh
        assertTrue(compose.waitFor(3_000) { focused("Refresh") })
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, times = 2) // Change account, Sign out
        assertTrue(compose.waitFor(3_000) { focused("Sign out") })
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(compose.waitFor(3_000) { focused("OK again to sign out") })
        assertTrue("signed out on the first OK", !signedOut && runBlocking { container.accountRepository.credentials.first() } != null)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(compose.waitFor(3_000) { signedOut })
    }

    /** Deleting a profile removes the focused Delete: focus goes to "Add profile…" on the same page. */
    @Test fun deletingAProfile_focusesAddProfile() {
        runBlocking { container.profileRepository.add("Sam")!! }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { SettingsScreen(EntryFocus(), onChangeAccount = {}, onResync = {}, onManageCategories = {}, onSignedOut = {}) }
            }
        }
        compose.awaitText("Login, status and servers")
        compose.onNode(hasText("Who's watching")).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitText("Sam")
        compose.onNode(hasText("Delete")).performSemanticsAction(SemanticsActions.RequestFocus)
        assertTrue(compose.waitFor(3_000) { focused("Delete") })
        compose.screenshot("61_settings_profiles")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        // The first OK only asks: nothing is deleted yet.
        assertTrue(compose.waitFor(3_000) { focused("OK again to delete") })
        compose.awaitText("Deletes everything Sam saved", substring = true)
        assertTrue(runBlocking { container.profileRepository.profiles.first() }.any { it.name == "Sam" })
        // Leaving it disarms it: back on it, one OK only asks again.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(compose.waitFor(3_000) { !focused("OK again to delete") })
        compose.onNode(hasText("Delete")).performSemanticsAction(SemanticsActions.RequestFocus)
        assertTrue(compose.waitFor(3_000) { focused("Delete") })
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(compose.waitFor(3_000) { focused("OK again to delete") })
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("Focus left the page", compose.waitFor(3_000) { focused("Add profile") })
    }
}
