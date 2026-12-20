package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.db.VodStreamEntity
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

/** Item 13: one poster per title in a category; the detail page lists and opens the copies. */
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
        assertEquals(listOf(8002L), udta.map { it.id }) // the copy with a poster
        assertEquals(12, repo.movies("10").first().count { "Action Movie" in it.name })

        val versions = repo.movieVersions(8001)
        assertEquals(listOf(8001L, 8002L, 8003L, 8004L), versions.map { it.movie.id })
        assertEquals(listOf("IN", "IN-CAM", "AR-IN-S", "UHD"), versions.map { it.label })
        assertEquals("Comedy", versions.last().categoryName)

        repo.pickMovieVersion(8003, versions)
        assertEquals(listOf(8003L), repo.movies("10").first().filter { "Udta Teer" in it.name }.map { it.id })
        assertEquals(1, repo.movieVersions(5001L).size) // a movie with no copies
    }

    @Test fun detailPage_listsTheVersions_andOpensOne() {
        var opened: Long? = null
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { MovieDetailScreen(streamId = 8002, onPlay = { _, _ -> }, onBack = {}, onOpenVersion = { opened = it }) }
            }
        }
        compose.awaitText("Versions", 5_000)
        compose.awaitText("IN-CAM  ·  Action")
        compose.awaitText("UHD  ·  Comedy")
        compose.awaitFocusOn("▶  Play")
        compose.screenshot("13_movie_versions")

        // Down to the versions row (first: IN), then Right past the current copy to AR-IN-S.
        compose.press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.awaitFocusOn("IN  ·  Action")
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        compose.awaitFocusOn("AR-IN-S  ·  Action")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened == 8003L })
    }
}
