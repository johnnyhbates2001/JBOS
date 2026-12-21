package dev.jbos.domain

import dev.jbos.domain.rules.ListedEpisode
import dev.jbos.domain.rules.MissingEpisodes
import dev.jbos.domain.rules.SeasonGap
import dev.jbos.domain.rules.TitleDedupe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** TODO 49: seasons with aired episodes the provider lacks. */
class MissingEpisodesTest {
    private fun ep(season: Int, number: Int?) = Episode(season * 100L + (number ?: 0), 1, season, number, "E$number", null, null, null, null)
    private fun listed(season: Int, range: IntRange, aired: String = "2020-01-01") = range.map { ListedEpisode(season, it, "Title $it", aired) }

    @Test fun anIncompleteSeasonListsWhatIsMissing() {
        val have = (1..5).map { ep(4, it) } + (1..10).map { ep(3, it) }
        val gaps = MissingEpisodes.gaps(have, listed(3, 1..10) + listed(4, 1..10), today = "2026-12-20")
        assertEquals(setOf(4), gaps.keys)
        val gap = gaps.getValue(4)
        assertEquals(5, gap.have)
        assertEquals(10, gap.aired)
        assertEquals("E6–E10", gap.missingLabel)
    }

    @Test fun ignoresUnairedSpecialsAndSeasonsItCannotMatch() {
        // Episodes 9 and 10 air next year: not missing yet.
        val have = (1..8).map { ep(1, it) }
        val list = listed(1, 1..8) + listed(1, 9..10, aired = "2027-03-01") + listed(0, 1..3)
        assertTrue(MissingEpisodes.gaps(have, list, "2026-12-20").isEmpty())
        // Numbers past the list's end: probably the wrong show or absolute numbering.
        assertTrue(MissingEpisodes.gaps(listOf(ep(1, 1), ep(1, 40)), listed(1, 1..10), "2026-12-20").isEmpty())
        // A season the outside list doesn't have.
        assertTrue(MissingEpisodes.gaps(listOf(ep(7, 1)), listed(1, 1..10), "2026-12-20").isEmpty())
    }

    @Test fun unnumberedEpisodesCompareByCount() {
        val have = (1..3).map { ep(2, null) }
        assertEquals("E4, E5", MissingEpisodes.gaps(have, listed(2, 1..5), "2026-12-20").getValue(2).missingLabel)
    }

    @Test fun labelsAndTitles() {
        assertEquals("E2, E5–E7, E9, E10", SeasonGap.ranges(listOf(2, 5, 6, 7, 9, 10)))
        assertEquals("Rick and Morty", TitleDedupe.plainTitle("EN - Rick and Morty (2013) (US)"))
        assertEquals("Practical Magic", TitleDedupe.plainTitle("4K-D+ - Practical Magic (1998)"))
        assertEquals("Dasher", TitleDedupe.plainTitle("D+ - Dasher (2026)"))
        assertEquals("Rick and Morty: The Anime", TitleDedupe.plainTitle("MAX - Rick and Morty: The Anime (2024) (US)"))
        // List positions, codecs and quality aren't part of the title.
        assertEquals("Laapataa Ladies", TitleDedupe.plainTitle("EN-TOP - 250. Laapataa Ladies (2024)"))
        assertEquals("Paris, Texas", TitleDedupe.plainTitle("EN-TOP - 249. Paris, Texas (1984)"))
        assertEquals("Spiderhead", TitleDedupe.plainTitle("NF - Spiderhead  (2022) HEVC"))
        assertEquals("Dune", TitleDedupe.plainTitle("EN - Dune (2021) x265 10bit 4K"))
        assertEquals("Blade Runner 2049", TitleDedupe.plainTitle("EN - Blade Runner 2049 (2017)"))
        assertEquals("1917", TitleDedupe.plainTitle("EN - 1917 (2019)"))
        // So copies group together, labelled by what differs.
        assertEquals(TitleDedupe.key("EN - Spiderhead (2022)"), TitleDedupe.key("NF - Spiderhead  (2022) HEVC"))
        assertEquals(TitleDedupe.key("EN - Laapataa Ladies (2024)"), TitleDedupe.key("EN-TOP - 250. Laapataa Ladies (2024)"))
        assertEquals("NF · HEVC", TitleDedupe.versionLabel("NF - Spiderhead  (2022) HEVC"))
    }
}
