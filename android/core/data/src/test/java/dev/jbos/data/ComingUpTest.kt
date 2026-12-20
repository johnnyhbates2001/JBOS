package dev.jbos.data

import dev.jbos.data.repo.ComingUp
import dev.jbos.data.repo.ProgrammeHit
import dev.jbos.domain.Channel
import dev.jbos.domain.EpgProgramme
import org.junit.Assert.assertEquals
import org.junit.Test

class ComingUpTest {
    private val channel = Channel(1, 1, "Sport 1", null, "2", "sport1", null, false, 0)
    private fun hit(title: String, start: Long, stop: Long, on: String = "sport1") =
        ProgrammeHit(EpgProgramme(on, start, stop, title, null), channel)

    @Test
    fun onNowFirst_thenSoonest_withoutRepeatsOrFinishedOnes() {
        val now = 1_000L
        val later = hit("Arsenal v Spurs", 5_000, 6_000)
        val soon = hit("Formula 1 qualifying", 2_000, 3_000)
        val live = hit("Arsenal highlights", 500, 1_500)
        val over = hit("Arsenal earlier", 100, 900)
        // "Arsenal" and "Formula 1" can both match one programme: it is listed once.
        val order = ComingUp.order(listOf(later, soon, over, live, later.copy()), now)
        assertEquals(listOf("Arsenal highlights", "Formula 1 qualifying", "Arsenal v Spurs"), order.map { it.programme.title })
    }
}
