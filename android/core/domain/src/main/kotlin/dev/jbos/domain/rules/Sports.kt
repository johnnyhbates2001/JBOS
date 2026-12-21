package dev.jbos.domain.rules

import java.time.LocalDate

/**
 * Sport replays (TODO 50): providers list recorded matches and events with the films ("SOC -
 * Villarreal vs Atletico Madrid 24.05.2026" in "SOCCER FOOTBALL", "EN - WWE Raw (01/07/2024)" in
 * "EN - WWE"). JBOS shows them in a Sport section of their own, by sport, newest first.
 *
 * Words are matched whole, on [TitleNormalizer.normalize]d text, in this order: the more specific
 * sport first ("american football" before "football").
 */
enum class Sport(val label: String, internal val words: List<String>) {
    AMERICAN_FOOTBALL("American football", listOf("american football", "nfl", "super bowl", "ncaaf")),
    FOOTBALL("Football", listOf("football", "fussball", "futbol", "calcio", "laliga", "la liga", "partidos", "fifa", "world cup", "premier league", "champions league", "bundesliga", "serie a", "ligue 1", "uefa")),
    BASKETBALL("Basketball", listOf("basketball", "nba", "euroleague", "wnba")),
    ICE_HOCKEY("Ice hockey", listOf("hockey", "nhl")),
    BASEBALL("Baseball", listOf("baseball", "mlb")),
    RUGBY("Rugby", listOf("rugby", "super rugby", "six nations", "nrl")),
    MOTORSPORT("Motorsport", listOf("formula 1", "f1", "motogp", "moto", "wrc", "rally", "nascar", "indycar", "grand prix")),
    FIGHTING("UFC & boxing", listOf("ufc", "boxing", "mma", "fight night", "bellator")),
    WRESTLING("Wrestling", listOf("wwe", "aew", "wrestling", "smackdown", "wrestlemania")),
    CYCLING("Cycling", listOf("cycling", "cyclisme", "giro", "tour de france", "vuelta", "vtt")),
    GOLF("Golf", listOf("golf", "pga", "ryder cup")),
    OTHER("Other sport", emptyList()),
    ;

    /** The Sport section's list for this sport. */
    val categoryId: String get() = "$PREFIX$name"

    companion object {
        private const val PREFIX = "jbos:sport:"

        /** Every sport replay, newest first. */
        const val LATEST_ID = "${PREFIX}LATEST"

        fun isSportId(categoryId: String?): Boolean = categoryId != null && categoryId.startsWith(PREFIX)

        /** The sport behind a list id (null for [LATEST_ID] or anything else). */
        fun fromCategoryId(categoryId: String?): Sport? =
            if (isSportId(categoryId)) entries.firstOrNull { it.name == categoryId!!.removePrefix(PREFIX) } else null

        // Words in a film category's name that make it a sport category.
        private val categoryWords = listOf(
            "soccer", "sport", "sports", "sportivo", "deportes", "esporte",
        ) + entries.flatMap { it.words }
        private const val ARABIC_SPORT = "رياض" // "رياضه", "رياضة": sport

        /** True when a provider film category holds sport ("SOCCER RUGBY", "EN - WWE", "DE - FUSSBALL"). */
        fun isSportCategory(name: String): Boolean {
            if (name.contains(ARABIC_SPORT)) return true
            return hasAny(padded(name), categoryWords)
        }

        /** Which sport a replay is: its category's name says when it names one, else its title. */
        fun of(categoryName: String?, title: String): Sport {
            categoryName?.let { c -> named(padded(c))?.let { return it } }
            return named(padded(title)) ?: OTHER
        }

        private fun named(padded: String): Sport? = entries.firstOrNull { it != OTHER && hasAny(padded, it.words) }

        private fun padded(text: String) = " " + TitleNormalizer.normalize(text) + " "
        private fun hasAny(padded: String, words: List<String>) = words.any { padded.contains(" $it ") }

        // "24.05.2026", "15/11/2024", "04.11.25" (day first; month first when the day can't be a month),
        // and "2024-11-15", "2025.10.02" (year first).
        private val dmy = Regex("""\(?(?<![\d.])(\d{1,2})[./](\d{1,2})[./](20\d{2}|\d{2})(?![\d.])\)?""")
        private val ymd = Regex("""\(?(?<![\d.])(20\d{2})[-.](\d{1,2})[-.](\d{1,2})(?![\d.])\)?""")
        private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

        private fun dateOrNull(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

        /** The date in [text] and where it is, or null. */
        private fun findDate(text: String): Pair<LocalDate, IntRange>? {
            ymd.find(text)?.let { m ->
                val (y, mo, d) = m.destructured
                dateOrNull(y.toInt(), mo.toInt(), d.toInt())?.let { return it to m.range }
            }
            dmy.find(text)?.let { m ->
                val (a, b, yRaw) = m.destructured
                val y = if (yRaw.length == 2) 2000 + yRaw.toInt() else yRaw.toInt()
                (dateOrNull(y, b.toInt(), a.toInt()) ?: dateOrNull(y, a.toInt(), b.toInt()))?.let { return it to m.range }
            }
            return null
        }

        /**
         * A replay's name tidied for the list, and the day it was played when the name says:
         * "SOC - Villarreal vs Atletico Madrid 24.05.2026" -> "Villarreal vs Atletico Madrid · 24 May 2026".
         */
        fun tidy(name: String): SportTitle {
            val untagged = TitleDedupe.withoutTags(name)
            val found = findDate(untagged)
            val title = (if (found != null) untagged.removeRange(found.second) else untagged)
                .replace(Regex("""\s+"""), " ").trim().trimEnd('-', '–', ':', ',').trim()
                .ifBlank { name.trim() }
            val date = found?.first ?: return SportTitle(title, null)
            return SportTitle("$title · ${date.dayOfMonth} ${months[date.monthValue - 1]} ${date.year}", date.toEpochDay())
        }
    }
}

/** A sport replay's tidied [title] and the day it was played ([epochDay]), when its name says. */
data class SportTitle(val title: String, val epochDay: Long?)
