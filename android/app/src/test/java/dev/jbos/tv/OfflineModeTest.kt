package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.common.OFFLINE_MESSAGE
import dev.jbos.tv.ui.nav.JbosNavHost
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.player.PlaybackErrors
import dev.jbos.tv.ui.player.PlayerScreen
import dev.jbos.tv.ui.theme.JbosTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Item 34: one banner while offline, browsing keeps working, and playback waits for the connection. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class OfflineModeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() {
        container.networkMonitor.forceForTest(null)
        container.database.close()
    }

    private fun gone(text: String) = compose.waitFor(3_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    @Test fun banner_showsWhileOffline_andTheHomePageStillWorks() {
        container.networkMonitor.forceForTest(false)
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { JbosNavHost(container) } }
        }
        compose.awaitText(OFFLINE_MESSAGE, 5_000)
        compose.awaitText("Recently added movies", 5_000) // the home page rows, from the downloaded catalog
        compose.screenshot("34_offline_home")

        container.networkMonitor.forceForTest(true)
        assertTrue(gone(OFFLINE_MESSAGE))
    }

    @Test fun playback_offline_saysSo_andRetriesWhenBack() {
        container.networkMonitor.forceForTest(false)
        val route = PlayerRoute(PlayerKind.LIVE, 1001, "1", "channel")
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { PlayerScreen(route = route, onExit = {}) } }
        }
        // The (fake) stream fails; with no connection that is the message, not a provider error.
        compose.awaitText(PlaybackErrors.OFFLINE.title, 60_000)

        // The connection returns: the player retries by itself, so the message goes.
        container.networkMonitor.forceForTest(true)
        assertTrue(gone(PlaybackErrors.OFFLINE.title))
    }
}
