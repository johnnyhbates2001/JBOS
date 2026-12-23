package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The sleep timer belongs to the app: screens opening and closing keep it; leaving the app turns it off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SleepTimerAppTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    @Test fun keptFromScreenToScreen_offWhenTheAppIsLeft() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { JbosNavHost(container) } }
        }
        compose.awaitFocusOn("Play", 10_000) // Home's banner
        compose.runOnUiThread { container.sleepTimer.set(60) }

        // A player opens and closes (back to Home, as to the guide for another channel): the timer stays.
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("Retry", 60_000) // the player (the fake host can't play)
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitText("Recently added movies", 5_000, substring = true)
        compose.waitFor(500) { false }
        assertEquals(60, container.sleepTimer.state.value?.minutes)

        // Home pressed: off.
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.waitFor(1_000) { container.sleepTimer.state.value == null }
        assertNull(container.sleepTimer.state.value)
    }
}
