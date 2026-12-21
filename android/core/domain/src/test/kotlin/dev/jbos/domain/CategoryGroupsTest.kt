package dev.jbos.domain

import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.CategoryGroups
import dev.jbos.domain.rules.NameCleaner
import dev.jbos.domain.rules.isGroupHidden
import dev.jbos.domain.rules.showingOnly
import dev.jbos.domain.rules.withGroupToggled
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Name formats below follow real provider catalogs: tags like "UK|", "UK:", "EN -". */
class CategoryGroupsTest {

    private fun cat(id: String, name: String) = Category(id, ContentType.LIVE, name)
    private fun strip(name: String) = NameCleaner.clean(name, listOf(CatalogRules.COUNTRY_PREFIX))

    @Test
    fun `groups come from the tag before the bar`() {
        assertEquals("UK", CategoryGroups.groupOf("UK| NEWS ᴴᴰ/ᴿᴬᵂ"))
        assertEquals("4K", CategoryGroups.groupOf("4K| RELAX ᵁᴴᴰ ³⁸⁴⁰ᴾ ☼"))
        assertEquals("EXYU", CategoryGroups.groupOf("EXYU| SPORT"))
        assertEquals("UK", CategoryGroups.groupOf("uk | News"))
        assertNull(CategoryGroups.groupOf("FOR ADULTS"))
        assertNull(CategoryGroups.groupOf("TOP MOVIES BLURAY (MULTI-SUBS)"))
        // Too long to be a tag.
        assertNull(CategoryGroups.groupOf("SPORTS EVENTS | Tonight"))
    }

    @Test
    fun `hiding a group hides its categories, including ones added later`() {
        val rules = CatalogRules(hiddenGroups = setOf("AR"))
        val cats = listOf(cat("1", "UK| NEWS"), cat("2", "AR| NEWS"), cat("3", "AR| SPORT"), cat("4", "FAMILY FAVOURITES"))
        assertEquals(listOf("1", "4"), CategoryFilter.apply(cats, rules).map { it.id })
    }

    @Test
    fun `adult categories are always hidden`() {
        val cats = listOf(cat("1", "UK| NEWS"), cat("2", "FOR ADULTS"), cat("3", "NETFLIX ADULT-SWIM"))
        assertEquals(listOf("1", "3"), CategoryFilter.apply(cats, CatalogRules()).map { it.id })
    }

    @Test
    fun `hidden ids and hidden groups combine`() {
        val rules = CatalogRules(hiddenGroups = setOf("AR"), hiddenCategoryIds = setOf("4"))
        val cats = listOf(cat("1", "UK| NEWS"), cat("2", "AR| NEWS"), cat("4", "FAMILY FAVOURITES"))
        assertEquals(listOf("1"), CategoryFilter.apply(cats, rules).map { it.id })
    }

    @Test
    fun `country prefix rule handles category, channel and movie formats`() {
        assertEquals("NEWS ᴴᴰ/ᴿᴬᵂ", strip("UK| NEWS ᴴᴰ/ᴿᴬᵂ"))
        assertEquals("BBC ONE ᴴᴰ", strip("UK: BBC ONE ᴴᴰ"))
        assertEquals("BANGLA FAMILY CINEMA HD", strip("IN-BG: BANGLA FAMILY CINEMA HD"))
        assertEquals("The Hangover Part II (2011)", strip("EN - The Hangover Part II (2011)"))
        assertEquals("Spy Kids: Armageddon (2023)", strip("AR-SUBS - Spy Kids: Armageddon (2023)"))
        // Only the first tag goes.
        assertEquals("Pardadari - Abida Parveen", strip("PK - Pardadari - Abida Parveen"))
    }

    @Test
    fun `country prefix rule leaves ordinary names alone`() {
        assertEquals("Star Wars: A New Hope (1977)", strip("Star Wars: A New Hope (1977)"))
        assertEquals("FOR ADULTS", strip("FOR ADULTS"))
        assertEquals("NO EVENT STREAMING - | SE: PPV 9", strip("- NO EVENT STREAMING - | SE: PPV 9"))
        assertEquals("AU (STAN 43) | Goal Rush", strip("AU (STAN 43) | Goal Rush"))
        // A tag with nothing after it is kept (the usual tidy-up only drops the trailing colon).
        assertEquals("UK", strip("UK:"))
    }

    @Test
    fun `virtual categories are recognised`() {
        assertEquals(true, cat(Category.FAVORITES_ID, "Favourites").isVirtual)
        assertEquals(false, cat("123", "UK| NEWS").isVirtual)
    }

