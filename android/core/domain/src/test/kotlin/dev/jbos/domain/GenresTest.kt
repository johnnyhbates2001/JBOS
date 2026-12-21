package dev.jbos.domain

import dev.jbos.domain.rules.AdultContent
import dev.jbos.domain.rules.Genre
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** TODO 43: genre categories from provider names and genre strings found in a real catalog. */
class GenresTest {
    private fun movie(category: String?, genre: String? = null) = Genre.of(ContentType.MOVIE, category, genre)
    private fun live(category: String?, name: String?) = Genre.of(ContentType.LIVE, category, name = name)

    @Test fun moviesAndSeriesFromCategoryNamesAndGenreStrings() {
        assertEquals(setOf(Genre.ACTION), movie("EN - ACTION"))
        assertEquals(setOf(Genre.KIDS), movie("ENGLISH KIDS"))
        assertEquals(setOf(Genre.DOCUMENTARY), movie("NETFLIX DOCU-SERIES"))
        assertEquals(setOf(Genre.COMEDY, Genre.STAGE), movie("NETFLIX STAND-UP COMEDY"))
        assertEquals(setOf(Genre.ANIMATION, Genre.COMEDY, Genre.SCIFI, Genre.ACTION), movie("HBO MAX (ADULT SWIM)", "Animation / Comedy / Sci-Fi & Fantasy / Action & Adventure"))
        // Translations.
        assertEquals(setOf(Genre.ANIMATION, Genre.COMEDY, Genre.CRIME), movie(null, "Animation, Komödie, Krimi"))
        // Sources and countries name no genre; whole words only.
        assertTrue(movie("NETFLIX MOVIES").isEmpty())
        assertTrue(movie("WARNER BROS").isEmpty())
    }

    @Test fun concertsAndStandUpHaveGenresOfTheirOwn() {
        listOf("EN - CONCERTS", "NORDIC MUSIC", "NETFLIX MUSIC", "FR - MUSIQUE", "EN - MUSICAL")
            .forEach { assertTrue(Genre.MUSIC in movie(it), it) }
        listOf("NETFLIX STAND-UP COMEDY", "DISNEY+ STAND-UP COMEDY", "GR - GREEK THEATER", "QC - SPECTACLES")
            .forEach { assertTrue(Genre.STAGE in movie(it), it) }
        // Plain comedy isn't stand-up; the category decides for these kinds, not TMDB.
        assertEquals(setOf(Genre.COMEDY), movie("EN - COMEDY"))
        assertTrue(Genre.MUSIC.byCategory && Genre.STAGE.byCategory && !Genre.COMEDY.byCategory)
    }

    @Test fun adultCategoriesAreSpotted_adultSwimIsNot() {
        listOf("FOR ADULTS", "XXX MOVIES", "Adult 18+", "EROTIC", "+18 CHANNELS")
            .forEach { assertTrue(AdultContent.isAdultCategory(it), it) }
        listOf("NETFLIX ADULT-SWIM", "DISNEY+ ADULT SWIM", "HBO MAX (ADULT SWIM)", "EN - DOCUMENTARIES", "UK| 4K SPORTS", "EN - ACTION")
            .forEach { assertTrue(!AdultContent.isAdultCategory(it), it) }
    }

    @Test fun liveChannelsByNameThenCategory() {
        assertEquals(setOf(Genre.LIVE_SPORT), live("UK| GENERAL ᴴᴰ", "UK: Sky Sports Main Event"))
        assertEquals(setOf(Genre.LIVE_ENTERTAINMENT), live("UK| GENERAL ᴴᴰ", "UK: BBC One"))
        assertEquals(setOf(Genre.LIVE_NEWS), live("UK| NEWS", "UK: GB Now"))
        assertEquals(setOf(Genre.LIVE_MOVIES), live("UK| SKY CINEMA ᴴᴰ/ᴿᴬᵂ", "UK: Sky Premiere"))
        assertEquals(setOf(Genre.LIVE_KIDS), live("UK| KIDS", "UK: CBeebies"))
        assertTrue(live("UK| 24/7", "24/7 Friends").isEmpty())
    }

    @Test fun tmdbGenres() {
        assertEquals(setOf(Genre.SCIFI, Genre.ACTION), Genre.fromTmdb(listOf(878, 12, 36)))
        val stored = Genre.encode(setOf(Genre.COMEDY, Genre.CRIME))
        assertEquals(setOf(Genre.COMEDY, Genre.CRIME), Genre.decode(stored))
        assertTrue("|COMEDY|" in stored)
        assertEquals("", Genre.encode(emptySet()))
        assertTrue(Genre.decode("").isEmpty())
    }

    @Test fun categoryIdsRoundTrip() {
        val id = Genre.COMEDY.categoryId(ContentType.SERIES)
        assertEquals(ContentType.SERIES to Genre.COMEDY, Genre.fromCategoryId(id))
        assertTrue(Category(id, ContentType.SERIES, "Comedy").isVirtual)
        assertNull(Genre.fromCategoryId("10"))
        assertTrue(Genre.isRecent(Genre.recentId(ContentType.MOVIE)))
        assertEquals(14, Genre.forType(ContentType.SERIES).size)
        assertEquals(9, Genre.forType(ContentType.LIVE).size)
    }
}
