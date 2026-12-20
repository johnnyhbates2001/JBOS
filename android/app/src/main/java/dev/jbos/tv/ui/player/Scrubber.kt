package dev.jbos.tv.ui.player

import kotlin.math.abs
import kotlin.math.sign

/**
 * Skipping and scanning rules for movies and episodes, without the player, so they can be
 * unit-tested. Times are in milliseconds; [now] values come from a monotonic clock.
 *
 * - **Skip** (Left/Right): each press moves a marker. Presses within [RUN_WINDOW_MS] of each
 *   other take bigger steps ([skipStep]); changing direction starts again at the smallest. The
 *   caller seeks once, [COMMIT_DELAY_MS] (the same 1.5 s) after the last press, which ends the run.
 * - **Scan** (Rewind/Fast-forward): the picture is paused and the marker moves at [SCAN_SPEEDS]
 *   times real time. Pressing the same key again goes faster (wrapping round); the other key
 *   slows down, then reverses. OK/Play jumps to the marker, Back returns to the start.
 *   Left/Right while scanning stop the marker and nudge it, still waiting for OK.
 */
class Scrubber {
    enum class Mode { NONE, SKIP, SCAN }

    var mode = Mode.NONE
        private set
    /** Where playback was when scrubbing started. */
    var originMs = 0L
        private set
    var targetMs = 0L
        private set
    /** Scan speed in "times real time", negative for rewind; 0 when the marker is still. */
    var speed = 0
        private set

    private var run = 0
    private var lastDirection = 0
    private var lastPressAt = Long.MIN_VALUE / 2
    private var lastStepAt = Long.MIN_VALUE / 2

    val isActive: Boolean get() = mode != Mode.NONE

    /**
     * Left (-1) or Right (+1). [repeat] is true for auto-repeat while the button is held; those
     * are limited to one step per [HOLD_STEP_MS]. Returns false when the press was ignored.
     */
    fun skip(direction: Int, positionMs: Long, durationMs: Long?, now: Long, repeat: Boolean = false): Boolean {
        if (repeat && now - lastStepAt < HOLD_STEP_MS) return false
        if (mode == Mode.NONE) start(Mode.SKIP, positionMs)
        if (mode == Mode.SCAN) speed = 0 // nudging stops the marker
        if (now - lastPressAt > RUN_WINDOW_MS || direction != lastDirection) run = 0
        targetMs = clamp(targetMs + direction * skipStep(run), durationMs)
        run++
        lastDirection = direction
        lastPressAt = now
        lastStepAt = now
        return true
    }

    /** Rewind (-1) or Fast-forward (+1). */
    fun scan(direction: Int, positionMs: Long) {
        when {
            mode == Mode.NONE -> { start(Mode.SCAN, positionMs); speed = direction * SCAN_SPEEDS.first() }
            mode == Mode.SKIP -> { mode = Mode.SCAN; speed = direction * SCAN_SPEEDS.first() }
            speed == 0 -> speed = direction * SCAN_SPEEDS.first()
            speed.sign == direction -> {
                // Same direction: faster, wrapping back to the slowest after the fastest.
                val next = (SCAN_SPEEDS.indexOf(abs(speed)) + 1) % SCAN_SPEEDS.size
                speed = direction * SCAN_SPEEDS[next]
            }
            else -> {
                // Opposite key: slow down, and from the slowest speed, reverse.
                val index = SCAN_SPEEDS.indexOf(abs(speed))
                speed = if (index > 0) speed.sign * SCAN_SPEEDS[index - 1] else direction * SCAN_SPEEDS.first()
            }
        }
        // Scanning ends a run of skips: the next Left/Right starts small again.
        run = 0
        lastDirection = 0
    }

    /** Moves the scanning marker on by [elapsedMs] of real time. Stops at either end. */
    fun tick(elapsedMs: Long, durationMs: Long?) {
        if (mode != Mode.SCAN || speed == 0) return
        val moved = clamp(targetMs + speed * elapsedMs, durationMs)
        if (moved == targetMs || moved == 0L || moved == maxTarget(durationMs)) speed = 0
        targetMs = moved
    }

    /** Done: returns where to seek to, and resets. */
    fun finish(): Long {
        val target = targetMs
        reset()
        return target
    }

    /** Cancelled: returns where playback was, and resets. */
    fun cancel(): Long {
        val origin = originMs
        reset()
        return origin
    }

    private fun start(newMode: Mode, positionMs: Long) {
        mode = newMode
        originMs = positionMs
        targetMs = positionMs
        speed = 0
        run = 0
        lastDirection = 0
    }

    private fun reset() {
        mode = Mode.NONE
        speed = 0
        run = 0
        lastDirection = 0
    }

    private fun maxTarget(durationMs: Long?): Long =
        if (durationMs == null || durationMs <= 0) Long.MAX_VALUE else (durationMs - END_MARGIN_MS).coerceAtLeast(0)

    private fun clamp(ms: Long, durationMs: Long?): Long = ms.coerceIn(0, maxTarget(durationMs))

    companion object {
        /** Presses closer together than this count as one run of skips. */
        const val RUN_WINDOW_MS = 1_500L
        /**
         * The seek happens this long after the last skip press. The same as [RUN_WINDOW_MS], so
         * the rule is simple: while the bar is up you're in a run; once the video jumps, it's over.
         */
        const val COMMIT_DELAY_MS = RUN_WINDOW_MS
        /** Holding Left/Right steps at most this often (5 a second). */
        const val HOLD_STEP_MS = 200L
        /** How often the scanning marker moves. */
        const val TICK_MS = 100L
        /** Never land exactly on the end: that would count as "watched to the end". */
        const val END_MARGIN_MS = 1_000L
        /** Scan speeds, in times real time. */
        val SCAN_SPEEDS = listOf(10, 30, 120)

        /** Step for the [run]th press in a row (0-based): 10 s, 10 s, 30 s, 30 s, 1 min, 1 min, then 5 min. */
        fun skipStep(run: Int): Long = when (run) {
            0, 1 -> 10_000L
            2, 3 -> 30_000L
            4, 5 -> 60_000L
            else -> 300_000L
        }
    }
}
