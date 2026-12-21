package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.guide.GuideViewModel
import dev.jbos.tv.ui.shell.Section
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

/** Item 22: Fast-forward and Rewind page the guide 2 hours at a time; Play/Pause goes back to now. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class GuidePagingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    /** The ruler's first label for a window starting at [startMs]: "20:00" or "Tomorrow 00:00". */
    private fun firstLabel(startMs: Long): String =
        Format.relativeDay(startMs)?.let { "$it ${Format.time(startMs)}" } ?: Format.time(startMs)

    private fun assertWindowStartsAt(startMs: Long) {
        compose.awaitText(firstLabel(startMs))
        // The label just past this window must not be showing.
        val after = startMs + GuideViewModel.WINDOW_MS
        assertEquals(0, compose.onAllNodes(hasText(Format.time(after), substring = true)).fetchSemanticsNodes().size)
    }

    @Test fun fastForwardRewindAndPlay_pageTheGuide() {
        val now = GuideViewModel.floorToSlot(System.currentTimeMillis())
        compose.showSection(container, Section.LIVE)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        assertWindowStartsAt(now)

        compose.press(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        assertWindowStartsAt(now + GuideViewModel.PAGE_MS)
        compose.press(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        assertWindowStartsAt(now + 2 * GuideViewModel.PAGE_MS)
        compose.awaitFocusOn("1  News 1") // the channel stays the same
        compose.screenshot("22_guide_paged")

        compose.press(KeyEvent.KEYCODE_MEDIA_REWIND)
        assertWindowStartsAt(now + GuideViewModel.PAGE_MS)

        compose.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        assertWindowStartsAt(now)

        // Rewind never goes before now.
        compose.press(KeyEvent.KEYCODE_MEDIA_REWIND)
        assertWindowStartsAt(now)
        compose.awaitFocusOn("1  News 1")
    }

    @Test fun relativeDay_namesTheDay() {
        val now = System.currentTimeMillis()
        val day = 24 * 60 * 60 * 1000L
        assertNull(Format.relativeDay(now, now))
        assertEquals("Tomorrow", Format.relativeDay(now + day, now))
        assertEquals("Yesterday", Format.relativeDay(now - day, now))
    }
}
