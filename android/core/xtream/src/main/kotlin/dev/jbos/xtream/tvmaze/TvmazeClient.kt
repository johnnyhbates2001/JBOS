package dev.jbos.xtream.tvmaze

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** [imdb]: the show's IMDb id ("tt…") when TVmaze knows it, for looking up its skip times. */
data class TvmazeShow(val id: Long, val name: String, val premieredYear: Int?, val imdb: String? = null)

data class TvmazeEpisode(val season: Int, val number: Int, val name: String?, val airdate: String?)

/**
 * TVmaze's public episode lists (free, no key), used to spot missing episodes (TODO 49). Only a
 * show's title is sent: no account details, no viewing history.
 */
class TvmazeClient(private val http: OkHttpClient, private val baseUrl: String = "https://api.tvmaze.com") {

    /** The show best matching [title], preferring one that premiered in [year]; null if none. */
    suspend fun findShow(title: String, year: Int?): TvmazeShow? {
        val url = "$baseUrl/search/shows".toHttpUrl().newBuilder().addQueryParameter("q", title).build()
        val shows = get(url.toString())?.let(TvmazeParser::searchResults).orEmpty()
        if (shows.isEmpty()) return null
        return year?.let { y -> shows.firstOrNull { it.premieredYear == y } } ?: shows.first()
    }

    suspend fun episodes(showId: Long): List<TvmazeEpisode> =
        get("$baseUrl/shows/$showId/episodes")?.let(TvmazeParser::episodes).orEmpty()

    /** The body, or null on 404. Other failures throw. */
    private suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw java.io.IOException("TVmaze answered ${response.code}")
                else -> response.body?.string()
            }
        }
    }
}

object TvmazeParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun searchResults(body: String): List<TvmazeShow> =
        json.parseToJsonElement(body).jsonArray.mapNotNull { hit ->
            (hit as? JsonObject)?.get("show")?.jsonObject?.let(::show)
        }

    fun episodes(body: String): List<TvmazeEpisode> =
        (json.parseToJsonElement(body) as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val season = o["season"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val number = o["number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null // specials have none
            TvmazeEpisode(season, number, o.string("name"), o.string("airdate")?.takeIf { it.isNotBlank() })
        }

    private fun show(o: JsonObject): TvmazeShow? {
        val id = o["id"]?.jsonPrimitive?.longOrNull ?: return null
        val imdb = (o["externals"] as? JsonObject)?.string("imdb")?.takeIf { it.startsWith("tt") }
        return TvmazeShow(id, o.string("name") ?: return null, o.string("premiered")?.take(4)?.toIntOrNull(), imdb)
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
}
