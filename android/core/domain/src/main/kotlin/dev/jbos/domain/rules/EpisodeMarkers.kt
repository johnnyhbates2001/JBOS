package dev.jbos.domain.rules

/**
 * What JBOS has learned about one show's intro and credits. Providers don't send these, so they
 * are learned from what the viewer does (see [EpisodeMarkers]). Times are in milliseconds.
 */
data class ShowMarkers(
    /** Where the intro starts (0 when only its end is known). */
    val introStartMs: Long? = null,
    /** Where the intro ends: "Skip intro" jumps here. */
    val introEndMs: Long? = null,
    /** How long the end credits are: the "Next episode" pop-up appears this long before the end. */
    val creditsMs: Long? = null,
) {
    val hasIntro: Boolean get() = introEndMs != null

    /** Stored as "introStart,introEnd,credits", blank for unknown. */
    fun encode(): String = listOf(introStartMs, introEndMs, creditsMs).joinToString(",") { it?.toString().orEmpty() }

    companion object {
        fun decode(text: String?): ShowMarkers {
            val parts = text?.split(',') ?: return ShowMarkers()
            fun at(i: Int) = parts.getOrNull(i)?.toLongOrNull()
            return ShowMarkers(at(0), at(1), at(2))
        }
    }
}

/**
 * When to offer "Skip intro" and the "Next episode" pop-up, and how to learn from the viewer.
 *
 *  - Intro: a forward skip early in an episode (starting in the first 10 minutes, jumping 30 s to
 *    3 minutes) is taken as "skipping the intro". Later episodes offer "Skip intro" from a little
 *    before where that skip started until just before where it ended. Cold opens vary in length,
 *    hence the margin. A later manual skip near the known intro corrects it.
 *  - Credits: the pop-up appears [DEFAULT_CREDITS_MS] before the end until the show's credits are
 *    known. Starting the next episode during the last minutes records how long the credits are;
 *    dismissing the pop-up because the episode was still going moves it later.
 */
object EpisodeMarkers {
    const val DEFAULT_CREDITS_MS = 45_000L
    const val COUNTDOWN_MS = 10_000L
    const val MIN_CREDITS_MS = 15_000L
    const val MAX_CREDITS_MS = 5 * 60_000L

    const val INTRO_SEARCH_MS = 10 * 60_000L
    const val MIN_INTRO_MS = 30_000L
    const val MAX_INTRO_MS = 3 * 60_000L
    /** "Skip intro" shows from this long before the intro's known start… */
    const val INTRO_LEAD_MS = 30_000L
    /** …until this long before its end (pointless to skip the last moments). */
    const val INTRO_TAIL_MS = 3_000L
    /** A manual skip starting this close to the known intro corrects it. */
    const val CORRECTION_RANGE_MS = 60_000L
    /** Dismissing the pop-up means the episode was still going: show it at least this much later. */
    const val DISMISS_NUDGE_MS = 20_000L

    /** Whether "Skip intro" should show at [positionMs]. */
    fun showSkipIntro(markers: ShowMarkers, positionMs: Long): Boolean {
        val end = markers.introEndMs ?: return false
        val start = ((markers.introStartMs ?: 0L) - INTRO_LEAD_MS).coerceAtLeast(0L)
        return positionMs in start until (end - INTRO_TAIL_MS)
    }

    /** Learns the intro from a forward skip from [fromMs] to [toMs]; null when it isn't one. */
    fun learnIntro(markers: ShowMarkers, fromMs: Long, toMs: Long): ShowMarkers? {
        val length = toMs - fromMs
        if (fromMs > INTRO_SEARCH_MS || length < MIN_INTRO_MS || length > MAX_INTRO_MS) return null
        val knownStart = markers.introStartMs ?: 0L
        val knownEnd = markers.introEndMs
        // Once an intro is known, only a skip around it corrects it: a random skip later in the
        // first 10 minutes must not replace it.
        if (knownEnd != null && fromMs !in (knownStart - CORRECTION_RANGE_MS)..(knownEnd + CORRECTION_RANGE_MS)) return null
        return markers.copy(introStartMs = fromMs, introEndMs = toMs)
    }

    /** "Intro ends here", from the menu. Keeps a known start when it lies before [positionMs]. */
    fun markIntroEnd(markers: ShowMarkers, positionMs: Long): ShowMarkers {
        val start = markers.introStartMs?.takeIf { it < positionMs } ?: 0L
        return markers.copy(introStartMs = start, introEndMs = positionMs)
    }

    fun forgetIntro(markers: ShowMarkers): ShowMarkers = markers.copy(introStartMs = null, introEndMs = null)

    /** How long before the end the pop-up appears. */
    fun creditsLength(markers: ShowMarkers, durationMs: Long): Long =
        (markers.creditsMs ?: DEFAULT_CREDITS_MS).coerceAtMost(durationMs / 4)

    /** Seconds left on the pop-up's countdown, or null when it shouldn't show. 0 means "play now". */
    fun nextUpCountdown(markers: ShowMarkers, positionMs: Long, durationMs: Long): Long? {
        if (durationMs <= 0) return null
        val appearAt = durationMs - creditsLength(markers, durationMs)
        if (positionMs < appearAt) return null
        val left = COUNTDOWN_MS - (positionMs - appearAt)
        return ((left.coerceAtLeast(0) + 999) / 1000)
    }

    /** The viewer moved on to the next episode with [remainingMs] left: that's the credits. Null if not credits. */
    fun learnCredits(markers: ShowMarkers, remainingMs: Long): ShowMarkers? {
        if (remainingMs < MIN_CREDITS_MS || remainingMs > MAX_CREDITS_MS) return null
        return markers.copy(creditsMs = remainingMs)
    }

    /** The viewer dismissed the pop-up with [remainingMs] left: the credits start later than that. */
    fun creditsDismissed(markers: ShowMarkers, remainingMs: Long): ShowMarkers =
        markers.copy(creditsMs = (remainingMs - DISMISS_NUDGE_MS).coerceIn(MIN_CREDITS_MS, MAX_CREDITS_MS))
}
