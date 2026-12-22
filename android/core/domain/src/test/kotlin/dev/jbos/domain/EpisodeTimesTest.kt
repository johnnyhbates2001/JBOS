package dev.jbos.domain

import dev.jbos.domain.rules.EpisodeMarkers
import dev.jbos.domain.rules.EpisodeTimes
import dev.jbos.domain.rules.ShowMarkers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** An episode's own timed intro, recap and credits (IntroDB) over what was learned for the show. */
class EpisodeTimesTest {
    private val s = 1_000L
    private val min = 60 * s
    private val learned = ShowMarkers(introStartMs = 2 * min, introEndMs = 3 * min, creditsMs = 40 * s)

    @Test fun withoutTimes_theLearnedMarkersStand() {
        assertSame(learned, EpisodeMarkers.forEpisode(learned, null))
    }

    @Test fun timedIntro_replacesTheLearnedOne_andShowsFromItsStartOnly() {
        val m = EpisodeMarkers.forEpisode(learned, EpisodeTimes(introStartMs = 54 * s, introEndMs = 86 * s))
        assertEquals(54 * s, m.introStartMs)
        assertEquals(86 * s, m.introEndMs)
        // No 30 s lead-in for a timed intro: not before it starts, then until just before its end.
        assertFalse(EpisodeMarkers.showSkipIntro(m, 50 * s))
        assertTrue(EpisodeMarkers.showSkipIntro(m, 54 * s))
        assertTrue(EpisodeMarkers.showSkipIntro(m, 80 * s))
        assertFalse(EpisodeMarkers.showSkipIntro(m, 84 * s))
        // A learned intro keeps its lead-in.
        assertTrue(EpisodeMarkers.showSkipIntro(learned, 2 * min - 20 * s))
    }

    @Test fun timedRecap_andIntro_bothShow_recapFirst() {
        val m = EpisodeMarkers.forEpisode(
            ShowMarkers(),
            EpisodeTimes(introStartMs = 126 * s, introEndMs = 228 * s, recapStartMs = 1 * s, recapEndMs = 125 * s),
        )
        assertTrue(EpisodeMarkers.showSkipRecap(m, 1 * s))
        assertFalse(EpisodeMarkers.showSkipIntro(m, 60 * s))
        assertTrue(EpisodeMarkers.showSkipIntro(m, 130 * s))
        assertEquals(228 * s, m.introEndMs)
        assertEquals(125 * s, m.recapEndMs)
    }

    @Test fun confirmedNoIntro_dropsTheLearnedOne_butAMissingTimeKeepsIt() {
        assertNull(EpisodeMarkers.forEpisode(learned, EpisodeTimes(noIntro = true)).introEndMs)
        assertEquals(3 * min, EpisodeMarkers.forEpisode(learned, EpisodeTimes(creditsStartMs = 20 * min)).introEndMs)
        val withRecap = learned.copy(recapStartMs = 0, recapEndMs = 40 * s)
        assertNull(EpisodeMarkers.forEpisode(withRecap, EpisodeTimes(noRecap = true)).recapEndMs)
    }

    @Test fun tooShortATimedIntro_isIgnored() {
        assertEquals(3 * min, EpisodeMarkers.forEpisode(learned, EpisodeTimes(introStartMs = 10 * s, introEndMs = 12 * s)).introEndMs)
    }

    @Test fun timedCredits_setWhenNextEpisodeAppears() {
        val duration = 22 * min + 22 * s // 1342 s
        val m = EpisodeMarkers.forEpisode(learned, EpisodeTimes(creditsStartMs = 1269 * s))
        assertEquals(duration - 1269 * s, EpisodeMarkers.creditsLength(m, duration))
        assertNull(EpisodeMarkers.nextUpCountdown(m, 1268 * s, duration))
        assertEquals(10L, EpisodeMarkers.nextUpCountdown(m, 1269 * s, duration))
        // Credits timed in the first half, or past the end of this copy, are not believed.
        assertEquals(40 * s, EpisodeMarkers.creditsLength(EpisodeMarkers.forEpisode(learned, EpisodeTimes(creditsStartMs = 5 * min)), duration))
        assertEquals(40 * s, EpisodeMarkers.creditsLength(EpisodeMarkers.forEpisode(learned, EpisodeTimes(creditsStartMs = 30 * min)), duration))
    }

    @Test fun episodeTimes_areNeverStoredForTheShow() {
        val m = EpisodeMarkers.forEpisode(learned, EpisodeTimes(introStartMs = 54 * s, introEndMs = 86 * s, creditsStartMs = 20 * min))
        assertEquals(ShowMarkers(54 * s, 86 * s, 40 * s), ShowMarkers.decode(m.encode()))
    }
}
