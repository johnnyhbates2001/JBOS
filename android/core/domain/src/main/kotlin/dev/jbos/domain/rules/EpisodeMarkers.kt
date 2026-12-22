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
    /** Where the "Previously on…" recap starts (0 when only its end is known). */
    val recapStartMs: Long? = null,
    /** Where the recap ends: "Skip recap" jumps here. */
    val recapEndMs: Long? = null,
    /**
     * Where this episode's end credits start, from IntroDB (see [EpisodeMarkers.forEpisode]). Never
     * stored: it belongs to one episode, not the show.
     */
    val creditsStartMs: Long? = null,
    /** The intro (and recap) are this episode's own timed ones, not learned guesses: no lead-in margin. */
    val introExact: Boolean = false,
    val recapExact: Boolean = false,
) {
    val hasIntro: Boolean get() = introEndMs != null
    val hasRecap: Boolean get() = recapEndMs != null

    /**
     * Stored as "introStart,introEnd,credits,recapStart,recapEnd", blank for unknown. The recap
     * fields were added later: they are appended (and left off when unknown), so strings written
     * by older versions still decode, and older versions read the first three fields as before.
     */
    fun encode(): String {
        val fields = mutableListOf(introStartMs, introEndMs, creditsMs)
        if (recapEndMs != null) fields += listOf(recapStartMs, recapEndMs)
        return fields.joinToString(",") { it?.toString().orEmpty() }
    }

    companion object {
        fun decode(text: String?): ShowMarkers {
            val parts = text?.split(',') ?: return ShowMarkers()
            fun at(i: Int) = parts.getOrNull(i)?.toLongOrNull()
            return ShowMarkers(at(0), at(1), at(2), at(3), at(4))
        }
    }
}

/**
 * One episode's timed intro, recap and end credits from IntroDB, in ms from the start. A null end
 * runs to the end of the episode. [noIntro]/[noRecap]: confirmed to have none.
 */
data class EpisodeTimes(
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    val recapStartMs: Long? = null,
    val recapEndMs: Long? = null,
    val creditsStartMs: Long? = null,
    val noIntro: Boolean = false,
    val noRecap: Boolean = false,
)

