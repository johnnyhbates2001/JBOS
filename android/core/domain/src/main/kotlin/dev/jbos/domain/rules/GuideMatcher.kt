package dev.jbos.domain.rules

/**
 * Links channels the provider didn't link to the TV guide, by name. Providers often leave the
 * guide id empty on most channels even though the guide feed lists them, so "UK: Sky Sports
 * Main Event FHD" can be matched to the feed's "Sky Sports Main Event".
 *
 * Matching is cautious: a channel is linked only when exactly one feed channel fits. Two feed
 * channels with the same name never match. Steps, in order:
 *  1. the cleaned name equals a feed channel's cleaned display name;
 *  2. the same words in any order;
 *  3. the cleaned name without spaces equals a feed channel's id stem ("SkySportsMainEvent.uk").
 */
object GuideMatcher {
    data class Channel(val streamId: Long, val name: String)
    data class FeedChannel(val id: String, val displayName: String?)

    // "UK:", "UK |", "US -", "[UK]", "(UK)" at the start; repeated tags are removed one by one.
    private val leadingTags = listOf(
        Regex("""^\s*[A-Za-z]{2,3}\s*[|:]\s*"""),
        Regex("""^\s*[A-Z]{2,3}\s+[-–]\s+"""),
        Regex("""^\s*[\[(][A-Za-z]{2,3}[\])]\s*"""),
    )
    /** Words that say how a stream is delivered, not which channel it is. */
    private val noiseWords = setOf(
        "raw", "backup", "vip", "hevc", "h265", "h264", "x265", "uhd", "fhd", "hd", "sd", "4k", "8k",
        "hdr", "fps", "50fps", "60fps", "multi", "1080p", "720p", "2160p",
    )
    /** A country or language suffix on a guide id: "BBCOne.uk", "SkySports.uk.gb". */
    private val idSuffix = Regex("""(\.[a-z]{2,3})+$""")

    fun cleanName(name: String): String {
        var s = name
        repeat(2) { leadingTags.forEach { tag -> s = tag.replaceFirst(s, "") } }
        return TitleNormalizer.normalize(s)
            .split(' ')
            .filter { it.isNotEmpty() && it !in noiseWords }
            .joinToString(" ")
    }

    private fun words(clean: String) = clean.split(' ').sorted().joinToString(" ")
    private fun compact(clean: String) = clean.replace(" ", "")
    private fun idStem(id: String) = TitleNormalizer.normalize(id.lowercase().replace(idSuffix, "")).replace(" ", "")

    /** Stream id → guide id for each channel that matches exactly one feed channel. */
    fun match(channels: List<Channel>, feed: List<FeedChannel>): Map<Long, String> {
        if (channels.isEmpty() || feed.isEmpty()) return emptyMap()
        val byName = HashMap<String, MutableSet<String>>()
        val byWords = HashMap<String, MutableSet<String>>()
        val byCompact = HashMap<String, MutableSet<String>>()
        for (f in feed) {
            val clean = f.displayName?.let(::cleanName).orEmpty()
            if (clean.isNotEmpty()) {
                byName.getOrPut(clean) { HashSet() } += f.id
                byWords.getOrPut(words(clean)) { HashSet() } += f.id
                byCompact.getOrPut(compact(clean)) { HashSet() } += f.id
            }
            val stem = idStem(f.id)
            if (stem.isNotEmpty()) byCompact.getOrPut(stem) { HashSet() } += f.id
        }
        val result = HashMap<Long, String>()
        for (c in channels) {
            val clean = cleanName(c.name)
            if (clean.isEmpty()) continue
            val found = byName[clean] ?: byWords[words(clean)] ?: byCompact[compact(clean)] ?: continue
            if (found.size == 1) result[c.streamId] = found.first()
        }
        return result
    }
}
