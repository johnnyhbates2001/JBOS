package dev.jbos.domain.rules

/**
 * Names as people should read them on screen. The provider's names carry language and quality
 * tags, years and region notes ("EN - Rick and Morty (2013) (US)"); episodes repeat the show
 * and an S01E01 code ("EN - Rick and Morty - S01E01 - Pilot"). The stored names are left alone
 * (matching, versions and search rely on them): only what is drawn changes.
 */
object DisplayTitle {
    /** "4K-EN - Northbound (2022) HEVC" -> "Northbound". */
    fun of(name: String): String = TitleDedupe.plainTitle(name)

    /** The year a name carries, if any: shown beside the title rather than in it. */
    fun year(name: String): Int? = TitleNormalizer.extractYear(name)

    // "S01E02", "S1 E2", "1x02", "Season 1 Episode 2", "E02", "Ep. 2", "Episode 2".
    private val episodeCode = Regex(
        """(?i)\b(?:S\d{1,2}\s*[-.]?\s*E\d{1,3}|\d{1,2}x\d{1,3}|season\s*\d+\s*[-,:]?\s*episode\s*\d+|E\d{1,3}|Ep\.?\s*\d{1,3}|Episode\s+\d{1,3})\b""",
    )
    private val separators = Regex("""^[\s\-–—:|.·]+|[\s\-–—:|.·]+$""")

    /**
     * An episode's own title: "EN - Rick and Morty - S01E01 - Pilot" -> "Pilot". Null when the
     * name says nothing more than the show and the episode number (the caller shows "Episode 1").
     */
    fun episode(name: String?, seriesName: String?): String? {
        if (name.isNullOrBlank()) return null
        var s = TitleDedupe.withoutTags(name)
        // The show's name, said again at the start (with or without its year and notes).
        val show = seriesName?.let { of(it) }?.takeIf { it.isNotBlank() }
        if (show != null) {
            val lead = Regex("^\\s*" + Regex.escape(show) + "(?:\\s*[(\\[][^)\\]]*[)\\]])*", RegexOption.IGNORE_CASE)
            s = s.replaceFirst(lead, "")
        }
        // Everything up to and including the episode code: "… S01E01 - Pilot" -> "Pilot".
        episodeCode.find(s)?.let { m -> s = s.substring(m.range.last + 1) }
        s = s.replace(separators, "").trim()
        if (s.isBlank()) return null
        // Names that are only the show again ("Rick and Morty") or a bare number say nothing new.
        if (show != null && s.equals(show, ignoreCase = true)) return null
        if (s.all { it.isDigit() }) return null
        return s
    }
}
