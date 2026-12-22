package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.db.SeriesEntity
import dev.jbos.domain.ContentType
import dev.jbos.domain.Episode
import dev.jbos.domain.SeriesDetails
import dev.jbos.tv.di.AppContainer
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

/** Item 21: a favourite series that gains episodes after a sync gets a badge and a Home row. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class NewEpisodesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { compose.closeDatabase(container) }

    private fun touchSeries(id: Long, lastModified: Long) = runBlocking {
        val acc = TEST_CREDS.accountId
        val s = container.database.seriesDao().get(acc, id)!!
        container.database.seriesDao().upsertAll(listOf(s.copy(lastModifiedEpochSec = lastModified)))
    }

    /** Drama Series 1 and 2 are favourites; 1 gains two episodes after a sync. */
    private fun seriesOneGainsEpisodes() {
        val catalog = container.catalogRepository
        var counts = mapOf(7001L to 10, 7002L to 4)
        val asked = mutableListOf<Long>()
        val count: suspend (Long) -> Int = { id -> asked += id; counts.getValue(id) }
        runBlocking {
            container.libraryRepository.setFavorite(ContentType.SERIES, 7001, true)
            container.libraryRepository.setFavorite(ContentType.SERIES, 7002, true)
            touchSeries(7001, 100)
            touchSeries(7002, 100)
            // The first check is a baseline: nothing is new yet.
            assertEquals(0, catalog.checkNewEpisodes(count))
            assertEquals(listOf(7001L, 7002L), asked.sorted())

            // Nothing changed at the provider: no requests at all.
            asked.clear()
            assertEquals(0, catalog.checkNewEpisodes(count))
            assertEquals(emptyList<Long>(), asked)

            // Drama Series 1 gets two more episodes; only it is fetched again.
            counts = mapOf(7001L to 12, 7002L to 4)
            touchSeries(7001, 200)
            assertEquals(1, catalog.checkNewEpisodes(count))
            assertEquals(listOf(7001L), asked)
        }
    }

    @Test
    fun episodeCountGrows_showsTheHomeRow() {
        seriesOneGainsEpisodes()
        compose.showSection(container, Section.HOME)
        compose.awaitText("New episodes", 10_000)
        compose.awaitText("Drama Series 1")
        compose.screenshot("21_home_new_episodes")
    }

    @Test
    fun episodeCountGrows_badgesThePoster_openingClearsIt() {
        seriesOneGainsEpisodes()
        compose.showSection(container, Section.SERIES)
        compose.awaitText("Drama Series 1", 10_000)
        compose.awaitText("NEW")
        compose.screenshot("21_series_new_badge")

        // Opening the series (its details load) clears it.
        val catalog = container.catalogRepository
        runBlocking {
            val series = catalog.seriesItem(7001)!!
            val episodes = (1..12).map { Episode(70_000L + it, 7001, 1, it, "Episode $it", "mp4", null, null, null) }
            catalog.markSeriesSeen(SeriesDetails(series, null, null, null, null, null, emptyList(), episodes))
            assertEquals(emptyList<Any>(), catalog.seriesWithNewEpisodes().first())
        }
        check(compose.waitFor(5_000) { compose.onAllNodes(hasText("NEW")).fetchSemanticsNodes().isEmpty() })
    }
}
