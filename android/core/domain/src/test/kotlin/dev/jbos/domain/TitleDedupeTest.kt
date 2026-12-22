package dev.jbos.domain

import dev.jbos.domain.rules.TitleDedupe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

/** Copies of one title, named the way real catalogs name them. */
class TitleDedupeTest {
    @Test fun providerTagsAndQualitiesShareAKey() {
        val key = TitleDedupe.key("Udta Teer (2026)")
        listOf(
            "IN - Udta Teer (2026)",
            "AR-IN-S - Udta Teer (2026)",
            "IN-CAM - Udta Teer (2026)",
            "UK| Udta Teer (2026)",
            "4K | Udta Teer (2026)",
            "NF: Udta Teer (2026)",
            "Udta Teer (2026) [4K]",
            "IN - Udta Teer (2026) FHD",
        ).forEach { assertEquals(key, TitleDedupe.key(it), it) }
    }

    @Test fun differentTitlesStayApart() {
        assertNotEquals(TitleDedupe.key("Dune (1984)"), TitleDedupe.key("Dune (2021)"))
        // A colon or dash inside a real title is not a tag.
        assertEquals("mission impossible 1996", TitleDedupe.key("Mission: Impossible (1996)"))
        assertEquals("spider man far from home 2019", TitleDedupe.key("Spider-Man - Far From Home (2019)"))
        // Never an empty key, even for a name that is all tags.
        assertEquals("4k", TitleDedupe.key("4K"))
    }

    @Test fun versionLabelsNameWhatDiffers() {
        assertEquals("IN", TitleDedupe.versionLabel("IN - Udta Teer (2026)"))
        assertEquals("IN-CAM", TitleDedupe.versionLabel("IN-CAM - Udta Teer (2026)"))
        assertEquals("AR-IN-S", TitleDedupe.versionLabel("AR-IN-S - Udta Teer (2026)"))
        assertEquals("UHD", TitleDedupe.versionLabel("Udta Teer (2026) [4K]"))
        assertEquals("IN · FHD", TitleDedupe.versionLabel("IN - Udta Teer (2026) FHD"))
        assertEquals(null, TitleDedupe.versionLabel("Udta Teer (2026)"))
        assertEquals(null, TitleDedupe.versionLabel("Mission: Impossible (1996)"))
    }

    @Test fun groupKeepsOnePerTitle_atTheFirstCopysPlace() {
        data class Item(override val id: Long, override val name: String) : CatalogItem {
            override val addedEpochSec: Long? = null
            override val rating: Double? = null
            override val year: Int? = null
            override val providerOrder: Int = id.toInt()
        }
        val items = listOf(Item(1, "IN - Udta Teer (2026)"), Item(2, "Dune (2021)"), Item(3, "IN-CAM - Udta Teer (2026)"))
        val grouped = TitleDedupe.group(items) { copies -> copies.last() }
        assertEquals(listOf(3L, 2L), grouped.map { it.id })
    }

    private data class Film(override val id: Long, override val name: String) : CatalogItem {
        override val addedEpochSec: Long? = null
        override val rating: Double? = null
        override val year: Int? = null
        override val providerOrder: Int = id.toInt()
    }

    @Test fun aCopyWithoutItsYear_joinsTheOnlyDatedOne() {
        val items = listOf(
            Film(1, "XX - Summer Swap (2006)"),
            Film(2, "YY - Night Train"),
            Film(3, "ZZ - Summer Swap"),
            Film(4, "QQ - Summer Swap  (2006)"),
        )
        val grouped = TitleDedupe.group(items) { copies -> copies.first() }
        assertEquals(listOf(1L, 2L), grouped.map { it.id })
        // Wherever the undated copy comes first, the title keeps that place.
        val undatedFirst = TitleDedupe.group(listOf(Film(3, "ZZ - Summer Swap"), Film(2, "YY - Night Train"), Film(1, "XX - Summer Swap (2006)"))) { it.last() }
        assertEquals(listOf(1L, 2L), undatedFirst.map { it.id })
    }

    @Test fun anUndatedCopy_staysApart_whenTheTitleHasTwoYears_orItsYearIsPartOfTheTitle() {
        val twoYears = listOf(Film(1, "XX - The Gremlin (2000)"), Film(2, "XX - The Gremlin (2018)"), Film(3, "YY - The Gremlin"))
        assertEquals(listOf(1L, 2L, 3L), TitleDedupe.group(twoYears) { it.first() }.map { it.id })
        // "Runner 2049" is not a dated "Runner".
        val inTitle = listOf(Film(1, "XX - Runner 2049"), Film(2, "YY - Runner"))
        assertEquals(listOf(1L, 2L), TitleDedupe.group(inTitle) { it.first() }.map { it.id })
    }
}
