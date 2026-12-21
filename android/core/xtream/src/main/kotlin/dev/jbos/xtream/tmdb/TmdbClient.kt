package dev.jbos.xtream.tmdb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** A film in TMDB's search results. */
data class TmdbMovie(
    val id: Long,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val genreIds: List<Int>,
    /** TMDB's popularity score: higher is more popular right now. */
    val popularity: Double?,
)

/**
 * TMDB film search, for a film's genres, id and popularity (TODO 43, 26). Only the title and year are sent, with the
 * owner's own key: a v3 API key goes in the query, a v4 read token in an Authorization header.
 */
class TmdbClient(
    private val http: OkHttpClient,
    private val key: String,
    private val baseUrl: String = "https://api.themoviedb.org/3",
) {
    /** Films matching [title] ([year] when known), best first; empty when nothing matches. */
    suspend fun searchMovies(title: String, year: Int?): List<TmdbMovie> = withContext(Dispatchers.IO) {
        val url = "$baseUrl/search/movie".toHttpUrl().newBuilder()
            .addQueryParameter("query", title)
            .addQueryParameter("include_adult", "false")
            .apply { if (year != null) addQueryParameter("year", year.toString()) }
            .apply { if (!isReadToken) addQueryParameter("api_key", key) }
            .build()
        val request = Request.Builder().url(url).apply { if (isReadToken) header("Authorization", "Bearer $key") }.build()
        http.newCall(request).execute().use { response ->
            if (response.code == 429) throw TmdbBusyException()
            if (!response.isSuccessful) throw java.io.IOException("TMDB answered ${response.code}")
            TmdbParser.movies(response.body?.string().orEmpty())
        }
    }

    // v4 read tokens are long JWTs; v3 keys are 32 hex characters.
    private val isReadToken get() = key.length > 40
}

/** TMDB asked us to slow down. */
class TmdbBusyException : java.io.IOException("TMDB rate limit")

object TmdbParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun movies(body: String): List<TmdbMovie> {
        val results = (json.parseToJsonElement(body) as? JsonObject)?.get("results")?.jsonArray ?: return emptyList()
        return results.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
            TmdbMovie(
                id = (o["id"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null,
                title = str("title") ?: return@mapNotNull null,
                originalTitle = str("original_title"),
                year = str("release_date")?.take(4)?.toIntOrNull(),
                genreIds = (o["genre_ids"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty(),
                popularity = (o["popularity"] as? JsonPrimitive)?.doubleOrNull,
            )
        }
    }
}
