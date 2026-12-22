package dev.jbos.domain

import dev.jbos.domain.rules.Fixture
import dev.jbos.domain.rules.Matches
import dev.jbos.domain.rules.Sport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class MatchesTest {
    private val zone = ZoneId.of("Europe/London")
    private fun at(h: Int, m: Int = 0, day: Int = 3) = LocalDateTime.of(2027, 1, day, h, m).atZone(zone).toInstant().toEpochMilli()

    @Test fun kickoff_fromTheGuidesWords() {
        val start = at(16)
        val stop = at(19)
        assertEquals(at(16, 30), Matches.kickoffFromText("Made-up United host Example City. Kick-off 4.30pm.", start, stop, zone))
        assertEquals(at(17, 30), Matches.kickoffFromText("Live coverage (KO 5.30)", start, stop, zone)) // no am/pm: whichever is in the programme
        assertEquals(at(17), Matches.kickoffFromText("kick off at 17:00", start, stop, zone))
        assertEquals(at(16, 45), Matches.kickoffFromText("K.O. 16.45", start, stop, zone))
        assertNull(Matches.kickoffFromText("Kick-off 8pm", start, stop, zone)) // not in this programme
        assertNull(Matches.kickoffFromText("All the goals from the weekend.", start, stop, zone))
        assertNull(Matches.kickoffFromText(null, start, stop, zone))
        // A programme across midnight.
        assertEquals(at(1, 0, day = 4), Matches.kickoffFromText("Kick-off 1am", at(23, 30), at(3, 0, day = 4), zone))
    }

    @Test fun sameEvent_acrossChannels() {
        // Two channels, coverage starting at different times, names spelt differently.
        assertTrue(Matches.sameEvent("Live: Man Utd v Spurs", at(16), at(19), "Manchester United vs Tottenham", at(16, 30), at(18, 30)))
        assertFalse(Matches.sameEvent("Man Utd v Spurs", at(16), at(19), "Man Utd v Spurs", at(20), at(22))) // a different day's game
        assertFalse(Matches.sameEvent("Man Utd v Spurs", at(16), at(19), "Arsenal v Chelsea", at(16), at(19)))
        assertTrue(Matches.sameEvent("Example Utd FC v Made-up City", at(16), at(19), "Example United vs Made-up City AFC", at(16), at(19)))
        assertTrue(Matches.sameEvent("LIVE Darts World Championship", at(19), at(23), "Darts World Championship", at(19), at(23)))
    }

    @Test fun kickoff_fromFixtures() {
        val fixtures = listOf(Fixture("Tottenham Hotspur", "Manchester United", at(17, 30)), Fixture("Arsenal", "Chelsea", at(12, 30)))
        assertEquals(at(17, 30), Matches.kickoffFromFixtures("Live: Spurs v Man Utd", at(16), at(19, 30), fixtures, Sport.FOOTBALL))
        assertNull(Matches.kickoffFromFixtures("Spurs v Man Utd", at(20), at(22), fixtures, Sport.FOOTBALL)) // not this programme
        assertNull(Matches.kickoffFromFixtures("Football Focus", at(12), at(13), fixtures, Sport.FOOTBALL))
    }
}
