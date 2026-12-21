package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.db.VodStreamEntity
import dev.jbos.data.db.toEntity
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.movies.MovieDetailScreen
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

/**
 * Items 13 and 48: one poster per title in a category, JBOS picking the copy; the detail page
 * offers the others behind "Other versions".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class MovieVersionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() {
        container = seededContainer()
        val acc = TEST_CREDS.accountId
        fun copy(id: Long, name: String, cat: String, poster: String?, index: Int) =
            VodStreamEntity(acc, id, name, dev.jbos.domain.rules.TitleNormalizer.normalize(name), poster, cat, 7.0, null, 2026, "mp4", index, 1)
        runBlocking {
            container.database.vodStreamDao().upsertAll(
                listOf(
                    copy(8001, "IN - Udta Teer (2026)", "10", null, 20),
                    copy(8002, "IN-CAM - Udta Teer (2026)", "10", "http://jbos-test.invalid/p.jpg", 21),
                    copy(8003, "AR-IN-S - Udta Teer (2026)", "10", null, 22),
                    copy(8004, "Udta Teer (2026) [4K]", "11", null, 0),
                ),
            )
        }
    }

    @After fun tearDown() {
        runBlocking { container.settingsStore.pickMovieVersion(TEST_CREDS.accountId, 0, listOf(8001L, 8002L, 8003L, 8004L)) }
        container.database.close()
    }

    @Test fun grid_showsOnePosterPerTitle_andThePickedCopy() = runBlocking {
        val repo = container.catalogRepository
        val udta = repo.movies("10").first().filter { "Udta Teer" in it.name }
        assertEquals(listOf(8001L), udta.map { it.id }) // not the cinema recording, even though it has the poster
        assertEquals(12, repo.movies("10").first().count { "Action Movie" in it.name })

        val versions = repo.movieVersions(8001)
        assertEquals(listOf(8001L, 8002L, 8003L, 8004L), versions.map { it.movie.id })
        assertEquals(listOf("IN", "IN-CAM", "AR-IN-S", "UHD"), versions.map { it.label })
        assertEquals("Comedy", versions.last().categoryName)

        repo.pickMovieVersion(8003, versions)
        assertEquals(listOf(8003L), repo.movies("10").first().filter { "Udta Teer" in it.name }.map { it.id })
        assertEquals(1, repo.movieVersions(5001L).size) // a movie with no copies
    }

    @Test fun versions_areFoundByTitleKey_onceTitlesAreKeyed() = runBlocking {
        val acc = TEST_CREDS.accountId
        val dao = container.database.vodStreamDao()
        fun film(id: Long, name: String, index: Int) =
            VodStreamEntity(acc, id, name, dev.jbos.domain.rules.TitleNormalizer.normalize(name), null, "10", 7.0, null, 2026, "mp4", index, 1)
        // 60 other films whose names contain "udta teer 2026", listed before the last real copy: a
        // name search capped at 50 rows never reached it.
        dao.upsertAll((1..60).map { film(8100L + it, "EN - Udta Teer (2026) Making Of $it", 30 + it) } + film(8200, "UK - Udta Teer (2026)", 500))
        assertEquals(listOf(8001L, 8002L, 8003L, 8004L), container.catalogRepository.movieVersions(8001).map { it.movie.id })

        container.catalogRepository.keyTitles()
        assertEquals(0, dao.unkeyed(acc, 10).size)
        assertEquals("udta teer 2026", dao.get(acc, 8200)!!.titleKey)
        assertEquals(listOf(8001L, 8002L, 8003L, 8200L, 8004L), container.catalogRepository.movieVersions(8001).map { it.movie.id })
        container.catalogRepository.keyTitles() // nothing left to do
    }

    @Test fun aSyncedTitle_comesWithItsKey() {
        val stream = dev.jbos.xtream.XtreamVodStream(streamId = 1, num = null, name = "4K-EN - Dune (2021) HEVC", icon = null, rating = null, addedEpochSec = null, categoryId = "1", containerExtension = "mkv", year = null)
        assertEquals("dune 2021", stream.toEntity(TEST_CREDS.accountId, 0, 1).titleKey)
    }

    @Test fun search_showsEachShowOnce_inTheUsersLanguage() = runBlocking {
        val acc = TEST_CREDS.accountId
        fun show(id: Long, name: String, index: Int) = dev.jbos.data.db.SeriesEntity(
            acc, id, name, dev.jbos.domain.rules.TitleNormalizer.normalize(name), "http://jbos-test.invalid/s.jpg", "20", 8.0, null, null, null, null, index, 1,
        )
        container.database.seriesDao().upsertAll(
            listOf(
                show(9001, "MAX - Rick and Morty (2013) (US)", 10),
                show(9002, "EN - Rick and Morty (2013) (US)", 11),
                show(9003, "GR - Rick and Morty (2013) (US)", 12),
                show(9004, "MAX - Rick and Morty: The Anime (2024) (US)", 13),
            ),
        )
        val repo = container.catalogRepository
        repo.showOnlyGroup(dev.jbos.domain.ContentType.SERIES, "EN")

        assertEquals(listOf(9002L, 9004L), repo.search("rick and morty").series.map { it.id })
        assertEquals(listOf(9002L, 9004L), repo.series("20").first().filter { "Rick" in it.name }.map { it.id })
        // The Greek copy isn't offered; the theme-tagged one is.
        assertEquals(setOf(9001L, 9002L), repo.seriesVersions(9002).map { it.series.id }.toSet())
    }

    @Test fun detailPage_listsTheVersions_andOpensOne() {
        var opened: Long? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { MovieDetailScreen(streamId = 8002, onPlay = { _, _ -> }, onBack = {}, onOpenVersion = { opened = it }) }
            }
        }
        compose.awaitFocusOn("Play", 5_000)
        compose.awaitText("Other versions")
        // The copies wait behind the button.
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("IN-CAM  ·  Action")).fetchSemanticsNodes().isEmpty())
        // Past Favourites and Retry details (details need the network).
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 3)
        compose.awaitFocusOn("Other versions")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.awaitText("IN-CAM  ·  Action")
        compose.awaitText("UHD  ·  Comedy")
        compose.screenshot("13_movie_versions")

        // Down to the versions row, back to its start (IN), then Right past the current copy to AR-IN-S.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.press(KeyEvent.KEYCODE_DPAD_LEFT, 4)
        compose.awaitFocusOn("IN  ·  Action")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        compose.awaitFocusOn("AR-IN-S  ·  Action")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened == 8003L })
    }
}
