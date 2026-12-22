package dev.jbos.domain.rules

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** A match from a fixtures list: its two sides and when it kicks off. */
data class Fixture(val home: String, val away: String, val kickoffMs: Long)

/**
 * When a live match actually starts, as opposed to its programme (which often opens with half an
 * hour or more of build-up), and which guide listings are the same match on different channels.
 */
object Matches {
    // "Kick-off 4.30pm", "kick off at 20:00", "KO 3pm", "(K.O. 7.45)", "kick-off: 12.30".
    private val kickoff = Regex(
        """(?:kick[\s-]?off|\bk\.?o\.?)\s*(?:is\s+|at\s+|time\s*)?[:\-–]?\s*(\d{1,2})(?:[.:](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The kick-off the guide's [text] (description or title) mentions, within the programme
     * ([startMs] to [stopMs]); null when it says none, or a time outside the programme.
     * A time without am or pm is read whichever way falls in the programme.
     */
    fun kickoffFromText(text: String?, startMs: Long, stopMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (text.isNullOrBlank()) return null
        for (m in kickoff.findAll(text)) {
            val hour = m.groupValues[1].toInt()
            val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
            if (hour > 23 || minute > 59) continue
            val half = m.groupValues[3].lowercase().replace(".", "")
            val hours = when {
                half == "pm" && hour in 1..11 -> listOf(hour + 12)
                half == "pm" -> listOf(hour)
                half == "am" && hour == 12 -> listOf(0)
                half == "am" -> listOf(hour)
                hour in 1..11 -> listOf(hour, hour + 12)
                else -> listOf(hour)
            }
            val startDay = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate()
            for (day in listOf(startDay, startDay.plusDays(1))) {
                for (h in hours) {
                    val at = day.atTime(LocalTime.of(h, minute)).atZone(zone).toInstant().toEpochMilli()
                    if (at in startMs until stopMs) return at
                }
            }
        }
        return null
    }

    /** The match a listing shows, as its two sides' team keys (any order); null when the title isn't one match. */
    fun sidesOf(title: String, sport: Sport = Sport.FOOTBALL): Set<String>? {
        val sides = Sport.teams(stripLive(title))
        if (sides.size != 2) return null
        return sides.map { side(sport, it) }.toSet().takeIf { it.size == 2 }
    }

    /**
     * Whether two listings are the same event: the same two sides, or failing that the same title,
     * at overlapping times. (Each channel's coverage may start at a different time.)
     */
    fun sameEvent(aTitle: String, aStart: Long, aStop: Long, bTitle: String, bStart: Long, bStop: Long): Boolean {
        if (aStart >= bStop || bStart >= aStop) return false
        val a = sidesOf(aTitle)
        val b = sidesOf(bTitle)
        if (a != null && b != null) return a == b
        return TitleNormalizer.normalize(stripLive(aTitle)) == TitleNormalizer.normalize(stripLive(bTitle))
    }

    /**
     * The kick-off of the [fixtures] match a listing shows: the same two sides ([sport]'s teams),
     * kicking off within the programme (or just before it, when the coverage starts late).
     */
    fun kickoffFromFixtures(title: String, startMs: Long, stopMs: Long, fixtures: List<Fixture>, sport: Sport): Long? {
        val sides = sidesOf(title, sport) ?: return null
        return fixtures.firstOrNull { f ->
            setOf(side(sport, f.home), side(sport, f.away)) == sides &&
                f.kickoffMs in (startMs - LATE_COVERAGE_MS) until stopMs
        }?.kickoffMs
    }

    // One side's name however it is written: "Man Utd", "Manchester United FC" and "manchester united" are one.
    private val clubWords = Regex("""\b(?:a?fc|cf)\b""")
    private fun side(sport: Sport, name: String): String {
        val plain = TitleNormalizer.normalize(name).replace(Regex("""\butd\b"""), "united").replace(clubWords, " ").replace(Regex("""\s+"""), " ").trim()
        return Sport.teamKey(sport, plain)
    }

    // "Live: ", "LIVE ", "Live Premier League: " in front of the title.
    private val livePrefix = Regex("""^\s*live\b[\s:\-–]*""", RegexOption.IGNORE_CASE)
    private fun stripLive(title: String) = title.replace(livePrefix, "")

    private const val LATE_COVERAGE_MS = 15 * 60 * 1000L
}
