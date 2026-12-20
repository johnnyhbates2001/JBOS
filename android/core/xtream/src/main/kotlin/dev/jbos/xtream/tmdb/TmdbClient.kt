package dev.jbos.xtream.tmdb

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * TMDB film search, for a film's genres (TODO 43). Only the title and year are sent, with the
 * owner's own key: a v3 API key goes in the query, a v4 read token in an Authorization header.
 */
class TmdbClient(
    private val http: OkHttpClient,
    private val key: String,
    private val baseUrl: String = "https://api.themoviedb.org/3",
) {
    /** TMDB's genre ids of the best match for [title] ([year] when known), or null when nothing matches. */
    suspend fun movieGenreIds(title: String, year: Int?): List<Int>? = withContext(Dispatchers.IO) {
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
            TmdbParser.firstGenreIds(response.body?.string().orEmpty())
        }
    }

    // v4 read tokens are long JWTs; v3 keys are 32 hex characters.
    private val isReadToken get() = key.length > 40
}

/** TMDB asked us to slow down. */
class TmdbBusyException : java.io.IOException("TMDB rate limit")

object TmdbParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun firstGenreIds(body: String): List<Int>? {
        val results = (json.parseToJsonElement(body) as? JsonObject)?.get("results")?.jsonArray ?: return null
        val first = results.firstOrNull()?.jsonObject ?: return null
        return first["genre_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
    }
}
