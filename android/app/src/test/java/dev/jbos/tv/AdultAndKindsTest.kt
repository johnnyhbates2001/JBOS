package dev.jbos.tv

import dev.jbos.data.db.CategoryEntity
import dev.jbos.data.db.LiveStreamEntity
import dev.jbos.data.db.MovieGenreEntity
import dev.jbos.data.db.VodStreamEntity
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Genre
import dev.jbos.tv.di.AppContainer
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

/** Adult categories never show; concerts and stand-up have genres of their own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdultAndKindsTest {
    private lateinit var container: AppContainer
    private val acc = TEST_CREDS.accountId

    @Before fun setUp() {
        container = seededContainer()
        runBlocking {
            val db = container.database
            db.categoryDao().upsertAll(listOf(
                CategoryEntity(acc, "MOVIE", "40", "FOR ADULTS", null, 7, 1),
                CategoryEntity(acc, "LIVE", "41", "FOR ADULTS", null, 8, 1),
                CategoryEntity(acc, "MOVIE", "42", "EN - CONCERTS", null, 9, 1),
                CategoryEntity(acc, "MOVIE", "43", "NETFLIX STAND-UP COMEDY", null, 10, 1),
            ))
            fun vod(id: Long, name: String, cat: String) =
                VodStreamEntity(acc, id, name, name.lowercase(), null, cat, null, 1_800_000_000L + id, null, "mp4", id.toInt(), 1)
            db.vodStreamDao().upsertAll(listOf(
                vod(8001, "XXX - Grownup Test", "40"),
                vod(8002, "EN - Big Band: Live at the Hall (2024)", "42"),
                vod(8003, "NF - A Comic: Live from Town (2022)", "43"),
            ))
            db.liveStreamDao().upsertAll(listOf(
                LiveStreamEntity(acc, 8101, 900, "Grownup Channel", "grownup channel", null, "41", null, null, false, 900, 1),
            ))
            // TMDB calls the concert a documentary: its category still puts it in Music & Concerts.
            db.movieGenreDao().upsertAll(listOf(MovieGenreEntity(acc, 8002, Genre.encode(setOf(Genre.DOCUMENTARY)), 0L)))
            // Even when the user's own settings would show them.
            listOf("40", "42", "43").forEach { container.catalogRepository.setCategoryHidden(ContentType.MOVIE, it, false) }
            container.catalogRepository.setCategoryHidden(ContentType.LIVE, "41", false)
            container.settingsStore.setProviderCategories(acc, false)
        }
    }

    @After fun tearDown() = container.database.close()

    @Test fun adultCategoriesNeverShow() = runBlocking {
        val repo = container.catalogRepository
        for (type in listOf(ContentType.MOVIE, ContentType.LIVE)) {
            assertTrue(repo.providerCategories(type).first().none { it.rawName == "FOR ADULTS" })
            // Not even listed in the category manager, to be shown again.
            assertTrue(repo.allCategories(type).first().none { it.rawName == "FOR ADULTS" })
        }
        assertTrue(repo.movies(Genre.recentId(ContentType.MOVIE)).first().none { it.id == 8001L })
        val found = repo.search("grownup")
        assertTrue(found.movies.isEmpty() && found.channels.isEmpty())
        container.settingsStore.setProviderCategories(acc, true)
        assertTrue(repo.categories(ContentType.MOVIE).first().none { it.rawName == "FOR ADULTS" })
        assertTrue(repo.categories(ContentType.LIVE).first().none { it.rawName == "FOR ADULTS" })
    }

    @Test fun concertsAndStandUp_haveTheirOwnGenres() = runBlocking {
        val repo = container.catalogRepository
        val names = repo.categories(ContentType.MOVIE).first().map { it.name }
        assertTrue(names.toString(), "Music & Concerts" in names && "Stand-up & Stage" in names)
        assertEquals(listOf(8002L), repo.movies(Genre.MUSIC.categoryId(ContentType.MOVIE)).first().map { it.id })
        assertEquals(listOf(8003L), repo.movies(Genre.STAGE.categoryId(ContentType.MOVIE)).first().map { it.id })
    }
}
