package dev.jbos.domain

import dev.jbos.domain.rules.EpisodeCount
import dev.jbos.domain.rules.NewEpisodes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NewEpisodesTest {
    @Test
    fun checksOnlyWhenTheProviderSaysSomethingChanged() {
        assertTrue(NewEpisodes.needsCheck(null, 100))
        assertFalse(NewEpisodes.needsCheck(EpisodeCount(10, 10, 100), 100))
        assertTrue(NewEpisodes.needsCheck(EpisodeCount(10, 10, 100), 200))
        assertTrue(NewEpisodes.needsCheck(EpisodeCount(10, 10, null), null)) // no date: always look
    }

    @Test
    fun firstCheckIsABaseline_laterGrowthIsNew_openingClearsIt() {
        val base = NewEpisodes.afterCheck(null, 10, 100)
        assertFalse(base.hasNew)
        val grown = NewEpisodes.afterCheck(base, 12, 200)
        assertTrue(grown.hasNew)
        assertEquals(EpisodeCount(10, 12, 200), grown)
        assertFalse(NewEpisodes.afterOpen(12, 200).hasNew)
        // Episodes taken away aren't news, and don't hide later additions.
        val shrunk = NewEpisodes.afterCheck(base, 8, 300)
        assertFalse(shrunk.hasNew)
        assertTrue(NewEpisodes.afterCheck(shrunk, 9, 400).hasNew)
    }
}
