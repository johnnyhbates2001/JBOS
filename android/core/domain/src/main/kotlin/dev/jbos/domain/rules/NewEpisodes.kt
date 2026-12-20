package dev.jbos.domain.rules

/**
 * What JBOS knows about a series' episodes: [seenCount] when the user last opened it,
 * [latestCount] at the last check, and the provider's "last modified" date at that check.
 */
data class EpisodeCount(val seenCount: Int, val latestCount: Int, val checkedLastModified: Long?) {
    val hasNew: Boolean get() = latestCount > seenCount
}

/** Rules for the "New episodes" badge (item 21). */
object NewEpisodes {
    /** At most this many series are fetched per check, so a sync doesn't make dozens of requests. */
    const val MAX_CHECKS = 25

    /**
     * Whether a series needs its episodes fetched again. With no record there is nothing to
     * compare against, so it is fetched once for a baseline. Otherwise only when the provider's
     * last-modified date has changed (or the provider gives none).
     */
    fun needsCheck(known: EpisodeCount?, lastModified: Long?): Boolean =
        known == null || lastModified == null || known.checkedLastModified != lastModified

    /** After fetching [count] episodes in the background. The first check is the baseline, not news. */
    fun afterCheck(known: EpisodeCount?, count: Int, lastModified: Long?): EpisodeCount =
        if (known == null) EpisodeCount(count, count, lastModified)
        else EpisodeCount(minOf(known.seenCount, count), count, lastModified)

    /** After the user opens the series and sees [count] episodes: nothing is new any more. */
    fun afterOpen(count: Int, lastModified: Long?): EpisodeCount = EpisodeCount(count, count, lastModified)
}
