package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.shell.Section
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

/** Item 29: programmes matching what you follow show on Home; OK watches one that's on now. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ComingUpTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer
    private var played: PlayerRoute? = null

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    @Test
    fun followedKeywords_showComingUp_andOkPlaysWhatsOn() {
        runBlocking {
            container.catalogRepository.setFollowing("weather", true)
            container.catalogRepository.setFollowing("Bulletin", true)
            container.catalogRepository.setFollowing("BULLETIN", true) // same keyword, any case
            assertEquals(listOf("weather", "Bulletin"), container.catalogRepository.follows().first())
        }
        compose.showSection(container, Section.HOME, onPlay = { played = it })
        compose.awaitFocusOn("Play", 10_000)
        compose.awaitText("Coming up for you", 5_000)
        compose.awaitText("Weather Watch")
        compose.screenshot("29_home_coming_up")

        // On now comes first, and is the way into the row.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Morning Bulletin")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Weather Watch")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER) // later on: sets a reminder, doesn't play
        compose.awaitText("🔔 Reminder set: Weather Watch", 3_000, substring = true)
        assertEquals(null, played)
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER) // and OK again clears it
        compose.awaitText("Reminder removed: Weather Watch", 3_000, substring = true)
        compose.waitFor(500) { false }
        compose.awaitFocusOn("Weather Watch") // the row stays put while the reminder is saved

        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("Morning Bulletin")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(3_000) { played != null })
        assertEquals(PlayerKind.LIVE, played?.kind)
        assertEquals(1001L, played?.streamId)
        assertEquals("1", played?.categoryId)

        // Unfollowing everything hides the row.
        runBlocking {
            container.catalogRepository.setFollowing("weather", false)
            container.catalogRepository.setFollowing("bulletin", false)
        }
        check(compose.waitFor(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Coming up for you")).fetchSemanticsNodes().isEmpty() })
    }
}
