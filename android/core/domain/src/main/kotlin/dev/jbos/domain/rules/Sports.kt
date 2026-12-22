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

        /** Every replay with one of the user's teams, newest first. */
        const val MY_TEAMS_ID = "${PREFIX}MYTEAMS"

        private const val TEAM_PREFIX = "${PREFIX}team:"

        /** The list of one of the user's teams, by its [teamKey]. */
        fun teamCategoryId(teamKey: String): String = TEAM_PREFIX + teamKey

        /** The team key behind a [teamCategoryId], else null. */
        fun teamKeyOf(categoryId: String?): String? = categoryId?.takeIf { it.startsWith(TEAM_PREFIX) }?.removePrefix(TEAM_PREFIX)

        /**
         * Who a team is, across spellings that differ only in case or accents, within one sport
         * (rugby's Newcastle isn't football's): "FOOTBALL:atletico madrid".
         */
        fun teamKey(sport: Sport, team: String): String = teamKeyOfPlain(sport, TitleNormalizer.normalize(team))

        /** As [teamKey], for a team name already normalized ([TitleNormalizer.normalize]). */
        fun teamKeyOfPlain(sport: Sport, plain: String): String =
            sport.name + ":" + (if (sport == FOOTBALL) footballAliases[plain] else null).orEmpty().ifEmpty { plain }

        /**
         * What to look for in the TV guide for a followed team: its name, and for football the other
         * ways a big club is written ("man utd", "spurs").
         */
        fun searchNames(teamKey: String): List<String> {
            val name = teamKey.substringAfter(':')
            val aliases = if (ofTeamKey(teamKey) == FOOTBALL) footballAliases.filterValues { it == name }.keys.filter { it.length >= 4 } else emptyList()
            val utd = if (Regex("""\bunited\b""").containsMatchIn(name)) listOf(name.replace(Regex("""\bunited\b"""), "utd")) else emptyList()
            return (listOf(name) + aliases + utd).filter { it.length >= 3 }.distinct()
        }

        // Big clubs the provider spells more than one way, to one name each.
        private val footballAliases = mapOf(
            "bayern munich" to "bayern munchen", "fc bayern munchen" to "bayern munchen", "fc bayern" to "bayern munchen", "bayern" to "bayern munchen",
            "inter" to "internazionale", "inter milan" to "internazionale", "fc internazionale" to "internazionale",
            "ac milan" to "milan", "as roma" to "roma", "ss lazio" to "lazio", "napoli" to "napoli", "ssc napoli" to "napoli",
            "paris saint germain" to "psg", "paris sg" to "psg", "paris st germain" to "psg",
            "atletico de madrid" to "atletico madrid", "athletic bilbao" to "athletic club", "fc barcelona" to "barcelona",
            "newcastle" to "newcastle united", "tottenham" to "tottenham hotspur", "spurs" to "tottenham hotspur",
            "man city" to "manchester city", "man utd" to "manchester united", "man united" to "manchester united", "manchester utd" to "manchester united",
            "wolves" to "wolverhampton wanderers", "wolverhampton" to "wolverhampton wanderers",
            "west ham" to "west ham united", "brighton" to "brighton hove albion", "brighton and hove albion" to "brighton hove albion",
            "nottm forest" to "nottingham forest", "leeds" to "leeds united", "leicester" to "leicester city",
            "borussia dortmund" to "borussia dortmund", "dortmund" to "borussia dortmund", "bvb" to "borussia dortmund",
            "leverkusen" to "bayer leverkusen", "rb leipzig" to "rb leipzig", "leipzig" to "rb leipzig",
            "marseille" to "olympique marseille", "olympique de marseille" to "olympique marseille",
            "lyon" to "olympique lyonnais", "olympique lyon" to "olympique lyonnais",
        )

        // "A vs B", "A vs. B", "A v B", "A at B", "A @ B", "A - B".
        private val sides = Regex("""\s+(?:vs\.?|v\.?|at|@|-|–)\s+""", RegexOption.IGNORE_CASE)
        private val ranking = Regex("""^(?:#?\d{1,2}\s+)""")
        private val bracketed = Regex("""\s*[(\[][^)\]]*[)\]]""")
        // Leftovers after a side's name: a half ("1H") or a stray day and month ("29.10").
        private val leftover = Regex("""\s+(?:[12]h|\d{1,2}[./]\d{1,2})$""", RegexOption.IGNORE_CASE)

        /**
         * The two sides of a match, from a title without its date ("Arsenal - Chelsea",
         * "20 Clemson Tigers at 4 Duke Blue Devils", "UFC 300: Pereira vs Hill"), or nothing when
         * it isn't one match between two ("WWE Raw", "Bundesliga - Highlights Show - Matchweek 10").
         */
        fun teams(title: String): List<String> {
            val plain = title.replace(bracketed, "").substringAfterLast(": ").trim()
            val parts = plain.split(sides)
            if (parts.size != 2) return emptyList()
            val names = parts.map { it.trim().trim('/', ' ').replace(ranking, "").replace(leftover, "").trim().trimEnd('.', ',').trim() }
            return if (names.all { n -> n.length in 2..40 && n.any { it.isLetter() } } &&
                !names[0].equals(names[1], ignoreCase = true)) names else emptyList()
        }

        fun isSportId(categoryId: String?): Boolean = categoryId != null && categoryId.startsWith(PREFIX)

        /** The sport behind a list id (null for [LATEST_ID] or anything else). */
        fun fromCategoryId(categoryId: String?): Sport? =
            if (isSportId(categoryId)) entries.firstOrNull { it.name == categoryId!!.removePrefix(PREFIX) } else null

        /** The sport a [teamKey] belongs to. */
        fun ofTeamKey(teamKey: String): Sport? = entries.firstOrNull { it.name == teamKey.substringBefore(':') }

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
            ofCategory(categoryName)?.let { return it }
            return named(padded(title)) ?: OTHER
        }

        /** The sport a category's name names, if any. */
        fun ofCategory(categoryName: String?): Sport? = categoryName?.let { named(padded(it)) }

        private fun named(padded: String): Sport? = entries.firstOrNull { it != OTHER && hasAny(padded, it.words) }

        private fun padded(text: String) = " " + TitleNormalizer.normalize(text) + " "
        private fun hasAny(padded: String, words: List<String>) = words.any { padded.contains(" $it ") }

        // "24.05.2026", "15/11/2024", "04.11.25" (day first; month first when the day can't be a month),
        // and "2024-11-15", "2025.10.02" (year first).
        private val dmy = Regex("""\(?(?<![\d.])(\d{1,2})[./](\d{1,2})[./](20\d{2}|\d{2})(?![\d.])\)?""")
        private val ymd = Regex("""\(?(?<![\d.])(20\d{2})[-.](\d{1,2})[-.](\d{1,2})(?![\d.])\)?""")
        private val spaces = Regex("""\s+""")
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
         * Goes up whenever [tidy] (or [teams], or [TitleNormalizer.normalize]) would tidy a name
         * differently: tidied names are kept between launches, and this says which are out of date.
         */
        const val TIDY_VERSION = 1

        /**
         * A replay's name tidied for the list, and the day it was played when the name says:
         * "SOC - Villarreal vs Atletico Madrid 24.05.2026" -> "Villarreal vs Atletico Madrid · 24 May 2026".
         * (Change what it gives and [TIDY_VERSION] must go up.)
         */
        fun tidy(name: String): SportTitle {
            val untagged = TitleDedupe.withoutTags(name)
            val found = findDate(untagged)
            val title = (if (found != null) untagged.removeRange(found.second) else untagged)
                .replace(spaces, " ").trim().trimEnd('-', '–', ':', ',').trim()
                .ifBlank { name.trim() }
            val date = found?.first ?: return SportTitle(title, null, teams(title))
            return SportTitle("$title · ${date.dayOfMonth} ${months[date.monthValue - 1]} ${date.year}", date.toEpochDay(), teams(title))
        }
    }
}

/** A sport replay's tidied [title], the day it was played ([epochDay]) and its two [teams], when its name says. */
data class SportTitle(val title: String, val epochDay: Long?, val teams: List<String> = emptyList())
