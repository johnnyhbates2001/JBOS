package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.db.ChannelFailureEntity
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.shell.Section
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.player.PlayerScreen
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Item 14: channels that failed to play are greyed out (or hidden) and skipped when zapping. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class DeadChannelsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() {
        runBlocking { container.catalogRepository.setHideDeadChannels(false) }
        compose.closeDatabase(container)
    }

    @Test fun failures_areRemembered_clearedByPlaying_andExpireAfterAWeek() = runBlocking {
        val library = container.libraryRepository
        library.recordChannelFailure(1003)
        assertEquals(setOf(1003L), library.failedChannelIds().first())
        library.clearChannelFailure(1003)
        assertEquals(emptySet<Long>(), library.failedChannelIds().first())

        val longAgo = System.currentTimeMillis() - LibraryRepository.DEAD_CHANNEL_MS - 60_000
        container.database.channelFailureDao().upsert(ChannelFailureEntity(TEST_CREDS.accountId, 1004, longAgo))
        assertEquals(emptySet<Long>(), library.failedChannelIds().first())
    }

    @Test fun guide_greysOutOrHidesFailedChannels() {
        runBlocking { container.libraryRepository.recordChannelFailure(1003) }
        compose.showSection(container, Section.LIVE)
        compose.awaitText("3  News 3", 5_000)
        compose.awaitText("✕ ", substring = true)

        runBlocking { container.catalogRepository.setHideDeadChannels(true) }
        assertTrue(compose.waitFor(3_000) { compose.onAllNodes(hasText("3  News 3")).fetchSemanticsNodes().isEmpty() })
        compose.awaitText("4  News 4")
    }

    @Test fun zapping_skipsFailedChannels() {
        runBlocking { container.libraryRepository.recordChannelFailure(1002) }
        val route = PlayerRoute(PlayerKind.LIVE, 1001, "1", "channel")
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) { JbosTheme { PlayerScreen(route = route, onExit = {}) } }
        }
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_UP, settleMs = 600)
        compose.awaitText("3  News 3")
    }
}
