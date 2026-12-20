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
}
