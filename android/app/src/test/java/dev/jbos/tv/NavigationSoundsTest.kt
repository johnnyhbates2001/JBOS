package dev.jbos.tv

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.SoundEffectConstants
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.NavigationSounds
import dev.jbos.tv.ui.common.navigationSounds
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.shell.Section
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.flow.first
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

/** Item 40: soft sounds for arrows and OK, silent while a key is held, switchable off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class NavigationSoundsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    // Nothing to put back: each test has its own settings file (seededContainer), so turning the
    // sounds off here can't reach another test. (Writing them back on sometimes hung on Windows.)
    @After fun tearDown() { compose.closeDatabase(container) }

    @Test
    fun effects_forArrowsAndOk_onlyOnFirstPress() {
        val down = KeyEvent.ACTION_DOWN
        assertEquals(SoundEffectConstants.NAVIGATION_DOWN, NavigationSounds.effectFor(KeyEvent.KEYCODE_DPAD_DOWN, down, 0))
        assertEquals(SoundEffectConstants.CLICK, NavigationSounds.effectFor(KeyEvent.KEYCODE_DPAD_CENTER, down, 0))
        assertNull(NavigationSounds.effectFor(KeyEvent.KEYCODE_DPAD_DOWN, down, 3)) // held: scrolling fast
        assertNull(NavigationSounds.effectFor(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.ACTION_UP, 0))
        assertNull(NavigationSounds.effectFor(KeyEvent.KEYCODE_BACK, down, 0))
    }

    @Test
    fun modifier_playsForPresses_andNotWhenOff() {
        val played = mutableListOf<Int>()
        var enabled by mutableStateOf(true)
        val first = FocusRequester()
        compose.setContent {
            JbosTheme {
                Column(Modifier.navigationSounds(enabled) { played += it }) {
                    JbosButton("One", onClick = {}, modifier = Modifier.focusRequester(first))
                    JbosButton("Two", onClick = {})
                }
            }
        }
        compose.runOnUiThread { first.requestFocus() }
        compose.waitForIdle()
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN) // at the bottom: still a sound, as on Fire TV
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(SoundEffectConstants.NAVIGATION_DOWN, SoundEffectConstants.NAVIGATION_DOWN, SoundEffectConstants.CLICK), played)

        // A held key repeats without sound.
        played.clear()
        compose.runOnUiThread {
            val now = SystemClock.uptimeMillis()
            compose.activity.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 2, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD))
        }
        compose.waitForIdle()
        assertEquals(emptyList<Int>(), played)

        enabled = false
        compose.waitForIdle()
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(emptyList<Int>(), played)
    }

    @Test
    fun settings_turnsThemOff() {
        compose.showSection(container, Section.SETTINGS)
        compose.awaitText("Playback", 5_000)
        compose.onAllNodes(hasText("Playback"))[0].performSemanticsAction(SemanticsActions.OnClick) // its page
        compose.awaitText("Navigation sounds", 5_000)
        val off = compose.onAllNodes(hasText("Off"))
        // The last Off on the page belongs to Navigation sounds (just above About).
        off[off.fetchSemanticsNodes().size - 1].performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(3_000) { runBlocking { !container.settingsStore.navigationSounds.first() } })
    }

    @Test
    fun settings_nextEpisodeCanWaitForOk() {
        compose.showSection(container, Section.SETTINGS)
        compose.awaitText("Playback", 5_000)
        compose.onAllNodes(hasText("Playback"))[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("Next episode", 5_000)
        check(runBlocking { container.settingsStore.autoplayNext.first() }) // on by default
        compose.onNode(hasText("Waits for OK")).performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(3_000) { runBlocking { !container.settingsStore.autoplayNext.first() } })
        compose.onNode(hasText("Plays by itself")).performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(3_000) { runBlocking { container.settingsStore.autoplayNext.first() } })
    }

    @Test
    fun settings_introsCanSkipThemselves() {
        compose.showSection(container, Section.SETTINGS)
        compose.awaitText("Playback", 5_000)
        compose.onAllNodes(hasText("Playback"))[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitText("Intros and recaps", 5_000)
        check(runBlocking { !container.settingsStore.autoSkipIntros.first() }) // off by default
        compose.onNode(hasText("Skip by themselves")).performSemanticsAction(SemanticsActions.OnClick)
        check(compose.waitFor(3_000) { runBlocking { container.settingsStore.autoSkipIntros.first() } })
    }
}
