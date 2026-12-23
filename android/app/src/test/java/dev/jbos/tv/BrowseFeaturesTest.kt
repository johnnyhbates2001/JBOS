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
import dev.jbos.tv.ui.shell.Section
import dev.jbos.tv.ui.search.SearchScreen
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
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
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun programme(title: String) = runBlocking {
        container.database.epgDao().observeForChannels(TEST_CREDS.accountId, listOf("news1.uk", "news2.uk"), 0, Long.MAX_VALUE)
            .first().single { it.title == title }
    }

    @Test
    fun guide_stepsThroughProgrammes_andPlays() {
        var played: Long? = null
        compose.showSection(container, Section.LIVE, onPlayChannel = { id, _ -> played = id })
        compose.awaitFocusOn("UK | News", 5_000)
        compose.awaitText("Morning Bulletin", 5_000)

        // Right enters the grid on the first channel, at what's on now.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
        val bulletin = programme("Morning Bulletin")
        val weather = programme("Weather Watch")
        compose.awaitText("The headlines.")
        compose.awaitText(Format.timeRange(bulletin.startEpochMs, bulletin.stopEpochMs), substring = true)
        compose.screenshot("11_guide")

        // Right moves to the next programme on the same channel.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitText(Format.timeRange(weather.startEpochMs, weather.stopEpochMs), substring = true)
        compose.awaitFocusOn("News 1")

        // Left goes back to now, and Left again leaves for the categories.
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitText(Format.timeRange(bulletin.startEpochMs, bulletin.stopEpochMs), substring = true)
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.awaitFocusOn("UK | News")

        // Select on a row plays that channel.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 2")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { played != null })
        assertEquals(1002L, played)
    }

    @Test
    fun seriesTab_opensSeries() {
        var opened: Long? = null
        compose.showSection(container, Section.SERIES, onOpenSeries = { opened = it })
        compose.awaitText("Drama Series 1", 5_000)
        compose.awaitFocusOn("Drama")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Drama Series 1")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Drama Series 2")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(7002L, opened)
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
        compose.awaitText("News 1", 5_000)
        compose.awaitText("TOP RESULT")
        compose.screenshot("12_search")

        // Right from the box reaches the top result (the channel News 1); Select plays it and saves the search.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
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

    @Test
    fun search_pickingARecentSearch_focusesItsTopResult() {
        runBlocking { container.catalogRepository.addRecentSearch("news 1") }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    SearchScreen(entry = dev.jbos.tv.ui.common.rememberEntryFocus(), onPlayChannel = {}, onOpenMovie = {}, onOpenSeries = {})
                }
            }
        }
        compose.awaitText("Recent searches", 5_000)
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("news 1")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        // The button pressed is gone; focus lands on the top result, not nowhere.
        compose.awaitText("TOP RESULT", 5_000)
        compose.awaitFocusOn("News 1", 5_000)
    }

    @Test
    fun search_downFromTheChannelsReachesTheRowsBelow() {
        runBlocking {
            container.database.seriesDao().upsertAll(listOf(
                dev.jbos.data.db.SeriesEntity(TEST_CREDS.accountId, 7100L, "News Review", "news review", null, "20", 7.0, null, 2020, null, null, 9, 1),
            ))
        }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    SearchScreen(entry = dev.jbos.tv.ui.common.rememberEntryFocus(), onPlayChannel = {}, onOpenMovie = {}, onOpenSeries = {})
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("news")
        compose.awaitText("News Review", 5_000)
        // Right from the box: the top result (the show whose name starts with "news"), then Down to the channels.
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("TOP RESULT")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        // Let the focus scale-up and lift finish: the bug only shows once the card has grown.
        Thread.sleep(500); compose.waitForIdle()
        // Down leaves the channels for the series, rather than moving along the channels.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News Review")
        compose.press(KeyEvent.KEYCODE_DPAD_UP)
        compose.awaitFocusOn("News 1")
    }

    @Test
    fun search_holdOkOnAPoster_addsItToTheWatchlist() {
        runBlocking {
            container.database.seriesDao().upsertAll(listOf(
                dev.jbos.data.db.SeriesEntity(TEST_CREDS.accountId, 7100L, "News Review", "news review", null, "20", 7.0, null, 2020, null, null, 9, 1),
            ))
        }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme {
                    SearchScreen(entry = dev.jbos.tv.ui.common.rememberEntryFocus(), onPlayChannel = {}, onOpenMovie = {}, onOpenSeries = {})
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("news")
        compose.awaitText("News Review", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("TOP RESULT")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News 1")
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("News Review")
        // The menu key (as hold OK) on a show: its Watchlist entry, and no "watched" (that's for films).
        compose.press(KeyEvent.KEYCODE_MENU)
        compose.awaitText("Add to Watchlist", 5_000)
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasText("✓ Mark as watched")).fetchSemanticsNodes().size)
        compose.clickInMenu("Add to Watchlist")
        check(compose.waitFor(3_000) {
            7100L in runBlocking { container.libraryRepository.favoriteIds(dev.jbos.domain.ContentType.SERIES).first() }
        })
    }
}