    @Test
    fun `movie categories group by the tag before a dash`() {
        assertEquals("EN", CategoryGroups.groupOf("EN - ACTION"))
        assertEquals("PT/BR", CategoryGroups.groupOf("PT/BR - NETFLIX"))
        assertEquals("DE", CategoryGroups.groupOf("DE -  BUD SPENCER & TERENCE HILL"))
        assertEquals("GR", CategoryGroups.groupOf("GR - ΚΙΝΗΜΑΤΟΓΡΑΦΟΣ"))
        assertNull(CategoryGroups.groupOf("NETFLIX MOVIES DOLBY AUDIO"))
        assertNull(CategoryGroups.groupOf("DISNEY+ KIDS MOVIES"))
        assertNull(CategoryGroups.groupOf("Top - Ten")) // mixed case: a title, not a tag
        assertNull(CategoryGroups.groupOf("EN-ACTION")) // needs the spaces around the dash
    }

    @Test
    fun `untagged categories in one language still get a group`() {
        assertEquals("AR", CategoryGroups.groupOf("أفلام عربية حديثه"))
        assertEquals("NORDIC", CategoryGroups.groupOf("SVENSKA BARN"))
        assertEquals("NORDIC", CategoryGroups.groupOf("VIAPLAY ÍSLANDS KRAKKAR"))
        assertEquals("NORDIC", CategoryGroups.groupOf("NORDIC FILM 2022 & OLD"))
        assertNull(CategoryGroups.groupOf("VIAPLAY MOVIES"))
        assertNull(CategoryGroups.groupOf("SOCCER FORMULA 1"))
    }

    @Test
    fun `countries are told apart from themes`() {
        listOf("UK", "US", "AR", "DE", "EXYU", "ASIA", "AFR", "KU", "EN", "PT/BR", "QC").forEach {
            assertEquals(true, CategoryGroups.isCountry(it), it)
        }
        // 4K/8K quality, CS Christmas, TS tennis, WT world cricket, RX relax.
        listOf("4K", "8K", "CS", "TS", "WT", "RX").forEach {
            assertEquals(false, CategoryGroups.isCountry(it), it)
        }
    }

    @Test
    fun `show only one country keeps themes and untagged categories`() {
        val rules = CatalogRules().showingOnly("UK")
        val cats = listOf(
            cat("1", "UK| NEWS"), cat("2", "AR| NEWS"), cat("3", "US| SPORTS"), cat("4", "4K| RELAX"),
            cat("5", "CS| CHRISTMAS"), cat("6", "WORLD CINEMA"), cat("7", "ZZ| UNKNOWN TAG"),
            cat("8", "IE| GENERAL"),
        )
        // "ZZ" isn't a known country code, so it counts as a theme and stays.
        assertEquals(listOf("1", "4", "5", "6", "7"), CategoryFilter.apply(cats, rules).map { it.id })
        // A country the provider adds later is hidden automatically.
        assertEquals(true, rules.isGroupHidden("NL"))
    }

    @Test
    fun `toggling groups while showing only one country`() {
        var rules = CatalogRules(hiddenGroups = setOf("UK")).showingOnly("UK")
        assertEquals(false, rules.isGroupHidden("UK")) // "show only UK" also un-hides UK

        // Showing another country adds it to the kept set.
        rules = rules.withGroupToggled("IE")
        assertEquals(setOf("UK", "IE"), rules.onlyGroups)
        assertEquals(false, rules.isGroupHidden("IE"))

        // Hiding it again removes it.
        rules = rules.withGroupToggled("IE")
        assertEquals(setOf("UK"), rules.onlyGroups)
        assertEquals(true, rules.isGroupHidden("IE"))

        // A theme can still be hidden and shown.
        rules = rules.withGroupToggled("4K")
        assertEquals(true, rules.isGroupHidden("4K"))
        rules = rules.withGroupToggled("4K")
        assertEquals(false, rules.isGroupHidden("4K"))

        // Hiding the last kept country hides it, without suddenly showing every other country.
        rules = rules.withGroupToggled("UK")
        assertEquals(true, rules.isGroupHidden("UK"))
        assertEquals(true, rules.isGroupHidden("AR"))
        rules = rules.withGroupToggled("UK")
        assertEquals(false, rules.isGroupHidden("UK"))
    }

    @Test
    fun `toggling groups without show only`() {
        val rules = CatalogRules().withGroupToggled("AR")
        assertEquals(setOf("AR"), rules.hiddenGroups)
        assertEquals(emptySet<String>(), rules.withGroupToggled("AR").hiddenGroups)
    }

    @Test
    fun `country tags with a slash are stripped`() {
        assertEquals("NETFLIX", strip("PT/BR - NETFLIX"))
    }
}
