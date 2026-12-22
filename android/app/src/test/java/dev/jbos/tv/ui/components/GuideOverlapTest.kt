package dev.jbos.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** Overlapping guide entries are laid out one after another, never drawn over each other. */
class GuideOverlapTest {
    private fun p(title: String, start: Long, stop: Long) = GuideProgramme(title, start, stop)
    private fun place(vararg ps: GuideProgramme) =
        withoutOverlaps(ps.toList(), { it.startMs }, { it.stopMs }).map { Triple(it.item.title, it.startMs, it.stopMs) }

    @Test fun theLaterOne_startsWhereTheEarlierEnds() {
        assertEquals(
            listOf(Triple("Match", 0L, 60L), Triple("News", 60L, 90L)),
            place(p("News", 30, 90), p("Match", 0, 60)),
        )
    }

    @Test fun oneInsideAnother_orRepeated_isLeftOut() {
        assertEquals(
            listOf(Triple("Film", 0L, 120L), Triple("Late", 120L, 150L)),
            place(p("Film", 0, 120), p("Trailer", 30, 40), p("Film", 0, 120), p("Late", 120, 150)),
        )
    }
}
