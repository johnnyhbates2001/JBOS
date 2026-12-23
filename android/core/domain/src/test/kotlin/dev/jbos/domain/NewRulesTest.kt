package dev.jbos.domain

import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.domain.rules.CategoryFormats
import dev.jbos.domain.rules.SeparatorRows
import dev.jbos.domain.rules.applyItemRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Format copies, heading rows, pinning, TV guide and series helpers. Names follow real catalogs. */
class NewRulesTest {

    private fun cat(id: String, name: String) = Category(id, ContentType.LIVE, name)
    private fun channel(id: Long, name: String) =
        Channel(id, null, name, null, "1", null, null, false, id.toInt())

    @Test
    fun `format tags are detected in plain and superscript form`() {
        assertEquals(setOf(CategoryFormat.HEVC), CategoryFormats.of("UK| GENERAL ʰᵉᵛᶜ"))
        assertEquals(setOf(CategoryFormat.HEVC), CategoryFormats.of("UK| NEWS HEVC"))
        assertEquals(setOf(CategoryFormat.SD), CategoryFormats.of("UK| SPORT SD ⱽᴵᴾ"))
        assertEquals(setOf(CategoryFormat.SD), CategoryFormats.of("UK| TNT SPORT SD ⱽᴵᴾ"))
        assertEquals(emptySet<CategoryFormat>(), CategoryFormats.of("UK| SPORT ᴴᴰ/ᴿᴬᵂ"))
        assertEquals(emptySet<CategoryFormat>(), CategoryFormats.of("UK| SDN CHANNELS")) // whole word only
        assertEquals(emptySet<CategoryFormat>(), CategoryFormats.of("UK| ESPN+ PPV"))
    }

    @Test
    fun `hidden formats hide those copies only`() {
        val cats = listOf(
            cat("1", "UK| GENERAL ᴴᴰ/ᴿᴬᵂ"), cat("2", "UK| GENERAL ʰᵉᵛᶜ"),
            cat("3", "UK| SPORT ᴴᴰ"), cat("4", "UK| SPORT SD"), cat("5", "UK| SPORT ʰᵉᵛᶜ"),
        )
        val noHevc = CatalogRules(hiddenFormats = setOf(CategoryFormat.HEVC))
        assertEquals(listOf("1", "3", "4"), CategoryFilter.apply(cats, noHevc).map { it.id })
        val neither = CatalogRules(hiddenFormats = setOf(CategoryFormat.HEVC, CategoryFormat.SD))
        assertEquals(listOf("1", "3"), CategoryFilter.apply(cats, neither).map { it.id })
    }

    @Test
    fun `pinned categories come first in pin order`() {
        val cats = listOf(cat("1", "A"), cat("2", "B"), cat("3", "C"), cat("4", "D"))
        val rules = CatalogRules(pinnedCategoryIds = listOf("4", "2", "gone"))
        assertEquals(listOf("4", "2", "1", "3"), CategoryFilter.apply(cats, rules).map { it.id })
        // A pinned category that is hidden stays hidden.
        val hidden = rules.copy(hiddenCategoryIds = setOf("4"))
        assertEquals(listOf("2", "1", "3"), CategoryFilter.apply(cats, hidden).map { it.id })
    }

    @Test
    fun `heading rows are recognised and hidden`() {
        assertTrue(SeparatorRows.isSeparator("####### NEWS #######"))
        assertTrue(SeparatorRows.isSeparator("### UK GENERAL HEVC/4K ###"))
        assertTrue(SeparatorRows.isSeparator("===== SPORTS ====="))
        assertFalse(SeparatorRows.isSeparator("UK: BBC ONE HD"))
        assertFalse(SeparatorRows.isSeparator("4K: SKY SPORTS F1 ᵁᴴᴰ"))
        assertFalse(SeparatorRows.isSeparator("#1 Hits"))

        val items = listOf(channel(1, "####### NEWS #######"), channel(2, "UK: BBC NEWS"), channel(3, "UK: SKY NEWS"))
        assertEquals(listOf(2L, 3L), applyItemRules(items, CatalogRules()).map { it.id })
        assertEquals(3, applyItemRules(items, CatalogRules(hideSeparators = false)).size)
    }

    @Test
    fun `now and next come from the programme list`() {
        val p1 = EpgProgramme("bbc1", 1_000, 2_000, "News", null)
        val p2 = EpgProgramme("bbc1", 2_000, 3_000, "Weather", null)
        val p3 = EpgProgramme("bbc1", 3_000, 4_000, "Film", null)
        assertEquals(NowNext(p1, p2), NowNext.from(listOf(p3, p2, p1), 1_500))
        assertEquals(NowNext(p2, p3), NowNext.from(listOf(p1, p2, p3), 2_000))
        // A gap in the schedule: nothing now, next is the upcoming one.
        assertEquals(NowNext(null, p3), NowNext.from(listOf(p1, p3), 2_500))
        assertEquals(0.5f, p1.progressAt(1_500))
    }

    @Test
    fun `next episode continues into the next season`() {
        val series = Series(1, "Show", null, null, null, null, null, null, null, 0)
        fun ep(id: Long, season: Int, number: Int) = Episode(id, 1, season, number, "E$number", "mkv", null, null, null)
        val details = SeriesDetails(
            series, null, null, null, null, null,
            seasons = listOf(Season(1, "Season 1", null), Season(2, "Season 2", null)),
            episodes = listOf(ep(12, 1, 2), ep(11, 1, 1), ep(21, 2, 1)),
        )
        assertEquals(12L, details.nextAfter(ep(11, 1, 1))?.id)
        assertEquals(21L, details.nextAfter(ep(12, 1, 2))?.id)
        assertNull(details.nextAfter(ep(21, 2, 1)))
        assertEquals("S2 E1", ep(21, 2, 1).code)
    }

    @Test
    fun `a series starts at season 1, not the specials`() {
        val series = Series(1, "Show", null, null, null, null, null, null, null, 0)
        fun ep(id: Long, season: Int, number: Int) = Episode(id, 1, season, number, "E$number", "mkv", null, null, null)
        val withSpecials = SeriesDetails(
            series, null, null, null, null, null,
            seasons = listOf(Season(0, "Specials", null), Season(1, "Season 1", null)),
            episodes = listOf(ep(1, 0, 1), ep(12, 1, 2), ep(11, 1, 1)),
        )
        assertEquals(1, withSpecials.firstSeason)
        assertEquals(11L, withSpecials.firstEpisode?.id)
        // Only specials: those, then.
        val onlySpecials = withSpecials.copy(seasons = listOf(Season(0, "Specials", null)), episodes = listOf(ep(1, 0, 1)))
        assertEquals(0, onlySpecials.firstSeason)
        assertEquals(1L, onlySpecials.firstEpisode?.id)
    }
}
