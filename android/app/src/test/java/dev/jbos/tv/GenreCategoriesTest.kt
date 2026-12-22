package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Genre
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

/** TODO 43: genres in place of the provider's categories, and the switch back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class GenreCategoriesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var container: AppContainer

    @Before fun setUp() {
        container = seededContainer()
        runBlocking { container.settingsStore.setProviderCategories(TEST_CREDS.accountId, false) }
    }

    @After fun tearDown() = compose.closeDatabase(container)

    @Test fun listsShowGenres_withTheRightContents() = runBlocking {
        val repo = container.catalogRepository
        assertEquals(listOf("★ Favourites", "Sport", "News"), repo.categories(ContentType.LIVE).first().map { it.name })
        val news = repo.channels(Genre.LIVE_NEWS.categoryId(ContentType.LIVE)).first()
        assertEquals((1..12).map { "News $it" }, news.map { it.name }) // by channel number
        // The player's channel up/down follows the genre too.
        assertEquals(12, repo.channelsInCategory(Genre.LIVE_NEWS.categoryId(ContentType.LIVE)).size)

        assertEquals(listOf("For you", "Recently added", "Action & Adventure", "Comedy"), repo.categories(ContentType.MOVIE).first().map { it.name })
        assertEquals(12, repo.movies(Genre.ACTION.categoryId(ContentType.MOVIE)).first().size)
        assertEquals("Action Movie 12 (2022)", repo.movies(Genre.recentId(ContentType.MOVIE)).first().first().name)

        assertEquals(listOf("For you", "Recently added", "Drama"), repo.categories(ContentType.SERIES).first().map { it.name })
        assertEquals(3, repo.series(Genre.DRAMA.categoryId(ContentType.SERIES)).first().size)
        // Search still covers what the provider's shown categories hold.
        assertTrue(repo.search("action movie").movies.isNotEmpty())
    }

    @Test fun aFilmsOwnGenresBeatItsCategory() = runBlocking {
        val sent = mutableListOf<Pair<String, Int?>>()
        val lookups = dev.jbos.data.repo.MovieGenreRepository(
            container.database, container.accountRepository, container.catalogRepository,
            lookup = { title, year ->
                sent += title to year
                when (title) {
                    "Action Movie 1" -> listOf(dev.jbos.xtream.tmdb.TmdbMovie(101, "Action Movie 1", null, 2011, listOf(35), 12.5))
                    // TMDB's best guess is another film: its genres are used, but not its id.
                    "Action Movie 2" -> listOf(dev.jbos.xtream.tmdb.TmdbMovie(102, "Action Movie 2: The Return", null, 2012, listOf(28), 3.0))
                    else -> emptyList()
                }
            },
            pause = {},
        )
        lookups.fetch()
        // One lookup per film, with its plain title and year only.
        assertEquals(12, sent.size)
        assertTrue("Action Movie 1" to 2011 in sent)
        val repo = container.catalogRepository
        assertEquals(listOf("Action Movie 1 (2011)"), repo.movies(Genre.COMEDY.categoryId(ContentType.MOVIE)).first().map { it.name })
        val action = repo.movies(Genre.ACTION.categoryId(ContentType.MOVIE)).first().map { it.name }
        assertEquals(11, action.size) // the comedy left; films TMDB didn't know stay by their category
        assertTrue("Action Movie 1 (2011)" !in action)
        // Only the sure match keeps TMDB's id (for Trakt) and popularity.
        val dao = container.database.movieGenreDao()
        assertEquals(101L, dao.tmdbId(TEST_CREDS.accountId, 5001L))
        assertEquals(null, dao.tmdbId(TEST_CREDS.accountId, 5002L))
        assertEquals(listOf(5001L), dao.streamsWithTmdbId(TEST_CREDS.accountId, 101L))
        // Nothing is looked up twice.
        lookups.fetch()
        assertEquals(12, sent.size)
        // A film looked up before ids were kept is looked up once more.
        dao.upsertAll(listOf(dev.jbos.data.db.MovieGenreEntity(TEST_CREDS.accountId, 5003L, "|ACTION|", 0L)))
        lookups.fetch()
        assertEquals(13, sent.size)
        assertEquals("Action Movie 3" to 2013, sent.last())
    }

    /** Genre lists come from an index built ahead of time; it follows films' genres changing. */
    @Test fun filmGenreLists_followNewGenres() = runBlocking {
        val repo = container.catalogRepository
        val acc = TEST_CREDS.accountId
        val action = Genre.ACTION.categoryId(ContentType.MOVIE)
        val comedy = Genre.COMEDY.categoryId(ContentType.MOVIE)
        assertEquals(12, repo.movies(action).first().size) // builds the index
        container.database.movieGenreDao().upsertAll(listOf(dev.jbos.data.db.MovieGenreEntity(acc, 5001L, "|COMEDY|", 1L)))
        // Room tells the index about the write shortly after it commits.
        val deadline = System.currentTimeMillis() + 5_000
        while (repo.movies(comedy).first().map { it.name } != listOf("Action Movie 1 (2011)") && System.currentTimeMillis() < deadline) kotlinx.coroutines.delay(50)
        assertEquals(listOf("Action Movie 1 (2011)"), repo.movies(comedy).first().map { it.name })
        assertTrue("Action Movie 1 (2011)" !in repo.movies(action).first().map { it.name })
    }

    /** The film genre index is kept between launches: the next one loads it, unless films have changed since. */
    @Test fun filmGenreIndex_isKeptBetweenLaunches() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("film-index").toFile()
        fun launch() = dev.jbos.data.repo.CatalogRepository(
            container.database, container.accountRepository, container.settingsStore, null, cacheDir = dir, filmIndexKeepMs = 0,
        )
        val action = Genre.ACTION.categoryId(ContentType.MOVIE)
        val comedy = Genre.COMEDY.categoryId(ContentType.MOVIE)
        fun catalogLog() = org.robolectric.shadows.ShadowLog.getLogsForTag("JBOS-Catalog").map { it.msg }
        suspend fun waitFor(what: String, check: suspend () -> Boolean) {
            val deadline = System.currentTimeMillis() + 5_000
            while (!check() && System.currentTimeMillis() < deadline) kotlinx.coroutines.delay(50)
            assertTrue(what, check())
        }

        assertEquals(12, launch().movies(action).first().size)
        waitFor("kept") { dir.listFiles().orEmpty().any { it.name.endsWith(".bin") } }

        // The next launch loads it rather than reading every film again.
        org.robolectric.shadows.ShadowLog.clear()
        assertEquals(12, launch().movies(action).first().size)
        assertTrue(catalogLog().any { it.startsWith("Loaded the film genre index") && "out of date" !in it })
        assertTrue(catalogLog().none { it.startsWith("Built the film genre index") })

        // Films' genres change between launches: it's out of date, and the lists catch up.
        container.database.movieGenreDao().upsertAll(listOf(dev.jbos.data.db.MovieGenreEntity(TEST_CREDS.accountId, 5001L, "|COMEDY|", 1L)))
        org.robolectric.shadows.ShadowLog.clear()
        val next = launch()
        waitFor("caught up") { next.movies(comedy).first().map { it.name } == listOf("Action Movie 1 (2011)") }
        assertTrue(catalogLog().any { it.startsWith("Loaded the film genre index") && "out of date" in it })
        dir.deleteRecursively()
        Unit
    }

    @Test fun settingsSwitchBringsBackTheProvidersCategories() = runBlocking {
        val repo = container.catalogRepository
        repo.setUseProviderCategories(true)
        assertEquals(listOf("★ Favourites", "UK | News", "UK | Sport", "Kids"), repo.categories(ContentType.LIVE).first().map { it.name })
    }

    @Test fun moviesScreen_opensOnAGenre() {
        compose.showSection(container, Section.MOVIES)
        compose.awaitText("Action & Adventure", 10_000)
        compose.awaitText("Action Movie 12", 10_000)
        compose.screenshot("43_genres_movies")
    }
}
