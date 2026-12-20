package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.theme.JbosTheme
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

/** Item 18: the last few channels watched, on the home page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class RecentChannelsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private fun watch(vararg ids: Long) = runBlocking { ids.forEach { container.catalogRepository.setLastChannel(it) } }
    private fun recentIds() = runBlocking { container.catalogRepository.recentChannels().first().map { it.id } }

    @Test fun keepsFive_newestFirst_withoutTheContinueWatchingOne() {
        watch(1001, 1002, 1003)
        // News 3 is on Continue watching; the others follow, newest first.
        assertEquals(listOf(1002L, 1001L), recentIds())
        watch(1001) // watching one again moves it to the front
        assertEquals(listOf(1003L, 1002L), recentIds())
        watch(1004, 1005, 1006, 1007, 1008)
        assertEquals(listOf(1007L, 1006L, 1005L, 1004L), recentIds()) // five in all, with News 8

        // Removing the Continue watching channel doesn't just move it into the row.
        runBlocking { container.catalogRepository.forgetLastChannel() }
        assertEquals(listOf(1007L, 1006L, 1005L, 1004L), recentIds())
    }

    @Test fun homePage_showsTheRow_andHoldRemovesOne() {
        watch(1001, 1002, 1003)
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { HomeScreen(onOpenSection = {}, onOpenSettings = {}, onPlay = {}, onOpenMovie = {}, onOpenSeries = {}) }
            }
        }
        compose.awaitText("Recent channels", 5_000)
        compose.awaitText("News 2")
        compose.awaitText("News 1")

        // Continue watching (News 3) is the row above: Down twice from the tiles reaches the recent row.
        compose.awaitFocusOn("TV Guide")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 3")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 2")
        compose.screenshot("18_recent_channels")
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Removed News 2 from Recent channels")
        check(compose.waitFor(3_000) { recentIds() == listOf(1001L) })
    }
}
