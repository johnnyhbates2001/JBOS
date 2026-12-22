package dev.jbos.xtream.introdb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * IntroDB's community-timed intros, recaps and end credits for an episode (free, no key; data
 * under the ODbL). Only the show's IMDb id and the season and episode numbers are sent.
 */
class IntroDbClient(private val http: OkHttpClient, private val baseUrl: String = "https://api.introdb.app") {

    /** The episode's segments; null when IntroDB has nothing for it. Failures throw. */
    suspend fun segments(imdbId: String, season: Int, episode: Int): EpisodeSegments? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/segments".toHttpUrl().newBuilder()
            .addQueryParameter("imdb_id", imdbId)
            .addQueryParameter("season", season.toString())
            .addQueryParameter("episode", episode.toString())
            .build()
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            when {
                response.code == 404 || response.code == 400 -> null // unknown show or season
                !response.isSuccessful -> throw java.io.IOException("IntroDB answered ${response.code}")
                else -> IntroDbParser.segments(response.body?.string().orEmpty())
            }
        }
    }
}

object IntroDbParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** Null when the answer has nothing usable (no segment timed, none confirmed absent). */
    fun segments(body: String): EpisodeSegments? {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
        fun segment(key: String): Segment? {
            val o = root[key] as? JsonObject ?: return null
            val start = (o["start_ms"] as? JsonPrimitive)?.longOrNull ?: return null
            val end = (o["end_ms"] as? JsonPrimitive)?.longOrNull
            return if (end != null && end <= start) null else Segment(start, end)
        }
        fun flag(key: String) = (root[key] as? JsonPrimitive)?.booleanOrNull == true
        val result = EpisodeSegments(
            intro = segment("intro"),
            recap = segment("recap"),
            credits = segment("outro"),
            noIntro = flag("no_intro"),
            noRecap = flag("no_recap"),
        )
        return result.takeIf { it.intro != null || it.recap != null || it.credits != null || it.noIntro || it.noRecap }
    }
}

/** A timed part of an episode, in ms from its start; [endMs] null means it runs to the end. */
data class Segment(val startMs: Long, val endMs: Long?)

/** What IntroDB knows about one episode. [noIntro]/[noRecap]: confirmed to have none. */
data class EpisodeSegments(
    val intro: Segment? = null,
    val recap: Segment? = null,
    val credits: Segment? = null,
    val noIntro: Boolean = false,
    val noRecap: Boolean = false,
)
