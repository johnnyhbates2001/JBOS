package dev.jbos.domain

import dev.jbos.domain.rules.FrameRateMatch
import dev.jbos.domain.rules.FrameRateMatch.Mode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FrameRateMatchTest {
    // The owner's Fire TV Stick 4K, as dumpsys display lists it (in part).
    private val modes = listOf(
        Mode(1, 1920, 1080, 60.000004f), Mode(2, 1920, 1080, 59.94f), Mode(3, 3840, 2160, 59.94f),
        Mode(5, 3840, 2160, 50f), Mode(6, 3840, 2160, 60.000004f), Mode(9, 3840, 2160, 25f),
        Mode(10, 3840, 2160, 24f), Mode(11, 3840, 2160, 23.976f), Mode(12, 1920, 1080, 50f),
    )
    private val uhd5994 = modes.first { it.id == 3 }

    @Test fun ukBroadcastsSwitchTo50Hz() {
        assertEquals(5, FrameRateMatch.pick(uhd5994, modes, 50f)?.id)
        assertEquals(5, FrameRateMatch.pick(uhd5994, modes, 25f)?.id)
    }

    @Test fun filmsSwitchTo24Hz() {
        assertEquals(11, FrameRateMatch.pick(uhd5994, modes, 23.976f)?.id)
        assertEquals(10, FrameRateMatch.pick(uhd5994, modes, 24f)?.id)
    }

    @Test fun noSwitchWhenTheModeAlreadySuits() {
        assertNull(FrameRateMatch.pick(uhd5994, modes, 59.94f))
        assertNull(FrameRateMatch.pick(uhd5994, modes, 60f), "60 fps at 59.94 Hz is close enough")
        assertNull(FrameRateMatch.pick(uhd5994, modes, 29.97f))
        // Zapping between 50 fps channels at 50 Hz doesn't switch again.
        assertNull(FrameRateMatch.pick(modes.first { it.id == 5 }, modes, 25f))
        assertNull(FrameRateMatch.pick(uhd5994, modes, null), "unknown rate")
    }

    @Test fun staysAtTheSameResolution() {
        val hd60 = modes.first { it.id == 1 }
        assertEquals(12, FrameRateMatch.pick(hd60, modes, 50f)?.id)
        assertNull(FrameRateMatch.pick(hd60, modes.filterNot { it.id == 12 }, 24f), "no 1080p 24 Hz in this list")
    }

    @Test fun measuredRatesSnapToStandardOnes() {
        assertEquals(50f, FrameRateMatch.measured(100, 2_010)!!, 0f)
        assertEquals(25f, FrameRateMatch.measured(50, 1_990)!!, 0f)
        assertEquals(59.94f, FrameRateMatch.measured(120, 2_002)!!, 0f)
        assertNull(FrameRateMatch.measured(80, 2_000), "too far from any")
        assertNull(FrameRateMatch.measured(10, 200), "too short to tell")
    }
}
