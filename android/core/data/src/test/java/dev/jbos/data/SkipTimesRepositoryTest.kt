package dev.jbos.data

import dev.jbos.data.repo.SkipTimesRepository
import dev.jbos.domain.rules.EpisodeTimes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Skip times: one IMDb lookup a show, one IntroDB lookup an episode, only titles and numbers sent. */
class SkipTimesRepositoryTest {
    private val showLookups = mutableListOf<Pair<String, Int?>>()
    private val episodeLookups = mutableListOf<Triple<String, Int, Int>>()
    private val repo = SkipTimesRepository(
        findImdbId = { title, year -> showLookups += title to year; if (title == "Made Up Show") "tt0000001" else null },
        segments = { imdb, season, episode ->
            episodeLookups += Triple(imdb, season, episode)
            if (season == 1) EpisodeTimes(introStartMs = 1_000, introEndMs = 30_000) else null
        },
    )

    @Test fun looksUpTheShowOnce_andEachEpisodeOnce() = runBlocking {
        assertEquals(30_000L, repo.times("EN - Made Up Show (2019)", null, 1, 1)?.introEndMs)
        assertEquals(30_000L, repo.times("EN - Made Up Show (2019)", null, 1, 1)?.introEndMs)
        assertNull(repo.times("EN - Made Up Show (2019)", null, 2, 1))
        assertNull(repo.times("EN - Made Up Show (2019)", null, 2, 1))
        assertEquals(listOf("Made Up Show" to 2019), showLookups)
        assertEquals(listOf(Triple("tt0000001", 1, 1), Triple("tt0000001", 2, 1)), episodeLookups)
    }

    @Test fun unknownShow_orNoEpisodeNumber_isNull() = runBlocking {
        assertNull(repo.times("Another Show", 2020, 1, 1))
        assertNull(repo.times("Made Up Show", 2019, 1, 0))
        assertEquals(listOf("Another Show" to 2020), showLookups)
        assertEquals(emptyList<Triple<String, Int, Int>>(), episodeLookups)
    }
}
