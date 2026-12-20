package dev.jbos.domain

import dev.jbos.domain.rules.EpisodeMarkers
import dev.jbos.domain.rules.ShowMarkers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EpisodeMarkersTest {
    private val s = 1_000L
    private val min = 60 * s

    @Test fun encodesAndDecodes() {
        val m = ShowMarkers(65 * s, 125 * s, 50 * s)
        assertEquals(m, ShowMarkers.decode(m.encode()))
        assertEquals(ShowMarkers(), ShowMarkers.decode(null))
        assertEquals(ShowMarkers(creditsMs = 40 * s), ShowMarkers.decode(",,40000"))
    }

    @Test fun learnsIntroFromAnEarlySkip() {
        val learned = EpisodeMarkers.learnIntro(ShowMarkers(), 2 * min, 3 * min)
        assertEquals(ShowMarkers(2 * min, 3 * min), learned)
        // Too short, too long or too late is not an intro.
        assertNull(EpisodeMarkers.learnIntro(ShowMarkers(), 2 * min, 2 * min + 20 * s))
        assertNull(EpisodeMarkers.learnIntro(ShowMarkers(), 2 * min, 6 * min))
        assertNull(EpisodeMarkers.learnIntro(ShowMarkers(), 11 * min, 12 * min))
    }

    @Test fun aKnownIntroIsOnlyCorrectedNearby() {
        val known = ShowMarkers(2 * min, 3 * min)
        assertEquals(ShowMarkers(2 * min + 10 * s, 3 * min + 5 * s), EpisodeMarkers.learnIntro(known, 2 * min + 10 * s, 3 * min + 5 * s))
        assertNull(EpisodeMarkers.learnIntro(known, 8 * min, 9 * min)) // a skip through some scene later on
    }

    @Test fun skipIntroWindow() {
        val m = ShowMarkers(2 * min, 3 * min)
        assertFalse(EpisodeMarkers.showSkipIntro(m, 1 * min))
        assertTrue(EpisodeMarkers.showSkipIntro(m, 2 * min - 20 * s)) // a slightly shorter cold open
        assertTrue(EpisodeMarkers.showSkipIntro(m, 2 * min + 30 * s))
        assertFalse(EpisodeMarkers.showSkipIntro(m, 3 * min - 2 * s))
        assertFalse(EpisodeMarkers.showSkipIntro(ShowMarkers(), 2 * min))
    }

    @Test fun markAndForgetIntro() {
        assertEquals(ShowMarkers(0, 90 * s), EpisodeMarkers.markIntroEnd(ShowMarkers(), 90 * s))
        assertEquals(ShowMarkers(60 * s, 100 * s), EpisodeMarkers.markIntroEnd(ShowMarkers(60 * s, 80 * s), 100 * s))
        assertEquals(ShowMarkers(creditsMs = 5 * s), EpisodeMarkers.forgetIntro(ShowMarkers(1, 2, 5 * s)))
    }

    @Test fun nextUpCountsDownFromTheCredits() {
        val duration = 45 * min
        val none = ShowMarkers()
        assertNull(EpisodeMarkers.nextUpCountdown(none, duration - 46 * s, duration))
        assertEquals(10L, EpisodeMarkers.nextUpCountdown(none, duration - 45 * s, duration))
        assertEquals(7L, EpisodeMarkers.nextUpCountdown(none, duration - 42 * s, duration))
        assertEquals(0L, EpisodeMarkers.nextUpCountdown(none, duration - 30 * s, duration))
        // Learned credits of 2 minutes.
        assertEquals(10L, EpisodeMarkers.nextUpCountdown(ShowMarkers(creditsMs = 2 * min), duration - 2 * min, duration))
        // Never more than a quarter of a (short) episode.
        assertEquals(10L, EpisodeMarkers.nextUpCountdown(ShowMarkers(creditsMs = 5 * min), 12 * min - 3 * min, 12 * min))
    }

    @Test fun learnsCredits() {
        assertEquals(ShowMarkers(creditsMs = 95 * s), EpisodeMarkers.learnCredits(ShowMarkers(), 95 * s))
        assertNull(EpisodeMarkers.learnCredits(ShowMarkers(), 10 * min)) // left mid-episode: not credits
        assertNull(EpisodeMarkers.learnCredits(ShowMarkers(), 5 * s))
        // Dismissed with 40 s left: the credits are shorter than that.
        assertEquals(ShowMarkers(creditsMs = 20 * s), EpisodeMarkers.creditsDismissed(ShowMarkers(), 40 * s))
        assertEquals(ShowMarkers(creditsMs = 15 * s), EpisodeMarkers.creditsDismissed(ShowMarkers(), 25 * s))
    }
}
