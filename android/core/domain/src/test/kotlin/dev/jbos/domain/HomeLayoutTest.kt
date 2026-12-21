package dev.jbos.domain

import dev.jbos.domain.rules.HomeLayout
import dev.jbos.domain.rules.HomeRow
import dev.jbos.domain.rules.HomeSlot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeLayoutTest {
    @Test
    fun defaultIsEveryBuiltInRowInOrder() {
        assertEquals(HomeRow.entries.map { it.id }, HomeLayout.parse(null).visible.map { it.key })
        assertEquals(HomeLayout.DEFAULT, HomeLayout.parse(HomeLayout.DEFAULT.encode()))
    }

    @Test
    fun hideMovePinAndUnpin_roundTrip() {
        val layout = HomeLayout.DEFAULT
            .setVisible("live", false)
            .move("apps", -1)
            .pin(ContentType.MOVIE, "10")
        val stored = layout.encode()
        assertTrue(stored.contains("-live"))
        assertTrue(stored.endsWith("cat:MOVIE:10"))
        val read = HomeLayout.parse(stored)
        assertEquals(layout, read)
        assertFalse(read.visible.any { it.key == "live" })
        assertEquals(listOf("apps", "series", "cat:MOVIE:10"), read.visible.takeLast(3).map { it.key })
        assertTrue(read.isPinned(ContentType.MOVIE, "10"))
        assertEquals(HomeLayout.DEFAULT.setVisible("live", false).move("apps", -1), read.unpin(ContentType.MOVIE, "10"))
        // Pinning again shows a hidden pinned row rather than adding a second.
        val hidden = read.setVisible("cat:MOVIE:10", false).pin(ContentType.MOVIE, "10")
        assertEquals(read, hidden)
    }

    @Test
    fun newBuiltInRowsSlotInAfterTheirNeighbour_junkIsDropped() {
        // A layout saved before "coming", "new" and the "for you" rows existed, with junk and a repeat in it.
        val read = HomeLayout.parse("live,continue,recent,bogus,cat:LIVE:1,movies,series,apps,live,cat:SERIES:20")
        assertEquals(
            listOf("live", "coming", "new", "foryou-movies", "foryou-series", "continue", "recent", "movies", "series", "apps", "cat:SERIES:20"),
            read.entries.map { it.slot.key },
        )
        assertEquals(HomeSlot.Pinned(ContentType.SERIES, "20"), read.entries.last().slot)
    }
}
