package dev.jbos.tv

import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.movies.endsAt
import dev.jbos.tv.ui.player.pauseTimeLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Ends at": on a film's page and the pause screen, when it would end if it carried on now. */
class EndsAtTest {
    private val now = 1_800_000_000_000L

    @Test fun filmPage_fromItsLength_orWhatsLeftWhenResuming() {
        assertEquals("ends at " + Format.time(now + 114 * 60_000L), endsAt(durationSecs = 114 * 60, remainingMs = null, now = now))
        assertEquals("ends at " + Format.time(now + 47 * 60_000L), endsAt(durationSecs = 114 * 60, remainingMs = 47 * 60_000L, now = now))
        assertNull(endsAt(durationSecs = null, remainingMs = null, now = now))
        assertNull(endsAt(durationSecs = 0, remainingMs = 0, now = now))
    }

    @Test fun pauseScreen_timeLeftAndEnd() {
        assertEquals("47 min left  ·  ends at " + Format.time(now + 47 * 60_000L), pauseTimeLeft(47 * 60_000L, now))
    }
}
