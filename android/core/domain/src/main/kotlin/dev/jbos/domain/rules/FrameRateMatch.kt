package dev.jbos.domain.rules

import kotlin.math.abs

/**
 * Matching the TV's refresh rate to the video (TODO 41): UK broadcasts are 50 (or 25) frames a
 * second, and shown at 60 Hz they judder. Pure functions; the player measures the rate and asks
 * the window for the mode.
 */
object FrameRateMatch {
    /** A display mode, as `Display.Mode` describes it. */
    data class Mode(val id: Int, val width: Int, val height: Int, val refreshHz: Float)

    /** The usual video rates; a measured rate snaps to the nearest within [SNAP_TOLERANCE]. */
    private val STANDARD = listOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)
    private const val SNAP_TOLERANCE = 0.04f

    /** [frames] shown in [elapsedMs], snapped to a standard rate; null when it matches none. */
    fun measured(frames: Int, elapsedMs: Long): Float? {
        if (frames <= 0 || elapsedMs < 500) return null
        val fps = frames * 1000f / elapsedMs
        return STANDARD.minByOrNull { abs(it - fps) }?.takeIf { abs(it - fps) / it <= SNAP_TOLERANCE }
    }

    /**
     * The refresh rates that show [fps] smoothly, best first: 25 and 50 → 50 Hz (or 25 Hz),
     * 23.976 and 24 → the same (or each other), 29.97/30/59.94/60 → about 60 Hz.
     */
    fun smoothRates(fps: Float): List<Float> = when {
        near(fps, 25f) || near(fps, 50f) -> listOf(50f, 25f)
        near(fps, 23.976f) -> listOf(23.976f, 24f)
        near(fps, 24f) -> listOf(24f, 23.976f)
        near(fps, 29.97f) || near(fps, 59.94f) -> listOf(59.94f, 60f)
        near(fps, 30f) || near(fps, 60f) -> listOf(60f, 59.94f)
        else -> emptyList()
    }

    /**
     * The mode to switch to for [fps], at [current]'s resolution, or null to stay: when the
     * current mode already suits it, the rate is unknown, or the TV offers nothing better.
     */
    fun pick(current: Mode, supported: List<Mode>, fps: Float?): Mode? {
        if (fps == null) return null
        val rates = smoothRates(fps)
        if (rates.any { near(current.refreshHz, it) }) return null
        val sameSize = supported.filter { it.width == current.width && it.height == current.height }
        return rates.firstNotNullOfOrNull { rate -> sameSize.firstOrNull { near(it.refreshHz, rate) } }
    }

    private fun near(a: Float, b: Float) = abs(a - b) < 0.01f
}
