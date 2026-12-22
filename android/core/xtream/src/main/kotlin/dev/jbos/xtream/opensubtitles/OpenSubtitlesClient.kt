package dev.jbos.xtream.opensubtitles

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What to find subtitles for. Films: [tmdbId] or [imdbId] (numbers only), else [title] and
 * [year]. Episodes: the show's [tmdbId] or [imdbId] with [season] and [episode], else the show's
 * [title]. [movieHash]: the file's OpenSubtitles hash, for subtitles timed to this very copy.
 */
data class SubtitleQuery(
    val episode: Boolean,
    val tmdbId: Long? = null,
    val imdbId: Long? = null,
    val title: String? = null,
    val year: Int? = null,
    val season: Int? = null,
    val episodeNumber: Int? = null,
    val movieHash: String? = null,
)

/** One subtitle file OpenSubtitles offers. */
data class SubtitleFile(
    val fileId: Long,
    val language: String,
    val downloads: Int,
    val hearingImpaired: Boolean,
    val trusted: Boolean,
    /** Machine or AI translated: last resort. */
    val machineTranslated: Boolean,
    /** Only the foreign-language parts: no use as full subtitles. */
    val foreignPartsOnly: Boolean,
    /** Timed to a file with the same hash as ours. */
    val hashMatch: Boolean,
)

/** A signed-in OpenSubtitles session. [apiHost]: the host to use from now on (VIP accounts get their own). */
data class OpenSubtitlesLogin(val token: String, val apiHost: String?, val allowedDownloads: Int?)

/** The day's downloads are used up (until [resetTime], OpenSubtitles' wording). */
class SubtitleQuotaException(val resetTime: String?) : java.io.IOException("OpenSubtitles download limit reached")

/** The OpenSubtitles username or password was refused. */
class OpenSubtitlesLoginException : java.io.IOException("OpenSubtitles refused the username or password")

/**
 * OpenSubtitles.com's REST API, with the owner's API key. Only ids, a title and year, season and
 * episode numbers and the file's hash are sent; never the stream's address.
 */
class OpenSubtitlesClient(
    private val http: OkHttpClient,
    private val apiKey: String,
    private val userAgent: String,
    private val baseUrl: String = "https://api.opensubtitles.com/api/v1",
) {
    suspend fun login(username: String, password: String): OpenSubtitlesLogin = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("username", username); put("password", password) }.toString()
        http.newCall(request("$baseUrl/login").post(body.toRequestBody(JSON_TYPE)).build()).execute().use { response ->
            if (response.code == 401 || response.code == 400) throw OpenSubtitlesLoginException()
            if (!response.isSuccessful) throw java.io.IOException("OpenSubtitles answered ${response.code}")
            OpenSubtitlesParser.login(response.body?.string().orEmpty()) ?: throw java.io.IOException("OpenSubtitles sent no token")
        }
    }

    /** English (or [language]) subtitles for [query], unsorted. */
    suspend fun search(query: SubtitleQuery, language: String = "en", apiHost: String? = null): List<SubtitleFile> = withContext(Dispatchers.IO) {
        // OpenSubtitles wants the parameters in alphabetical order (it redirects otherwise).
        val params = sortedMapOf<String, String>()
        params["languages"] = language
        query.movieHash?.let { params["moviehash"] = it }
        if (query.episode) {
            params["type"] = "episode"
            query.season?.let { params["season_number"] = it.toString() }
            query.episodeNumber?.let { params["episode_number"] = it.toString() }
            when {
                query.tmdbId != null -> params["parent_tmdb_id"] = query.tmdbId.toString()
                query.imdbId != null -> params["parent_imdb_id"] = query.imdbId.toString()
                query.title != null -> params["query"] = query.title.lowercase()
            }
        } else {
            params["type"] = "movie"
            when {
                query.tmdbId != null -> params["tmdb_id"] = query.tmdbId.toString()
                query.imdbId != null -> params["imdb_id"] = query.imdbId.toString()
                query.title != null -> {
                    params["query"] = query.title.lowercase()
                    query.year?.let { params["year"] = it.toString() }
                }
            }
        }
        val url = "${api(apiHost)}/subtitles".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        http.newCall(request(url.toString()).get().build()).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("OpenSubtitles answered ${response.code}")
            OpenSubtitlesParser.files(response.body?.string().orEmpty())
        }
    }

    /** The file's text (SRT). Uses one of the day's downloads. [token]: the signed-in session, for its larger allowance. */
    suspend fun download(fileId: Long, token: String? = null, apiHost: String? = null): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("file_id", fileId); put("sub_format", "srt") }.toString()
        val link = http.newCall(
            request("${api(apiHost)}/download")
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .post(body.toRequestBody(JSON_TYPE)).build(),
        ).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (response.code == 406 || response.code == 429) throw SubtitleQuotaException(OpenSubtitlesParser.resetTime(text))
            if (response.code == 401) throw OpenSubtitlesLoginException()
            if (!response.isSuccessful) throw java.io.IOException("OpenSubtitles answered ${response.code}")
            OpenSubtitlesParser.link(text) ?: throw java.io.IOException("OpenSubtitles sent no link")
        }
        http.newCall(Request.Builder().url(link).header("User-Agent", userAgent).build()).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("Subtitle file answered ${response.code}")
            response.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun api(host: String?) = host?.takeIf { it.isNotBlank() }?.let { "https://$it/api/v1" } ?: baseUrl

    private fun request(url: String) = Request.Builder().url(url)
        .header("Api-Key", apiKey)
        .header("User-Agent", userAgent)
        .header("Accept", "application/json")

    private companion object {
        val JSON_TYPE = "application/json".toMediaType()
    }
}

