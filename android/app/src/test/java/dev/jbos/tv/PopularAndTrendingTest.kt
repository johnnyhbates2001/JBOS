package dev.jbos.tv

import dev.jbos.data.db.MovieGenreEntity
import dev.jbos.data.db.SeriesTmdbEntity
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Genre
import dev.jbos.domain.rules.SortOrder
import dev.jbos.tv.di.AppContainer
import dev.jbos.xtream.tmdb.TmdbMovie
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** TODO 26: films and shows sorted by TMDB popularity, and a Trending category from TMDB. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PopularAndTrendingTest {
    private lateinit var container: AppContainer
    private val acc = TEST_CREDS.accountId

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            container.settingsStore.setProviderCategories(acc, false)
            // Action Movie 3 is the most popular, then 7, then 1; the rest have no score.
            container.database.movieGenreDao().upsertAll(listOf(
                MovieGenreEntity(acc, 5003L, "|ACTION|", 1L, tmdbId = 303, popularity = 90.0),
                MovieGenreEntity(acc, 5007L, "|ACTION|", 1L, tmdbId = 307, popularity = 50.0),
                MovieGenreEntity(acc, 5001L, "|ACTION|", 1L, tmdbId = 301, popularity = 10.0),
            ))
            container.database.seriesTmdbDao().upsertAll(listOf(
                SeriesTmdbEntity(acc, 7002L, 702, 80.0, 1L),
                SeriesTmdbEntity(acc, 7003L, 703, 20.0, 1L),
            ))
        }
    }

    @After fun tearDown() = container.database.close()

    @Test fun popularIsTheDefaultSort_mostPopularFirst() = runBlocking {
        val repo = container.catalogRepository
        assertEquals(SortOrder.POPULAR, repo.catalogRules(ContentType.MOVIE).first().sortOrder)
        assertEquals(SortOrder.PROVIDER, repo.catalogRules(ContentType.LIVE).first().sortOrder)

        val action = repo.movies(Genre.ACTION.categoryId(ContentType.MOVIE)).first().map { it.id }
        assertEquals(listOf(5003L, 5007L, 5001L), action.take(3))
        assertEquals(12, action.size)

        val drama = repo.series(Genre.DRAMA.categoryId(ContentType.SERIES)).first().map { it.id }
        assertEquals(listOf(7002L, 7003L, 7001L), drama)

        // The provider's categories too.
        repo.setUseProviderCategories(true)
        assertEquals(listOf(5003L, 5007L, 5001L), repo.movies("10").first().map { it.id }.take(3))

        // Another sort sticks, provider order included.
        repo.setSortOrder(ContentType.MOVIE, SortOrder.PROVIDER)
        assertEquals(SortOrder.PROVIDER, repo.catalogRules(ContentType.MOVIE).first().sortOrder)
        assertEquals(5001L, repo.movies("10").first().first().id)
    }

    @Test fun monthOldScoresAreRefreshed_andTheSortFollows() = runBlocking {
        val asked = mutableListOf<Pair<ContentType, Long>>()
        val tmdb = dev.jbos.data.repo.MovieGenreRepository(
            container.database, container.accountRepository, container.catalogRepository,
            lookup = { _, _ -> emptyList() },
            pause = {},
            popularityLookup = { type, id ->
                asked += type to id
                when (id) {
                    307L -> 500.0 // Action Movie 7 is suddenly popular
                    301L -> null // TMDB dropped it
                    else -> 1.0
                }
            },
        )
        // Every score above was checked long ago.
        assertEquals(5, tmdb.refreshPopularity())
        assertEquals(setOf(ContentType.MOVIE to 303L, ContentType.MOVIE to 307L, ContentType.MOVIE to 301L, ContentType.SERIES to 702L, ContentType.SERIES to 703L), asked.toSet())
        val action = container.catalogRepository.movies(Genre.ACTION.categoryId(ContentType.MOVIE)).first().map { it.id }
        assertEquals(listOf(5007L, 5003L), action.take(2))
        // No score any more: with the films that never had one, in provider order.
        assertEquals(5001L, action[2])
        // Fresh scores aren't asked about again this month.
        assertEquals(0, tmdb.refreshPopularity())
    }

    @Test fun trending_showsWhatTheProviderHas_inTrendingOrder() = runBlocking {
        val repo = container.catalogRepository
        assertTrue(repo.categories(ContentType.MOVIE).first().none { it.id == Category.TRENDING_ID })

        // 999 isn't on this provider.
        container.settingsStore.setTrending(ContentType.MOVIE, listOf(999, 307, 301), System.currentTimeMillis())
        container.settingsStore.setTrending(ContentType.SERIES, listOf(703, 702), System.currentTimeMillis())
        assertEquals(listOf("★ Favourites", "Trending", "Recently added"), repo.categories(ContentType.MOVIE).first().map { it.name }.take(3))
        assertEquals(listOf("Action Movie 7 (2017)", "Action Movie 1 (2011)"), repo.movies(Category.TRENDING_ID).first().map { it.name })
        assertEquals(listOf(7003L, 7002L), repo.series(Category.TRENDING_ID).first().map { it.id })

        // With the provider's categories too.
        repo.setUseProviderCategories(true)
        assertTrue(repo.categories(ContentType.SERIES).first().any { it.id == Category.TRENDING_ID })
    }

    @Test fun showsAreLookedUp_andTrendingIsFetchedDaily() = runBlocking {
        val sent = mutableListOf<Pair<String, Int?>>()
        var trendingCalls = 0
        val tmdb = dev.jbos.data.repo.MovieGenreRepository(
            container.database, container.accountRepository, container.catalogRepository,
            lookup = { _, _ -> emptyList() },
            pause = {},
            showLookup = { title, year ->
                sent += title to year
                if (title == "Drama Series 1") listOf(TmdbMovie(9001, "Drama Series 1", null, 2021, emptyList(), 33.0)) else emptyList()
            },
            trendingLookup = { type -> trendingCalls++; if (type == ContentType.MOVIE) listOf(301L) else listOf(9001L) },
            settings = container.settingsStore,
        )
        // The two shows set up above were already looked up; only the first is new.
        assertEquals(1, tmdb.fetchShows())
        assertEquals(listOf("Drama Series 1" to 2021), sent)
        assertEquals(9001L, container.catalogRepository.showTmdbId(7001L))
        assertEquals(listOf(7001L), container.catalogRepository.seriesWithTmdbId(9001L).map { it.id })

        assertTrue(tmdb.refreshTrending())
        assertEquals(2, trendingCalls)
        assertEquals(listOf(9001L), container.settingsStore.trending(ContentType.SERIES).first())
        // Not again the same day.
        assertEquals(false, tmdb.refreshTrending())
        assertEquals(2, trendingCalls)
    }
}
