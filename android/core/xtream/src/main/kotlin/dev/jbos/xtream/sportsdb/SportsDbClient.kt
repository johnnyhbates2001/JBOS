package dev.jbos.xtream.sportsdb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** A team as TheSportsDB knows it. */
data class SportsDbTeam(val id: String, val name: String, val sport: String?)

/** An upcoming match: its sides and kick-off (UTC epoch ms). */
data class SportsDbEvent(val home: String, val away: String, val kickoffMs: Long)

/**
 * Upcoming matches from TheSportsDB (thesportsdb.com), for kick-off times of the teams you follow.
 * Only a team's name, then its id, are sent. [key]: the free shared key unless one is bought.
 */
class SportsDbClient(
    private val http: OkHttpClient,
    private val key: String = FREE_KEY,
    private val baseUrl: String = "https://www.thesportsdb.com/api/v1/json",
) {
    /** Teams named [name]; empty when none. Failures throw. */
    suspend fun searchTeams(name: String): List<SportsDbTeam> = get("searchteams.php", "t", name)?.let(SportsDbParser::teams).orEmpty()

    /** The team's next matches; empty when none are listed. Failures throw. */
    suspend fun nextEvents(teamId: String): List<SportsDbEvent> = get("eventsnext.php", "id", teamId)?.let(SportsDbParser::events).orEmpty()

    private suspend fun get(path: String, param: String, value: String): String? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/$key/$path".toHttpUrl().newBuilder().addQueryParameter(param, value).build()
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw java.io.IOException("TheSportsDB answered ${response.code}")
                else -> response.body?.string()
            }
        }
    }

    companion object {
        /** TheSportsDB's free key, shared by everyone (about 30 requests a minute). */
        const val FREE_KEY = "123"
    }
}

object SportsDbParser {
    private val json = Json { ignoreUnknownKeys = true }

    private fun list(body: String, field: String): List<JsonObject> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyList()
        return (root[field] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    fun teams(body: String): List<SportsDbTeam> = list(body, "teams").mapNotNull { t ->
        SportsDbTeam(t.str("idTeam") ?: return@mapNotNull null, t.str("strTeam") ?: return@mapNotNull null, t.str("strSport"))
    }

    fun events(body: String): List<SportsDbEvent> = list(body, "events").mapNotNull { e ->
        val home = e.str("strHomeTeam") ?: return@mapNotNull null
        val away = e.str("strAwayTeam") ?: return@mapNotNull null
        val kickoff = kickoff(e) ?: return@mapNotNull null
        SportsDbEvent(home, away, kickoff)
    }

    /** "strTimestamp" (UTC, with or without an offset), else "dateEvent" and "strTime" (UTC). Null with no time of day. */
    private fun kickoff(e: JsonObject): Long? {
        e.str("strTimestamp")?.let { ts ->
            runCatching { return OffsetDateTime.parse(ts).toInstant().toEpochMilli() }
            runCatching { return LocalDateTime.parse(ts.take(19)).toInstant(ZoneOffset.UTC).toEpochMilli() }
        }
        val date = e.str("dateEvent")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val time = e.str("strTime")?.take(8)?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: return null
        if (time == LocalTime.MIDNIGHT) return null // "00:00:00" means not known yet
        return date.atTime(time).toInstant(ZoneOffset.UTC).toEpochMilli()
    }
}
