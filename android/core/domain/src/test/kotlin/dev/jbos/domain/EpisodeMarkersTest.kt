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

    @Test fun recapFieldsAreAppendedAndOldStringsStillDecode() {
        val m = ShowMarkers(90 * s, 150 * s, 50 * s, 10 * s, 70 * s)
        assertEquals("90000,150000,50000,10000,70000", m.encode())
        assertEquals(m, ShowMarkers.decode(m.encode()))
        // Without a recap, the string is the same as older versions wrote.
        assertEquals("90000,150000,50000", ShowMarkers(90 * s, 150 * s, 50 * s).encode())
        assertEquals(ShowMarkers(90 * s, 150 * s, 50 * s), ShowMarkers.decode("90000,150000,50000"))
    }

    @Test fun anEarlySkipBeforeAKnownIntroIsTheRecap() {
        val known = ShowMarkers(2 * min, 3 * min)
        assertEquals(
            ShowMarkers(2 * min, 3 * min, recapStartMs = 5 * s, recapEndMs = 80 * s),
            EpisodeMarkers.learnSkip(known, 5 * s, 80 * s),
        )
        // Too short to be a recap, and ending inside the intro: neither recap nor a new intro.
        assertNull(EpisodeMarkers.learnSkip(known, 5 * s, 15 * s))
        // Starting after the first 2 minutes: not a recap; near the intro, so it corrects the intro.
        assertEquals(ShowMarkers(2 * min + 5 * s, 3 * min + 10 * s), EpisodeMarkers.learnSkip(known, 2 * min + 5 * s, 3 * min + 10 * s))
    }

    @Test fun withoutAKnownIntroTheFirstSkipIsTheIntroThenALaterOneMakesItTheRecap() {
        val first = EpisodeMarkers.learnSkip(ShowMarkers(), 10 * s, 70 * s)
        assertEquals(ShowMarkers(10 * s, 70 * s), first)
        val second = EpisodeMarkers.learnSkip(first!!, 2 * min, 3 * min)
        assertEquals(ShowMarkers(2 * min, 3 * min, recapStartMs = 10 * s, recapEndMs = 70 * s), second)
        // The next episode offers both, each at its time.
        assertTrue(EpisodeMarkers.showSkipRecap(second!!, 15 * s))
        assertFalse(EpisodeMarkers.showSkipIntro(second, 15 * s))
        assertFalse(EpisodeMarkers.showSkipRecap(second, 100 * s))
        assertTrue(EpisodeMarkers.showSkipIntro(second, 2 * min + 10 * s))
    }

    @Test fun aLaterSkipDoesNotMakeALongIntroTheRecap() {
        // The known intro is 2.5 minutes long: too long for a recap, so a later skip doesn't move it.
        val known = ShowMarkers(30 * s, 3 * min)
        assertNull(EpisodeMarkers.learnSkip(known, 8 * min, 9 * min))
        // Once a recap is known, a later skip doesn't move anything either (it isn't near the intro).
        val both = ShowMarkers(2 * min, 3 * min, recapStartMs = 10 * s, recapEndMs = 70 * s)
        assertNull(EpisodeMarkers.learnSkip(both, 6 * min, 7 * min))
    }

    @Test fun markAndForgetRecap() {
        assertEquals(ShowMarkers(recapStartMs = 0, recapEndMs = 45 * s), EpisodeMarkers.markRecapEnd(ShowMarkers(), 45 * s))
        val both = ShowMarkers(2 * min, 3 * min, recapStartMs = 10 * s, recapEndMs = 70 * s)
        assertEquals(both.copy(recapEndMs = 80 * s), EpisodeMarkers.markRecapEnd(both, 80 * s))
        assertEquals(ShowMarkers(2 * min, 3 * min), EpisodeMarkers.forgetRecap(both))
    }
}
