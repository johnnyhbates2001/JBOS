package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.player.PlayerScreen
import dev.jbos.tv.ui.theme.JbosTheme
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

/** Live TV player keys. (Streams can't actually play here: the host is fake.) */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerLiveTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    /** Presses a button in a dialog (key presses go to the screen behind it). */
    private fun click(text: String) {
        compose.onNode(androidx.compose.ui.test.hasText(text)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }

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
    fun mediaNextAndPrevious_changeChannel() {
        play(1001, "1")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_MEDIA_NEXT, settleMs = 600)
        compose.awaitText("2  News 2")
        compose.press(KeyEvent.KEYCODE_MEDIA_PREVIOUS, settleMs = 600)
        compose.awaitText("1  News 1")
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
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT) // Right shows the controls on live (OK opens the channel list)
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
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT) // Right shows the controls on live (OK opens the channel list)
        compose.awaitFocusOn("More info")
        // More info · Audio · Add to Favourites · More (no subtitle tracks here); in More: Picture · Stream info.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, times = 3)
        compose.awaitFocusOn("More")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("⛶  Picture: Fit") // the menu opens on its first entry
        click("Stream info")
        compose.awaitText("Dropped frames")
        compose.awaitText("Hide stream info")
        compose.screenshot("17_stream_info")
        click("Hide stream info")
        check(compose.waitFor(2_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Dropped frames")).fetchSemanticsNodes().isEmpty() })
    }

    @Test
    fun sleep_stepsThroughTheTimes_andOffAgain() {
        play(1001, "1")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("More info")
        // More info · Audio · Add to Favourites · More; in More: Picture · Stream info · Sleep.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, times = 3)
        compose.awaitFocusOn("More")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("⛶  Picture: Fit")
        click("Sleep: off")
        compose.awaitText("Sleep: 30 min")
        compose.awaitText("Sleep timer: playback stops in 30 min")
        // The app's timer, not this player's: it carries on to the next channel opened from the guide.
        check(container.sleepTimer.state.value?.minutes == 30)
        for (label in listOf("Sleep: 30 min", "Sleep: 60 min", "Sleep: 90 min", "Sleep: 120 min")) { compose.awaitText(label); click(label) }
        compose.awaitText("Sleep: off")
        compose.awaitText("Sleep timer off")
    }

    @Test
    fun ok_opensTheChannelList_andTunesFromIt() {
        play(1001, "1")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("OK to watch · ◀ categories · Back to close")
        compose.awaitFocusOn("1  News 1")
        compose.awaitText("Morning Bulletin") // what's on, from the guide
        // And what's next on the focused channel, under the list.
        compose.awaitText("NEXT  ", substring = true)
        compose.awaitText("Weather Watch", substring = true)
        compose.screenshot("20b_live_channel_list_next")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN, times = 2)
        compose.awaitFocusOn("3  News 3")
        // A channel without a guide: no next line (its space stays, so nothing moves).
        assertTrue(compose.waitFor(3_000) { compose.onAllNodes(hasText("NEXT", substring = true)).fetchSemanticsNodes().isEmpty() })
        compose.screenshot("20_live_channel_list")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        // The panel closes and News 3 plays, with Up/Down still zapping through News.
        check(compose.waitFor(3_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("OK to watch · ◀ categories · Back to close")).fetchSemanticsNodes().isEmpty() })
        compose.awaitText("3  News 3")
        compose.awaitText("3 / 12")
        compose.awaitText("◀ Previous: News 1")
    }

    @Test
    fun channelList_leftPicksAnotherCategory() {
        play(1001, "1")
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitFocusOn("1  News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")
        // Back closes the categories only, back to the channels.
        compose.press(KeyEvent.KEYCODE_BACK)
        compose.awaitFocusOn("1  News 1")
        compose.awaitText("OK to watch · ◀ categories · Back to close")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | Sport")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("101  Sport 1")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("1 / 5")
        // Back with nothing open leaves the player: here it just checks Back closed nothing else.
    }
}
