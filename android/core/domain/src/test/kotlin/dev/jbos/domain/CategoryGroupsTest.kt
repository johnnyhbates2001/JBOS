package dev.jbos.domain

import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.CategoryGroups
import dev.jbos.domain.rules.NameCleaner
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
        val cats = listOf(cat("1", "UK| NEWS"), cat("2", "AR| NEWS"), cat("3", "AR| SPORT"), cat("4", "FOR ADULTS"))
        assertEquals(listOf("1", "4"), CategoryFilter.apply(cats, rules).map { it.id })
    }

    @Test
    fun `hidden ids and hidden groups combine`() {
        val rules = CatalogRules(hiddenGroups = setOf("AR"), hiddenCategoryIds = setOf("4"))
        val cats = listOf(cat("1", "UK| NEWS"), cat("2", "AR| NEWS"), cat("4", "FOR ADULTS"))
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
}
