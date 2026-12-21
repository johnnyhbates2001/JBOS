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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** TODO 1: past programmes on catch-up channels, in the guide and the player. Fake data only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class CatchupTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer
    private val now = System.currentTimeMillis()
    private val hour = 60 * 60 * 1000L

    private val fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    private fun t(ms: Long) = fmt.format(Instant.ofEpochMilli(ms)) + " +0000"

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            // News 1 (guide id news1.uk) keeps 3 days; News 2 (news2.uk) has no catch-up.
            val dao = container.database.liveStreamDao()
            val news1 = dao.get(TEST_CREDS.accountId, 1001)!!
            dao.upsertAll(listOf(news1.copy(hasArchive = true, archiveDays = 3)))
            val feed = """
                <tv>
                  <channel id="news1.uk"><display-name>News 1</display-name></channel>
                  <channel id="news2.uk"><display-name>News 2</display-name></channel>
                  <programme channel="news1.uk" start="${t(now - 26 * hour)}" stop="${t(now - 25 * hour)}"><title>Yesterday Show</title></programme>
                  <programme channel="news1.uk" start="${t(now - 3 * hour)}" stop="${t(now - 2 * hour)}"><title>Earlier Show</title></programme>
                  <programme channel="news1.uk" start="${t(now - 2 * hour)}" stop="${t(now - hour / 4)}"><title>Previous Show</title></programme>
                  <programme channel="news1.uk" start="${t(now - hour / 4)}" stop="${t(now + hour)}"><title>Current Show</title></programme>
                  <programme channel="news2.uk" start="${t(now - 3 * hour)}" stop="${t(now - 2 * hour)}"><title>Old News Two</title></programme>
                  <programme channel="news2.uk" start="${t(now - hour / 4)}" stop="${t(now + hour)}"><title>News Two Now</title></programme>
                </tv>
            """.trimIndent()
            container.epgRepository.importFeedForTest(TEST_CREDS.accountId, feed.byteInputStream())
        }
    }

    @After fun tearDown() { compose.closeDatabase(container) }

    @Test fun theGuideKeepsPastDaysOnlyForCatchupChannels() = runBlocking {
        val past = container.epgRepository.programmes(listOf("news1.uk", "news2.uk"), now - 30 * hour, now + 2 * hour).first()
        assertEquals(
            listOf("Yesterday Show", "Earlier Show", "Previous Show", "Current Show"),
            past["news1.uk"]?.map { it.title },
        )
        // Without catch-up, only the usual hour back is kept.
        assertEquals(listOf("News Two Now"), past["news2.uk"]?.map { it.title })
    }

    @Test fun leftGoesBackOnACatchupRow_andOkPlaysThePastProgramme() {
        var played: PlayerRoute? = null
        compose.showSection(container, Section.LIVE, onPlay = { played = it })
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        compose.awaitText("Current Show")

        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText("↺ Previous Show")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText("↺ Earlier Show")
        compose.awaitFocusOn("1  News 1") // still in the grid, not the categories
        compose.screenshot("1_guide_catchup")

        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitFor(3_000) { played != null }
        val route = played!!
        assertEquals(PlayerKind.CATCHUP, route.kind)
        assertEquals(1001L, route.streamId)
        // The feed has whole seconds.
        assertTrue(kotlin.math.abs(route.catchupStartMs - (now - 3 * hour)) < 1_000)
        assertTrue(kotlin.math.abs(route.catchupEndMs - (now - 2 * hour)) < 1_000)
        assertTrue(route.title!!.startsWith("Earlier Show"))
    }

    @Test fun aRowWithoutCatchupComesBackToNow() {
        compose.showSection(container, Section.LIVE)
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("1  News 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText("↺ Previous Show")
        // Down to News 2, which has no catch-up: its programme now is highlighted, not the past.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("2  News 2")
        compose.awaitText("News Two Now")
        // And Left from now leaves the grid, as before.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")
    }

}
