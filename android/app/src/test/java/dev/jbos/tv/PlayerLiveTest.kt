package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.player.PlayerScreen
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

/** Live TV player keys. (Streams can't actually play here: the host is fake.) */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerLiveTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private fun play(streamId: Long, categoryId: String) {
        val route = PlayerRoute(PlayerKind.LIVE, streamId, categoryId, "channel")
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { PlayerScreen(route = route, onExit = {}) }
            }
        }
    }

    @Test
    fun left_togglesBetweenTheLastTwoChannels() {
        play(1001, "1")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_UP, settleMs = 600) // to News 2, tuned after the debounce
        compose.awaitText("2  News 2")
        compose.awaitText("◀ Previous: News 1")
        compose.screenshot("31_live_previous_channel")

        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText("1  News 1")
        compose.awaitText("◀ Previous: News 2")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText("2  News 2")
    }

    @Test
    fun previous_canBeAChannelFromAnotherCategory() {
        // Sport 3 was watched before (e.g. picked from the guide), then News 4 is opened.
        runBlocking { container.catalogRepository.setLastChannel(2003) }
        play(1004, "1")
        compose.awaitText("4  News 4", 5_000)
        compose.awaitText("◀ Previous: Sport 3")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText("103  Sport 3")
        // Up/Down now zap through Sport.
        compose.press(KeyEvent.KEYCODE_DPAD_UP, settleMs = 600)
        compose.awaitText("104  Sport 4")
    }

    @Test
    fun moreInfo_showsTheProgrammeDescription() {
        play(1001, "1")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("More info")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("The headlines.")
        compose.awaitText("Morning Bulletin")
        compose.awaitText("Weather Watch", substring = true)
        compose.screenshot("25_live_more_info")

        compose.press(KeyEvent.KEYCODE_BACK)
        check(compose.waitFor(2_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("The headlines.")).fetchSemanticsNodes().isEmpty() })
    }

    @Test
    fun streamInfo_togglesTheCornerPanel() {
        play(1001, "1")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("More info")
        // More info · Audio · Picture · Stream info (no subtitle tracks here).
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, times = 3)
        compose.awaitFocusOn("Stream info")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("Dropped frames")
        compose.awaitText("Hide stream info")
        compose.screenshot("17_stream_info")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Dropped frames")).fetchSemanticsNodes().isEmpty() })
    }
}
