package dev.jbos.domain

import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.NameCleaner
import dev.jbos.domain.rules.Quality
import dev.jbos.domain.rules.QualityDedupe
import dev.jbos.domain.rules.RenameRule
import dev.jbos.domain.rules.SortOrder
import dev.jbos.domain.rules.Sorting
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.applyItemRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CatalogRulesTest {

    private fun movie(id: Long, name: String, added: Long? = null, rating: Double? = null, year: Int? = null) =
        Movie(id, name, null, "1", rating, added, year, "mp4", providerOrder = id.toInt())

    private fun cat(id: String, name: String) = Category(id, ContentType.LIVE, name)

    @Test
    fun `rename rules strip country prefixes and tidy separators`() {
        val rules = listOf(RenameRule("""^(UK|US)\s*[|:]\s*"""), RenameRule("""\bVIP\b"""))
        assertEquals("News", NameCleaner.clean("UK | News", rules))
        assertEquals("Sport HD", NameCleaner.clean("US: Sport HD VIP", rules))
        assertEquals("Movies", NameCleaner.clean("  Movies  - ", emptyList()))
    }

    @Test
    fun `rename supports group references`() {
        val rules = listOf(RenameRule("""^(\w+) \| (.+)$""", "$2 ($1)"))
        assertEquals("News (UK)", NameCleaner.clean("UK | News", rules))
    }

    @Test
    fun `invalid regex rules are skipped, never crash`() {
        val bad = RenameRule("([unclosed")
        assertFalse(bad.isValid)
        assertEquals("UK | News", NameCleaner.clean("UK | News", listOf(bad)))
    }

    @Test
    fun `a rule that would blank the name keeps the original`() {
        assertEquals("News", NameCleaner.clean("News", listOf(RenameRule(".*"))))
    }

    @Test
    fun `category filter hides by id and pattern and renames`() {
        val cats = listOf(cat("1", "UK | News"), cat("2", "XXX | Adult"), cat("3", "UK | Sport"), cat("4", "DE | Nachrichten"))
        val rules = CatalogRules(
            renameRules = listOf(RenameRule("""^UK\s*\|\s*""")),
            hiddenCategoryIds = setOf("3"),
            hiddenCategoryPatterns = listOf("""^XXX\b""", "[bad("),
        )
        val result = CategoryFilter.apply(cats, rules)
        assertEquals(listOf("1", "4"), result.map { it.id })
        assertEquals(listOf("News", "DE | Nachrichten"), result.map { it.name })
        assertEquals("UK | News", result[0].rawName)
    }

    @Test
    fun `detects quality tags as whole words`() {
        assertEquals(Quality.FHD, QualityDedupe.detectQuality("BBC One FHD"))
        assertEquals(Quality.HD, QualityDedupe.detectQuality("BBC One HD"))
        assertEquals(Quality.UHD, QualityDedupe.detectQuality("Nature [4K]"))
        assertEquals(Quality.SD, QualityDedupe.detectQuality("BBC One (SD)"))
        assertEquals(Quality.FHD, QualityDedupe.detectQuality("Film 1080p"))
        assertNull(QualityDedupe.detectQuality("HDTV Channel")) // HD inside a word is not a tag
        assertNull(QualityDedupe.detectQuality("BBC One"))
    }

    @Test
    fun `dedupe keeps preferred quality at first group position`() {
        val items = listOf(
            movie(1, "BBC One SD"), movie(2, "ITV HD"), movie(3, "BBC One FHD"),
            movie(4, "BBC One HD"), movie(5, "Channel 4"), movie(6, "ITV (SD)"),
        )
        val result = QualityDedupe.dedupe(items, listOf(Quality.FHD, Quality.HD, Quality.UHD, Quality.SD))
        assertEquals(listOf(3L, 2L, 5L), result.map { it.id })

        val sdFirst = QualityDedupe.dedupe(items, listOf(Quality.SD))
        assertEquals(listOf(1L, 6L, 5L), sdFirst.map { it.id })
    }

    @Test
    fun `sorting orders with unknown values last`() {
        val items = listOf(
            movie(1, "The Zebra", added = 100, rating = 5.0, year = 2001),
            movie(2, "apple", added = null, rating = 9.0, year = null),
            movie(3, "Mango", added = 300, rating = null, year = 2020),
        )
        assertEquals(listOf(2L, 3L, 1L), Sorting.sort(items, SortOrder.NAME).map { it.id }) // "The" ignored
        assertEquals(listOf(3L, 1L, 2L), Sorting.sort(items, SortOrder.ADDED_NEWEST).map { it.id })
        assertEquals(listOf(2L, 1L, 3L), Sorting.sort(items, SortOrder.RATING).map { it.id })
        assertEquals(listOf(3L, 1L, 2L), Sorting.sort(items, SortOrder.YEAR_NEWEST).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), Sorting.sort(items.reversed(), SortOrder.PROVIDER).map { it.id })
    }

    @Test
    fun `default rules leave items untouched`() {
        val items = listOf(movie(1, "B HD"), movie(2, "B SD"))
        assertEquals(items, applyItemRules(items, CatalogRules.Default))
    }

    @Test
    fun `title helpers`() {
        assertEquals(2019, TitleNormalizer.extractYear("Example Movie (2019)"))
        assertEquals(2021, TitleNormalizer.extractYear("Blade Runner 2049 [2021]"))
        assertNull(TitleNormalizer.extractYear("No Year Here"))
        assertEquals("amelie 2001", TitleNormalizer.normalize("Amélie (2001)"))
    }
}
