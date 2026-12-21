package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.db.CategoryEntity
import dev.jbos.data.db.VodStreamEntity
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Genre
import dev.jbos.domain.rules.Sport
import dev.jbos.tv.di.AppContainer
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

/** TODO 50: sport replays leave Movies for a Sport section, by sport, newest match first. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class SportSectionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer
    private val acc = TEST_CREDS.accountId

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            val db = container.database
            db.categoryDao().upsertAll(listOf(
                CategoryEntity(acc, "MOVIE", "30", "SOCCER FOOTBALL", null, 5, 1),
                CategoryEntity(acc, "MOVIE", "31", "EN - WWE", null, 6, 1),
            ))
            fun vod(id: Long, name: String, cat: String, added: Long) =
                VodStreamEntity(acc, id, name, name.lowercase(), "http://img.invalid/$id.jpg", cat, null, added, null, "mp4", id.toInt(), 1)
            db.vodStreamDao().upsertAll(listOf(
                // Added in the wrong order: the match date decides.
                vod(6001, "SOC - Arsenal vs Chelsea 01.03.2026", "30", 1_800_000_300),
                vod(6002, "SOC - Roma - Milan 15.04.2026", "30", 1_800_000_100),
                vod(6003, "EN - WWE Raw  (06/04/2026)", "31", 1_800_000_200),
            ))
            listOf("30", "31").forEach { container.catalogRepository.setCategoryHidden(ContentType.MOVIE, it, false) }
        }
    }

    @After fun tearDown() = container.database.close()

    @Test fun sportHasItsOwnLists_andLeavesMovies() = runBlocking {
        val repo = container.catalogRepository
        assertEquals(listOf("Latest", "Football", "Wrestling"), repo.sportCategories().first().map { it.name })
        assertEquals(
            listOf("Roma - Milan · 15 Apr 2026", "WWE Raw · 6 Apr 2026", "Arsenal vs Chelsea · 1 Mar 2026"),
            repo.movies(Sport.LATEST_ID).first().map { it.name },
        )
        assertEquals(listOf(6002L, 6001L), repo.movies(Sport.FOOTBALL.categoryId).first().map { it.id })

        // Not in Movies: neither its genres and Recently added, nor the provider's categories.
        assertTrue(repo.movies(Genre.recentId(ContentType.MOVIE)).first().none { it.id in 6001L..6003L })
        container.settingsStore.setProviderCategories(acc, true)
        assertTrue(repo.categories(ContentType.MOVIE).first().none { it.name == "SOCCER FOOTBALL" || it.name == "EN - WWE" })
        // Nor looked up on TMDB.
        assertTrue(repo.providerCategories(ContentType.MOVIE).first().none { it.id == "30" })
        // Still found by search.
        assertTrue(repo.search("arsenal").movies.any { it.id == 6001L })

        // Hiding a sport category hides its replays here too.
        repo.setCategoryHidden(ContentType.MOVIE, "31", true)
        assertEquals(listOf("Latest", "Football"), repo.sportCategories().first().map { it.name })
    }

    @Test fun sportSection_opensAReplay() {
        var opened: Long? = null
        compose.showSection(container, Section.SPORT, onOpenMovie = { opened = it.id })
        compose.awaitText("Latest", 5_000)
        compose.awaitText("Roma - Milan · 15 Apr 2026", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Roma - Milan · 15 Apr 2026")
        compose.screenshot("50_sport")
        compose.press(KeyEvent.KEYCODE_DPAD_CENTER)
        check(compose.waitFor(2_000) { opened != null })
        assertEquals(6002L, opened)
    }
}
