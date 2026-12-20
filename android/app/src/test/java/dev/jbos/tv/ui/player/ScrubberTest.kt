package dev.jbos.tv.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The agreed skip and scan values. Plain JVM test: no player involved. */
class ScrubberTest {
    private val hour = 3_600_000L
    private val duration = 2 * hour

    @Test
    fun quickPresses_takeGrowingSteps() {
        val s = Scrubber()
        var t = 0L
        val totals = (1..8).map {
            s.skip(+1, positionMs = 600_000, durationMs = duration, now = t)
            t += 400 // well inside the 1.5 s window
            s.targetMs - 600_000
        }
        // 10 s, 10 s, 30 s, 30 s, 1 min, 1 min, 5 min, 5 min
        assertEquals(listOf(10_000L, 20_000, 50_000, 80_000, 140_000, 200_000, 500_000, 800_000), totals)
        assertEquals(Scrubber.Mode.SKIP, s.mode)
    }

    @Test
    fun pauseLongerThanWindow_startsSmallAgain() {
        val s = Scrubber()
        s.skip(+1, 0, duration, now = 0)
        s.skip(+1, 0, duration, now = 1_000)
        s.skip(+1, 0, duration, now = 2_000) // third in a row: 30 s
        assertEquals(50_000, s.targetMs)
        s.skip(+1, 0, duration, now = 2_000 + Scrubber.RUN_WINDOW_MS + 1) // too late: back to 10 s
        assertEquals(60_000, s.targetMs)
    }

    @Test
    fun changingDirection_resetsToTenSeconds() {
        val s = Scrubber()
        repeat(7) { s.skip(+1, 0, duration, now = it * 300L) } // up to 5 min steps: 8:20 in total
        assertEquals(500_000, s.targetMs)
        s.skip(-1, 0, duration, now = 2_200)
        assertEquals(490_000, s.targetMs) // fine-tune back by 10 s, not 5 min
    }

    @Test
    fun holding_isLimitedToFiveStepsASecond() {
        val s = Scrubber()
        assertTrue(s.skip(+1, 0, duration, now = 0))
        assertFalse(s.skip(+1, 0, duration, now = 50, repeat = true))
        assertFalse(s.skip(+1, 0, duration, now = 150, repeat = true))
        assertTrue(s.skip(+1, 0, duration, now = 200, repeat = true))
        assertEquals(20_000, s.targetMs)
    }

    @Test
    fun skip_staysInsideTheVideo() {
        val s = Scrubber()
        s.skip(-1, positionMs = 5_000, durationMs = duration, now = 0)
        assertEquals(0, s.targetMs)
        val e = Scrubber()
        e.skip(+1, positionMs = duration - 3_000, durationMs = duration, now = 0)
        assertEquals(duration - Scrubber.END_MARGIN_MS, e.targetMs) // never exactly the end
    }

    @Test
    fun fastForward_cyclesSpeeds_andRewindSlowsThenReverses() {
        val s = Scrubber()
        s.scan(+1, positionMs = hour)
        assertEquals(10, s.speed)
        s.scan(+1, hour); assertEquals(30, s.speed)
        s.scan(+1, hour); assertEquals(120, s.speed)
        s.scan(+1, hour); assertEquals(10, s.speed) // wraps round
        s.scan(+1, hour); s.scan(+1, hour) // 120
        s.scan(-1, hour); assertEquals(30, s.speed)
        s.scan(-1, hour); assertEquals(10, s.speed)
        s.scan(-1, hour); assertEquals(-10, s.speed) // reversed
        s.scan(-1, hour); assertEquals(-30, s.speed)
    }

    @Test
    fun scanning_movesTheMarkerAtSpeed_andStopsAtTheStart() {
        val s = Scrubber()
        s.scan(+1, positionMs = hour)
        s.scan(+1, hour) // ×30
        repeat(10) { s.tick(Scrubber.TICK_MS, duration) } // one second
        assertEquals(hour + 30_000, s.targetMs)
        s.scan(-1, hour); s.scan(-1, hour); s.scan(-1, hour); s.scan(-1, hour) // ×30 → ×10 → ×-10 → ×-30 → ×-120
        assertEquals(-120, s.speed)
        repeat(400) { s.tick(Scrubber.TICK_MS, duration) } // 40 s at ×120 is 80 min: past the start
        assertEquals(0, s.targetMs)
        assertEquals(0, s.speed) // stopped there, waiting for OK
    }

    @Test
    fun okJumpsToTheMarker_backReturnsToTheStart() {
        val s = Scrubber()
        s.scan(+1, positionMs = hour)
        repeat(10) { s.tick(Scrubber.TICK_MS, duration) }
        assertEquals(hour + 10_000, s.finish())
        assertFalse(s.isActive)

        val c = Scrubber()
        c.skip(+1, positionMs = hour, durationMs = duration, now = 0)
        assertEquals(hour, c.cancel())
        assertFalse(c.isActive)
    }

    @Test
    fun leftRightWhileScanning_stopAndNudgeTheMarker() {
        val s = Scrubber()
        s.scan(+1, positionMs = hour)
        repeat(10) { s.tick(Scrubber.TICK_MS, duration) } // +10 s
        s.skip(-1, positionMs = hour, durationMs = duration, now = 0)
        assertEquals(0, s.speed)
        assertEquals(Scrubber.Mode.SCAN, s.mode) // still waiting for OK
        assertEquals(hour, s.targetMs)
    }
}
