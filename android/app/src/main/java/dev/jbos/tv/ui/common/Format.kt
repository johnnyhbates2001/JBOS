package dev.jbos.tv.ui.common

import dev.jbos.data.repo.NotConfiguredException
import dev.jbos.xtream.XtreamException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

object Format {
    private val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    // The 24-hour clock, like every other time in the app ("22 Dec 2026, 16:02").
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault())

    fun date(epochSec: Long): String =
        dateFormatter.format(Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()))

    fun dateTime(epochMs: Long): String =
        dateTimeFormatter.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** Clock time of day: "21:30". */
    fun time(epochMs: Long): String = timeFormatter.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    private val weekdayFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())

    /** The day of [epochMs] relative to [nowMs]: null for today, else "Tomorrow", "Yesterday" or "Tue 22 Dec". */
    fun relativeDay(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String? {
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return when (day) {
            today -> null
            today.plusDays(1) -> "Tomorrow"
            today.minusDays(1) -> "Yesterday"
            else -> weekdayFormatter.format(day)
        }
    }

    /** "21:30 – 22:15" */
    fun timeRange(startMs: Long, stopMs: Long): String = "${time(startMs)} – ${time(stopMs)}"

    fun duration(secs: Int): String {
        val h = secs / 3600
        val m = (secs % 3600) / 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun count(n: Int): String = String.format(Locale.getDefault(), "%,d", n)

    /** "77 min left", "1 h 17 min left", "Less than a minute left". */
    fun timeLeft(positionMs: Long, durationMs: Long): String {
        val minutes = ((durationMs - positionMs).coerceAtLeast(0) + 59_999) / 60_000
        return when {
            minutes <= 1 && durationMs - positionMs < 60_000 -> "Less than a minute left"
            minutes < 60 -> "$minutes min left"
            minutes % 60 == 0L -> "${minutes / 60} h left"
            else -> "${minutes / 60} h ${minutes % 60} min left"
        }
    }

    /** Playback position: "4:05" or "1:02:15". */
    fun clock(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Turns any failure into a sentence a person on a sofa can act on. */
    fun error(t: Throwable): String = when (t) {
        is XtreamException.InvalidCredentials -> "The server rejected the username or password."
        is XtreamException.Network -> "Couldn't reach the server. Check the URL and your internet connection."
        is XtreamException.Http -> "The server responded with an error (HTTP ${t.code}). Try again later."
        is XtreamException.InvalidUrl -> "That server URL doesn't look right. Example: http://example.com:8080"
        is XtreamException.Parse -> t.message ?: "The server sent data JBOS couldn't read."
        is XtreamException.NotFound -> t.message ?: "Not found."
        is NotConfiguredException -> "No account is set up yet."
        else -> t.message ?: t.javaClass.simpleName
    }
}