/**
 * When to offer "Skip intro" and the "Next episode" pop-up, and how to learn from the viewer.
 *
 * An episode IntroDB has timed uses those times instead ([forEpisode]); what is learned from the
 * viewer only fills in what it lacks.
 *
 *  - Intro: a forward skip early in an episode (starting in the first 10 minutes, jumping 30 s to
 *    3 minutes) is taken as "skipping the intro". Later episodes offer "Skip intro" from a little
 *    before where that skip started until just before where it ended. Cold opens vary in length,
 *    hence the margin. A later manual skip near the known intro corrects it.
 *  - Recap: a forward skip of 20 s to 2 minutes that starts in the first 2 minutes and ends before
 *    the known intro is a "Previously on…" recap. Without a known intro, the first early skip is
 *    taken as the intro (as before); if a later skip in the same episode also looks like an intro,
 *    the first one becomes the recap and the later one the intro. See [learnSkip].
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

    const val RECAP_SEARCH_MS = 2 * 60_000L
    const val MIN_RECAP_MS = 20_000L
    const val MAX_RECAP_MS = 2 * 60_000L
    /** "Skip recap" shows from this long before the recap's known start (recaps start almost at once). */
    const val RECAP_LEAD_MS = 10_000L

    /** A timed intro or recap must be at least this long to offer skipping it. */
    const val MIN_TIMED_MS = 5_000L

    /**
     * The markers for one episode: [times] from IntroDB where it has them, else what was [learned]
     * for the show. A segment IntroDB confirms the episode doesn't have is dropped.
     */
    fun forEpisode(learned: ShowMarkers, times: EpisodeTimes?): ShowMarkers {
        if (times == null) return learned
        var m = learned
        val introStart = times.introStartMs
        val introEnd = times.introEndMs
        if (introStart != null && introEnd != null && introEnd - introStart >= MIN_TIMED_MS) {
            m = m.copy(introStartMs = introStart, introEndMs = introEnd, introExact = true)
        } else if (times.noIntro) {
            m = forgetIntro(m)
        }
        val recapStart = times.recapStartMs
        val recapEnd = times.recapEndMs
        if (recapStart != null && recapEnd != null && recapEnd - recapStart >= MIN_TIMED_MS) {
            m = m.copy(recapStartMs = recapStart, recapEndMs = recapEnd, recapExact = true)
        } else if (times.noRecap) {
            m = forgetRecap(m)
        }
        return m.copy(creditsStartMs = times.creditsStartMs)
    }

    /** Whether "Skip intro" should show at [positionMs]. "Skip recap" wins where both would. */
    fun showSkipIntro(markers: ShowMarkers, positionMs: Long): Boolean {
        if (showSkipRecap(markers, positionMs)) return false
        val end = markers.introEndMs ?: return false
        val lead = if (markers.introExact) 0L else INTRO_LEAD_MS
        val start = ((markers.introStartMs ?: 0L) - lead).coerceAtLeast(0L)
        return positionMs in start until (end - INTRO_TAIL_MS)
    }

    /** Whether "Skip recap" should show at [positionMs]. */
    fun showSkipRecap(markers: ShowMarkers, positionMs: Long): Boolean {
        val end = markers.recapEndMs ?: return false
        val lead = if (markers.recapExact) 0L else RECAP_LEAD_MS
        val start = ((markers.recapStartMs ?: 0L) - lead).coerceAtLeast(0L)
        return positionMs in start until (end - INTRO_TAIL_MS)
    }

    private fun looksLikeRecap(fromMs: Long, toMs: Long): Boolean =
        fromMs <= RECAP_SEARCH_MS && (toMs - fromMs) in MIN_RECAP_MS..MAX_RECAP_MS

    /**
     * Learns from a forward skip from [fromMs] to [toMs]: the recap or the intro. Null when the
     * skip teaches nothing.
     *  1. With a known intro, an early short skip that ends by the intro's start is the recap
     *     (and corrects a known one).
     *  2. With a known intro that itself looks like a recap and no recap yet, a later skip
     *     (starting after that intro ends) that looks like an intro means the first skip was the
     *     recap: it moves to the recap, and the new skip becomes the intro.
     *  3. Otherwise, as [learnIntro].
     */
    fun learnSkip(markers: ShowMarkers, fromMs: Long, toMs: Long): ShowMarkers? {
        val introStart = markers.introStartMs
        val introEnd = markers.introEndMs
        if (introEnd != null && introStart != null && looksLikeRecap(fromMs, toMs) && toMs <= introStart) {
            return markers.copy(recapStartMs = fromMs, recapEndMs = toMs)
        }
        if (introEnd != null && introStart != null && !markers.hasRecap && fromMs >= introEnd &&
            looksLikeRecap(introStart, introEnd) && looksLikeIntro(fromMs, toMs)
        ) {
            return markers.copy(recapStartMs = introStart, recapEndMs = introEnd, introStartMs = fromMs, introEndMs = toMs)
        }
        return learnIntro(markers, fromMs, toMs)
    }

    private fun looksLikeIntro(fromMs: Long, toMs: Long): Boolean =
        fromMs <= INTRO_SEARCH_MS && (toMs - fromMs) in MIN_INTRO_MS..MAX_INTRO_MS

    /** "Recap ends here", from the menu. Keeps a known start when it lies before [positionMs]. */
    fun markRecapEnd(markers: ShowMarkers, positionMs: Long): ShowMarkers {
        val start = markers.recapStartMs?.takeIf { it < positionMs } ?: 0L
        return markers.copy(recapStartMs = start, recapEndMs = positionMs)
    }

    fun forgetRecap(markers: ShowMarkers): ShowMarkers = markers.copy(recapStartMs = null, recapEndMs = null)

    /** Learns the intro from a forward skip from [fromMs] to [toMs]; null when it isn't one. */
    fun learnIntro(markers: ShowMarkers, fromMs: Long, toMs: Long): ShowMarkers? {
        if (!looksLikeIntro(fromMs, toMs)) return null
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

    /**
     * How long before the end the pop-up appears: from where this episode's credits are timed to
     * start (when that is in its second half), else the show's learned or default length.
     */
    fun creditsLength(markers: ShowMarkers, durationMs: Long): Long {
        val timed = markers.creditsStartMs?.takeIf { it > durationMs / 2 && it < durationMs - COUNTDOWN_MS / 2 }
        if (timed != null) return durationMs - timed
        return (markers.creditsMs ?: DEFAULT_CREDITS_MS).coerceAtMost(durationMs / 4)
    }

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
