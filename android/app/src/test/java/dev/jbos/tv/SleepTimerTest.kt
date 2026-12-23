package dev.jbos.tv

import dev.jbos.tv.ui.player.SleepTimer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerTest {
    private fun TestScope.timer(onTimeUp: () -> Unit = {}) =
        SleepTimer(backgroundScope, now = { testScheduler.currentTime }, onTimeUp = onTimeUp)

    @Test fun cycles_off_30_60_90_120_off() = runTest {
        val t = timer()
        assertEquals(listOf(30, 60, 90, 120, null), List(5) { t.cycle()?.minutes })
        assertNull(t.state.value)
    }

    @Test fun warnsForTheLastMinute_thenStops() = runTest {
        var stopped = 0
        val t = timer { stopped++ }
        t.set(30)
        assertEquals(30, t.state.value?.minutesLeft(testScheduler.currentTime))
        advanceTimeBy(29 * 60_000L - 1)
        runCurrent()
        assertNull("no warning before the last minute", t.state.value?.warningSecs)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(60, t.state.value?.warningSecs)
        advanceTimeBy(45_000)
        runCurrent()
        assertEquals(15, t.state.value?.warningSecs)
        assertEquals(1, t.state.value?.minutesLeft(testScheduler.currentTime))
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(1, stopped)
        assertNull(t.state.value)
    }

    @Test fun answeringTheWarning_turnsItOff_andNothingStops() = runTest {
        var stopped = 0
        val t = timer { stopped++ }
        t.set(30)
        advanceTimeBy(29 * 60_000L + 10_000)
        runCurrent()
        assertEquals(50, t.state.value?.warningSecs)
        t.cancel()
        advanceTimeBy(5 * 60_000L)
        runCurrent()
        assertEquals(0, stopped)
        assertNull(t.state.value)
    }

    @Test fun warnNow_asksStraightAway_andStopsAfterAMinute() = runTest {
        var stopped = 0
        val t = timer { stopped++ }
        t.set(90) // replaced by the question
        t.warnNow("3 episodes have played in a row.")
        runCurrent()
        assertEquals(60, t.state.value?.warningSecs)
        assertEquals("3 episodes have played in a row.", t.state.value?.reason)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, stopped)
        assertNull(t.state.value)
        // Nothing left over from the 90 minutes.
        advanceTimeBy(120 * 60_000L)
        runCurrent()
        assertEquals(1, stopped)
    }

    @Test fun choosingAgain_startsTheTimeAfresh() = runTest {
        var stopped = 0
        val t = timer { stopped++ }
        t.set(30)
        advanceTimeBy(20 * 60_000L)
        t.cycle() // now 60 minutes from here
        assertEquals(60, t.state.value?.minutes)
        advanceTimeBy(30 * 60_000L)
        runCurrent()
        assertEquals(0, stopped)
        advanceTimeBy(30 * 60_000L)
        runCurrent()
        assertEquals(1, stopped)
    }

    @Test fun somethingThatEnds_offersAtTheEndFirst() = runTest {
        val t = timer()
        assertEquals(true, t.cycle(canEnd = true)?.atEnd)
        assertEquals(30, t.cycle(canEnd = true)?.minutes)
        assertEquals(false, t.state.value?.atEnd)
    }

    @Test fun atTheEnd_stopsOnlyWhenTheEndComes() = runTest {
        var stopped = 0
        val t = timer { stopped++ }
        assertEquals(false, t.endReached()) // no timer: nothing to stop
        t.setAtEnd()
        advanceTimeBy(5 * 60 * 60_000L) // no time limit: hours go by
        runCurrent()
        assertEquals(0, stopped)
        assertEquals(true, t.endReached())
        assertEquals(1, stopped)
        assertNull(t.state.value)
    }
}