object OpenSubtitlesParser {
    private val json = Json { ignoreUnknownKeys = true }

    private fun root(body: String) = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    private fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true

    fun files(body: String): List<SubtitleFile> =
        (root(body)?.get("data") as? JsonArray).orEmpty().flatMap { el ->
            val a = (el as? JsonObject)?.get("attributes") as? JsonObject ?: return@flatMap emptyList()
            val language = a.str("language") ?: return@flatMap emptyList()
            (a["files"] as? JsonArray).orEmpty().mapNotNull { f ->
                val id = ((f as? JsonObject)?.get("file_id") as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                SubtitleFile(
                    fileId = id,
                    language = language,
                    downloads = (a["download_count"] as? JsonPrimitive)?.intOrNull ?: 0,
                    hearingImpaired = a.bool("hearing_impaired"),
                    trusted = a.bool("from_trusted"),
                    machineTranslated = a.bool("machine_translated") || a.bool("ai_translated"),
                    foreignPartsOnly = a.bool("foreign_parts_only"),
                    hashMatch = a.bool("moviehash_match"),
                )
            }
        }

    fun login(body: String): OpenSubtitlesLogin? {
        val r = root(body) ?: return null
        val token = r.str("token") ?: return null
        val allowed = ((r["user"] as? JsonObject)?.get("allowed_downloads") as? JsonPrimitive)?.intOrNull
        return OpenSubtitlesLogin(token, r.str("base_url"), allowed)
    }

    fun link(body: String): String? = root(body)?.str("link")

    fun resetTime(body: String): String? = root(body)?.str("reset_time")

    /**
     * The file to use: full subtitles first (not only the foreign parts), then by a person rather
     * than a machine, then timed to this copy, then from a trusted uploader, then without
     * hearing-impaired notes, then the most downloaded.
     */
    fun best(files: List<SubtitleFile>): SubtitleFile? = files
        .filter { !it.foreignPartsOnly }
        .sortedWith(
            compareBy<SubtitleFile> { it.machineTranslated }
                .thenByDescending { it.hashMatch }
                .thenByDescending { it.trusted }
                .thenBy { it.hearingImpaired }
                .thenByDescending { it.downloads },
        )
        .firstOrNull()
}
