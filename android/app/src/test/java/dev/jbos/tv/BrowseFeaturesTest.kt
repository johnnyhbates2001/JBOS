package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextReplacement
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.Series
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.search.SearchScreen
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

/** TV guide, search, series and format/pin rules, driven with remote key presses. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class BrowseFeaturesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private fun home(onPlay: (Channel, String) -> Unit = { _, _ -> }, onOpenSeries: (Series) -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    HomeScreen(
                        onPlayChannel = onPlay, onOpenMovie = {}, onOpenSeries = onOpenSeries, onChangeAccount = {},
                        onResync = {}, onManageCategories = {}, onSignedOut = {},
                    )
                }
            }
        }
        compose.awaitFocusOn("Live")
    }

    private fun programme(title: String) = runBlocking {
        container.database.epgDao().observeForChannels(TEST_CREDS.accountId, listOf("news1.uk", "news2.uk"), 0, Long.MAX_VALUE)
            .first().single { it.title == title }
    }

    @Test
    fun liveRows_showWhatsOnNow() {
        home()
        compose.awaitText("Morning Bulletin", 5_000)
        compose.awaitText("Business Hour")
        compose.screenshot("10_live_now_next")
    }

    @Test
    fun guide_stepsThroughProgrammes_andPlays() {
        var played: Channel? = null
        home(onPlay = { ch, _ -> played = ch })
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Guide")
        compose.awaitText("Morning Bulletin", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("UK | News")

        // Right enters the grid on the first channel, at what's on now.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        val bulletin = programme("Morning Bulletin")
        val weather = programme("Weather Watch")
        compose.awaitText("The headlines.")
        compose.awaitText(Format.timeRange(bulletin.startEpochMs, bulletin.stopEpochMs), substring = true)
        compose.screenshot("11_guide")

        // Right moves to the next programme on the same channel.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitText(Format.timeRange(weather.startEpochMs, weather.stopEpochMs), substring = true)
        compose.awaitFocusOn("1  News 1")

        // Left goes back to now, and Left again leaves for the categories.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText(Format.timeRange(bulletin.startEpochMs, bulletin.stopEpochMs), substring = true)
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")

        // Select on a row plays that channel.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("1  News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("2  News 2")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(1002L, played?.id)
    }

    @Test
    fun seriesTab_opensSeries() {
        var opened: Series? = null
        home(onOpenSeries = { opened = it })
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 3)
        compose.awaitFocusOn("Series")
        compose.awaitText("Drama Series 1", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("Drama")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Drama Series 1")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Drama Series 2")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(7002L, opened?.id)
    }

    @Test
    fun search_findsChannelsAndSeries_andRemembersQuery() {
        var played: Channel? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    SearchScreen(
                        entry = dev.jbos.tv.ui.common.rememberEntryFocus(),
                        onPlayChannel = { played = it },
                        onOpenMovie = {},
                        onOpenSeries = {},
                    )
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("news 1")
        compose.awaitText("News 12", 5_000)
        compose.awaitText("News 1")
        compose.screenshot("12_search")

        // Down from the box reaches the first result; Select plays it and saves the search.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(1001L, played?.id)
        check(compose.waitFor(3_000) {
            runBlocking { container.catalogRepository.recentSearches().first() } == listOf("news 1")
        })

        // Series are found too; hidden categories aren't searched.
        compose.onNode(hasSetTextAction()).performTextReplacement("drama")
        compose.awaitText("Drama Series 3", 5_000)
        runBlocking { container.catalogRepository.setCategoryHidden(ContentType.SERIES, "20", true) }
        compose.onNode(hasSetTextAction()).performTextReplacement("drama s")
        compose.awaitText("Nothing found", 5_000, substring = true)
    }
}
