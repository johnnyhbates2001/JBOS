package dev.jbos.domain.rules

/** One subtitle: shown from [startMs] until [endMs]. [text] may hold <i> and <b> tags, lines split by '\n'. */
data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

/**
 * Downloaded subtitles, drawn by the app itself rather than the player, so their timing can be
 * moved while watching without reopening the stream.
 */
class SubtitleCues(cues: List<SubtitleCue>) {
    val cues: List<SubtitleCue> = cues.sortedBy { it.startMs }

    /**
     * The text to show at [positionMs] with the subtitles moved by [offsetMs] (positive: later),
     * or null between lines. Overlapping lines are shown together.
     */
    fun textAt(positionMs: Long, offsetMs: Long = 0): String? {
        val t = positionMs - offsetMs
        // The last cue starting at or before t; overlapping ones sit just before it.
        var lo = 0
        var hi = cues.size - 1
        var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= t) { last = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (last < 0) return null
        val showing = ArrayList<String>(2)
        var i = last
        // Cues rarely overlap by more than a few: look back a little way only.
        while (i >= 0 && last - i < MAX_LOOK_BACK) {
            val c = cues[i]
            if (t < c.endMs) showing.add(0, c.text)
            i--
        }
        return showing.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    val isEmpty: Boolean get() = cues.isEmpty()

    companion object {
        private const val MAX_LOOK_BACK = 8
        private val TIME = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})""")
        private val ARROW = Regex("""^\s*(\S+)\s*-->\s*(\S+)""")
        /** Tags kept: italics and bold. Others (font colours, positions, ASS overrides) are dropped. */
        private val TAG = Regex("""<(?!/?[ib]>)[^>]*>|\{\\[^}]*\}""", RegexOption.IGNORE_CASE)

        /** Parses SubRip (.srt) text. Unreadable blocks are skipped rather than failing the file. */
        fun parseSrt(text: String): SubtitleCues {
            val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
            val out = ArrayList<SubtitleCue>()
            var i = 0
            while (i < lines.size) {
                val m = ARROW.find(lines[i])
                if (m == null) { i++; continue }
                val start = time(m.groupValues[1])
                val end = time(m.groupValues[2])
                i++
                val body = StringBuilder()
                while (i < lines.size && lines[i].isNotBlank()) {
                    // Blocks run together with no blank line: stop at the next block's number or timing.
                    if (ARROW.containsMatchIn(lines[i])) break
                    val line = lines[i].trim()
                    if (line.all(Char::isDigit) && i + 1 < lines.size && ARROW.containsMatchIn(lines[i + 1])) break
                    if (body.isNotEmpty()) body.append('\n')
                    body.append(line)
                    i++
                }
                val textOut = body.toString().replace(TAG, "").trim()
                if (start != null && end != null && end > start && textOut.isNotEmpty()) out += SubtitleCue(start, end, textOut)
            }
            return SubtitleCues(out)
        }

        private fun time(s: String): Long? {
            val m = TIME.matchEntire(s.trim()) ?: return null
            val (h, min, sec, frac) = m.destructured
            val ms = frac.padEnd(3, '0').toLong()
            return ((h.toLong() * 60 + min.toLong()) * 60 + sec.toLong()) * 1000 + ms
        }
    }
}

/** Languages offered for subtitles found online: OpenSubtitles' code and the name shown. */
enum class SubtitleLanguage(val code: String, val label: String) {
    ENGLISH("en", "English"),
    SPANISH("es", "Spanish"),
    FRENCH("fr", "French"),
    GERMAN("de", "German"),
    ITALIAN("it", "Italian"),
    PORTUGUESE("pt-PT", "Portuguese"),
    BRAZILIAN("pt-BR", "Portuguese (Brazil)"),
    DUTCH("nl", "Dutch"),
    POLISH("pl", "Polish"),
    SWEDISH("sv", "Swedish"),
    TURKISH("tr", "Turkish"),
    ARABIC("ar", "Arabic"),
    ;

    /** The two-letter language, as streams label their tracks ("pt" for both Portuguese). */
    val base: String get() = code.substringBefore('-').lowercase()

    /** Whether a stream's track labelled [language] (ISO 639-1 or -2) is in this language. */
    fun matches(language: String?): Boolean {
        val l = language?.lowercase() ?: return false
        return l == base || l.startsWith("$base-") || l in (ISO3[base] ?: emptySet())
    }

    companion object {
        val DEFAULT = ENGLISH
        fun of(code: String?): SubtitleLanguage = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: DEFAULT

        private val ISO3 = mapOf(
            "en" to setOf("eng"), "es" to setOf("spa"), "fr" to setOf("fre", "fra"), "de" to setOf("ger", "deu"),
            "it" to setOf("ita"), "pt" to setOf("por"), "nl" to setOf("dut", "nld"), "pl" to setOf("pol"),
            "sv" to setOf("swe"), "tr" to setOf("tur"), "ar" to setOf("ara"),
        )
    }
}
