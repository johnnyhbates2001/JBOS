package dev.jbos.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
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
                vod(6004, "SOC - Chelsea - Milan 20.01.2026", "30", 1_800_000_400),
            ))
            listOf("30", "31").forEach { container.catalogRepository.setCategoryHidden(ContentType.MOVIE, it, false) }
        }
    }

    @After fun tearDown() = compose.closeDatabase(container)

    /** Replays' tidied names are kept between launches: the next launch tidies none again, with the same result. */
    @Test fun tidiedNames_areKeptBetweenLaunches() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("sport-titles").toFile()
        fun launch() = dev.jbos.data.repo.CatalogRepository(container.database, container.accountRepository, container.settingsStore, null, cacheDir = dir)
        fun sortedLog() = org.robolectric.shadows.ShadowLog.getLogsForTag("JBOS-Catalog").map { it.msg }.filter { it.startsWith("Sorted ") }
        val first = launch()
        val latest = first.movies(Sport.LATEST_ID).first().map { it.name }
        val teams = first.sportTeamsOf(6001).map { it.key }
        val deadline = System.currentTimeMillis() + 5_000
        while (dir.listFiles().orEmpty().none { it.name.endsWith(".bin") } && System.currentTimeMillis() < deadline) kotlinx.coroutines.delay(50)

        org.robolectric.shadows.ShadowLog.clear()
        val next = launch()
        assertEquals(latest, next.movies(Sport.LATEST_ID).first().map { it.name })
        assertEquals(teams, next.sportTeamsOf(6001).map { it.key })
        assertTrue(sortedLog().toString(), sortedLog().single().contains("0 names new"))
        dir.deleteRecursively()
        Unit
    }

    @Test fun sportHasItsOwnLists_andLeavesMovies() = runBlocking {
        val repo = container.catalogRepository
        assertEquals(listOf("Latest", "Football", "Wrestling"), repo.sportCategories().first().map { it.name })
        assertEquals(
            listOf("Roma - Milan · 15 Apr 2026", "WWE Raw · 6 Apr 2026", "Arsenal vs Chelsea · 1 Mar 2026", "Chelsea - Milan · 20 Jan 2026"),
            repo.movies(Sport.LATEST_ID).first().map { it.name },
        )
        assertEquals(listOf(6002L, 6001L, 6004L), repo.movies(Sport.FOOTBALL.categoryId).first().map { it.id })

        // Not in Movies: neither its genres and Recently added, nor the provider's categories.
        assertTrue(repo.movies(Genre.recentId(ContentType.MOVIE)).first().none { it.id in 6001L..6004L })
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

    @Test fun followedTeams_haveTheirOwnLists_andSportSearchFindsThem() = runBlocking {
        val repo = container.catalogRepository
        val chelsea = Sport.teamKey(Sport.FOOTBALL, "Chelsea")
        val milan = Sport.teamKey(Sport.FOOTBALL, "Milan")
        assertEquals(listOf("Arsenal", "Chelsea"), repo.sportTeamsOf(6001).map { it.name })
        assertEquals(emptyList<String>(), repo.sportTeamsOf(6003).map { it.name })

        // Sport search: teams (most matches first) and matches (newest first), every word matching.
        val found = repo.searchSport("chel")
        assertEquals(listOf("Chelsea"), found.teams.map { it.name })
        assertEquals(2, found.teams.single().games)
        assertEquals(listOf(6001L, 6004L), found.games.map { it.id })
        assertEquals(listOf(6004L), repo.searchSport("milan chelsea").games.map { it.id })

        // One team: My teams. Two or more: each has a list too.
        repo.setSportTeamFollowed(chelsea, true)
        assertEquals(listOf("★ My teams", "Latest", "Football", "Wrestling"), repo.sportCategories().first().map { it.name })
        assertEquals(listOf(6001L, 6004L), repo.movies(Sport.MY_TEAMS_ID).first().map { it.id })
        repo.setSportTeamFollowed(milan, true)
        assertEquals(listOf("★ My teams", "Chelsea", "Milan", "Latest", "Football", "Wrestling"), repo.sportCategories().first().map { it.name })
        assertEquals(listOf(6002L, 6001L, 6004L), repo.movies(Sport.MY_TEAMS_ID).first().map { it.id })
        assertEquals(listOf(6002L, 6004L), repo.movies(Sport.teamCategoryId(milan)).first().map { it.id })
        repo.setSportTeamFollowed(chelsea, false)
        repo.setSportTeamFollowed(milan, false)
        assertEquals(listOf("Latest", "Football", "Wrestling"), repo.sportCategories().first().map { it.name })
    }

    @Test fun holdOkOnAMatch_followsATeam() {
        compose.showSection(container, Section.SPORT)
        compose.awaitText("Roma - Milan · 15 Apr 2026", 5_000)
        compose.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.awaitFocusOn("Roma - Milan · 15 Apr 2026")
        compose.press(KeyEvent.KEYCODE_MENU)
        // The menu is a dialog (its own window); key presses here go to the activity, so click it.
        compose.awaitText("★ Follow Roma", 5_000)
        compose.awaitText("★ Follow Milan")
        compose.onNode(androidx.compose.ui.test.hasText("★ Follow Milan")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.awaitText("★ My teams", 5_000)
        assertEquals(listOf(Sport.teamKey(Sport.FOOTBALL, "Milan")), runBlocking { container.catalogRepository.followedSportTeams().first().toList() })
        compose.screenshot("51_sport_my_teams")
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
