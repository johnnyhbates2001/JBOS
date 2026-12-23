package dev.jbos.xtream.trakt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant

/** A film or show's ids on Trakt. Any one is enough to name it. */
data class TraktIds(val trakt: Long? = null, val slug: String? = null, val imdb: String? = null, val tmdb: Long? = null)

/** A film or show as Trakt names it. */
data class TraktTitle(val title: String, val year: Int?, val ids: TraktIds)

/** Step one of signing in: show [userCode] and [verificationUrl], then poll with [deviceCode]. */
data class TraktDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresInSec: Int,
    val intervalSec: Int,
)

data class TraktTokens(val accessToken: String, val refreshToken: String, val expiresAtMs: Long)

/** What a poll of the device token said. */
sealed interface TraktPoll {
    /** The person hasn't entered the code yet. */
    data object Pending : TraktPoll
    /** Polling too fast: wait longer. */
    data object SlowDown : TraktPoll
    /** The code expired (or was already used): start again. */
    data object Expired : TraktPoll
    /** The person said no. */
    data object Denied : TraktPoll
    data class Done(val tokens: TraktTokens) : TraktPoll
}

enum class ScrobbleAction(val path: String) { START("start"), PAUSE("pause"), STOP("stop") }

/** What is being watched. */
sealed interface ScrobbleTarget {
    data class Movie(val movie: TraktTitle) : ScrobbleTarget
    data class Episode(val show: TraktTitle, val season: Int, val number: Int) : ScrobbleTarget
}

sealed interface ScrobbleResult {
    data object Ok : ScrobbleResult
    /** Trakt had just recorded it, so it ignored the repeat. */
    data object Duplicate : ScrobbleResult
    /** The sign-in is no longer valid. */
    data object Unauthorized : ScrobbleResult
    /** Trakt doesn't know that film or episode. */
    data object NotFound : ScrobbleResult
    /** Under 1 %: Trakt ignores it. */
    data object TooEarly : ScrobbleResult
}

/** Something part-watched on Trakt (in any app): [progress] is a percentage. */
data class TraktPlayback(
    val id: Long,
    val progress: Double,
    val pausedAtMs: Long,
    val movie: TraktTitle?,
    val show: TraktTitle?,
    val season: Int?,
    val number: Int?,
    /** The film's or episode's length in minutes, when Trakt knows it. */
    val runtimeMin: Int? = null,
)

/** Something watched to the end, in any app: a film, or an episode of [show]. */
data class TraktWatch(
    val watchedAtMs: Long,
    val movie: TraktTitle?,
    val show: TraktTitle?,
    val season: Int?,
    val number: Int?,
)

/** An episode, by show, season and number, for adding to or taking off the watched history. */
data class TraktEpisodeRef(val show: TraktTitle, val season: Int, val number: Int, val watchedAtMs: Long? = null)

/** A rating the person gave on Trakt, 1 to 10. */
data class TraktRating(val title: TraktTitle, val rating: Int, val ratedAtMs: Long)

/** The sign-in was refused or has expired: sign in again. */
class TraktUnauthorizedException : java.io.IOException("Trakt sign-in is no longer valid")

/**
 * Trakt (trakt.tv), TODO 26. Signing in uses the device code flow: the TV shows a code, the
 * person enters it on their phone. Only the app's client id is needed (no secret).
 *
 * What is sent: titles, years and Trakt/IMDb/TMDB ids of what is watched, and how far through it
 * is. Never the IPTV account, server or channel names.
 */
class TraktClient(
    private val http: OkHttpClient,
    private val clientId: String,
    private val apiUrl: String = "https://api.trakt.tv",
    private val authUrl: String = "https://auth.trakt.tv",
    private val userAgent: String = "JBOS",
    private val now: () -> Long = System::currentTimeMillis,
) {
    // ---- Signing in ----

    suspend fun deviceCode(): TraktDeviceCode {
        val o = post("$authUrl/oauth/device/code", buildJsonObject { put("client_id", clientId) }, token = null)
            .also { if (it.code != 200) throw java.io.IOException("Trakt answered ${it.code}") }
            .json()
        return TraktDeviceCode(
            deviceCode = o.string("device_code") ?: throw java.io.IOException("No device code"),
            userCode = o.string("user_code") ?: throw java.io.IOException("No user code"),
            verificationUrl = o.string("verification_url") ?: "https://trakt.tv/activate",
            expiresInSec = o.int("expires_in") ?: 600,
            intervalSec = o.int("interval") ?: 5,
        )
    }

    suspend fun pollDeviceToken(deviceCode: String): TraktPoll {
        val r = post("$authUrl/oauth/device/token", buildJsonObject { put("code", deviceCode); put("client_id", clientId) }, token = null)
        return when (r.code) {
            200 -> TraktPoll.Done(tokens(r.json()))
            400 -> TraktPoll.Pending
            429 -> TraktPoll.SlowDown
            418 -> TraktPoll.Denied
            404, 409, 410 -> TraktPoll.Expired
            else -> throw java.io.IOException("Trakt answered ${r.code}")
        }
    }

    /** New tokens (the old refresh token stops working), or null when the sign-in has gone. */
    suspend fun refresh(refreshToken: String): TraktTokens? {
        val body = buildJsonObject {
            put("refresh_token", refreshToken)
            put("client_id", clientId)
            put("grant_type", "refresh_token")
            put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob")
        }
        val r = post("$authUrl/oauth/token", body, token = null)
        return when (r.code) {
            200 -> tokens(r.json())
            400, 401 -> null
            else -> throw java.io.IOException("Trakt answered ${r.code}")
        }
    }

    suspend fun revoke(accessToken: String) {
        post("$authUrl/oauth/revoke", buildJsonObject { put("token", accessToken); put("client_id", clientId) }, token = null)
    }

    /** The signed-in person's Trakt username. */
    suspend fun username(token: String): String? =
        (get("$apiUrl/users/settings", token) as? JsonObject)?.obj("user")?.string("username")

    // ---- Looking things up ----

    /** Films ([type] "movie") or shows ("show") matching [query], best first. */
    suspend fun search(type: String, query: String, limit: Int = 10): List<TraktTitle> {
        val url = "$apiUrl/search/$type".toHttpUrl().newBuilder()
            .addQueryParameter("query", query).addQueryParameter("limit", limit.toString()).build()
        return (get(url.toString(), token = null) as? JsonArray).orEmpty().mapNotNull { hit ->
            (hit as? JsonObject)?.obj(type)?.let(::title)
        }
    }

    /** The film ([type] "movie") or show ("show") with TMDB id [tmdbId], or null. */
    suspend fun byTmdbId(type: String, tmdbId: Long): TraktTitle? {
        val url = "$apiUrl/search/tmdb/$tmdbId".toHttpUrl().newBuilder().addQueryParameter("type", type).build()
        return (get(url.toString(), token = null) as? JsonArray).orEmpty()
            .firstNotNullOfOrNull { hit -> (hit as? JsonObject)?.obj(type)?.let(::title) }
    }

    // ---- Watching ----

    /** Reports playback starting, pausing or stopping at [progress] percent. */
    suspend fun scrobble(token: String, action: ScrobbleAction, target: ScrobbleTarget, progress: Double): ScrobbleResult {
        val body = buildJsonObject {
            put("progress", progress.coerceIn(0.0, 100.0))
            when (target) {
                is ScrobbleTarget.Movie -> put("movie", titleJson(target.movie))
                is ScrobbleTarget.Episode -> {
                    put("show", titleJson(target.show))
                    put("episode", buildJsonObject { put("season", target.season); put("number", target.number) })
                }
            }
        }
        val r = post("$apiUrl/scrobble/${action.path}", body, token)
        return when (r.code) {
            200, 201 -> ScrobbleResult.Ok
            409 -> ScrobbleResult.Duplicate
            401, 403 -> ScrobbleResult.Unauthorized
            404 -> ScrobbleResult.NotFound
            422 -> ScrobbleResult.TooEarly
            else -> throw java.io.IOException("Trakt answered ${r.code}")
        }
    }

    /** Films and episodes paused part-way, in any app, most recent first. */
    suspend fun playback(token: String): List<TraktPlayback> =
        (get("$apiUrl/sync/playback?extended=full", token) as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val episode = o.obj("episode")
            TraktPlayback(
                id = o.long("id") ?: return@mapNotNull null,
                progress = o["progress"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null,
                pausedAtMs = o.string("paused_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0,
                movie = o.obj("movie")?.let(::title),
                show = o.obj("show")?.let(::title),
                season = episode?.int("season"),
                number = episode?.int("number"),
                runtimeMin = (episode ?: o.obj("movie"))?.int("runtime")?.takeIf { it > 0 },
            )
        }

    /** Takes a paused item ([TraktPlayback.id]) off Trakt's list. Already gone counts as done. */
    suspend fun removePlayback(token: String, id: Long) = withContext(Dispatchers.IO) {
        http.newCall(request("$apiUrl/sync/playback/$id", token).delete().build()).execute().use { r ->
            when {
                r.code == 401 -> throw TraktUnauthorizedException()
                r.isSuccessful || r.code == 404 -> Unit
                else -> throw java.io.IOException("Trakt answered ${r.code}")
            }
        }
    }

    // ---- History (TODO 26) ----

    /**
     * What was watched to the end, in any app, newest first: films and episodes since [sinceMs]
     * (all when null), at most [limit].
     */
    suspend fun history(token: String, sinceMs: Long?, limit: Int = 100): List<TraktWatch> {
        val url = "$apiUrl/sync/history".toHttpUrl().newBuilder().addQueryParameter("limit", limit.toString())
            .apply { if (sinceMs != null) addQueryParameter("start_at", Instant.ofEpochMilli(sinceMs).toString()) }.build()
        return (get(url.toString(), token) as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val episode = o.obj("episode")
            TraktWatch(
                watchedAtMs = o.string("watched_at")?.let(::instantMs) ?: return@mapNotNull null,
                movie = o.obj("movie")?.let(::title),
                show = o.obj("show")?.let(::title),
                season = episode?.int("season"),
                number = episode?.int("number"),
            )
        }
    }

    /** The episodes of the show [traktId] watched to the end: (season, number) to when last watched. */
    suspend fun showProgress(token: String, traktId: Long): Map<Pair<Int, Int>, Long> {
        val o = get("$apiUrl/shows/$traktId/progress/watched?hidden=false&specials=false", token) as? JsonObject ?: return emptyMap()
        val out = HashMap<Pair<Int, Int>, Long>()
        (o["seasons"] as? JsonArray).orEmpty().forEach { s ->
            val season = (s as? JsonObject)?.int("number") ?: return@forEach
            (s["episodes"] as? JsonArray).orEmpty().forEach { e ->
                val ep = e as? JsonObject ?: return@forEach
                val completed = (ep["completed"] as? JsonPrimitive)?.content == "true"
                val number = ep.int("number")
                if (completed && number != null) out[season to number] = ep.string("last_watched_at")?.let(::instantMs) ?: 0L
            }
        }
        return out
    }

    /** Adds episodes to the watched history ([add]), or takes them off. */
    suspend fun setEpisodesWatched(token: String, episodes: List<TraktEpisodeRef>, add: Boolean) {
        if (episodes.isEmpty()) return
        val body = buildJsonObject {
            put("shows", buildJsonArray {
                episodes.groupBy { it.show }.forEach { (show, eps) ->
                    add(buildJsonObject {
                        titleFields(show)
                        put("seasons", buildJsonArray {
                            eps.groupBy { it.season }.forEach { (season, inSeason) ->
                                add(buildJsonObject {
                                    put("number", season)
                                    put("episodes", buildJsonArray {
                                        inSeason.forEach { e ->
                                            add(buildJsonObject {
                                                put("number", e.number)
                                                e.watchedAtMs?.let { put("watched_at", Instant.ofEpochMilli(it).toString()) }
                                            })
                                        }
                                    })
                                })
                            }
                        })
                    })
                }
            })
        }
        check(post("$apiUrl/sync/history" + if (add) "" else "/remove", body, token))
    }

    // ---- Ratings ----

    /** The person's ratings of films ([type] "movie") or shows ("show"). */
    suspend fun ratings(token: String, type: String): List<TraktRating> =
        (get("$apiUrl/sync/ratings/${type}s", token) as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            TraktRating(
                title = o.obj(type)?.let(::title) ?: return@mapNotNull null,
                rating = o.int("rating") ?: return@mapNotNull null,
                ratedAtMs = o.string("rated_at")?.let(::instantMs) ?: 0L,
            )
        }

    /** Adds films to the watched history at [watchedAtMs] ([add]), or takes all their plays off. */
    suspend fun setMoviesWatched(token: String, movies: List<TraktTitle>, add: Boolean, watchedAtMs: Long? = null) {
        if (movies.isEmpty()) return
        val body = buildJsonObject {
            put("movies", buildJsonArray {
                movies.forEach { m ->
                    add(buildJsonObject {
                        titleFields(m)
                        if (add && watchedAtMs != null) put("watched_at", Instant.ofEpochMilli(watchedAtMs).toString())
                    })
                }
            })
        }
        check(post("$apiUrl/sync/history" + if (add) "" else "/remove", body, token))
    }

    /** Rates a film ([type] "movie") or show ("show") 1 to 10, or takes the rating off ([rating] null). */
    suspend fun rate(token: String, type: String, title: TraktTitle, rating: Int?) {
        val body = buildJsonObject {
            put("${type}s", buildJsonArray {
                add(buildJsonObject {
                    titleFields(title)
                    if (rating != null) put("rating", rating.coerceIn(1, 10))
                })
            })
        }
        check(post("$apiUrl/sync/ratings" + if (rating == null) "/remove" else "", body, token))
    }

    // ---- Recommendations ----

    /** Trakt's films ([type] "movie") or shows ("show") for the person, best first; it leaves out what they've watched. */
    suspend fun recommendations(token: String, type: String, limit: Int = 100): List<TraktTitle> =
        (get("$apiUrl/recommendations/${type}s?limit=$limit&ignore_collected=false&ignore_watchlisted=false", token) as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::title) }

    /** Films ([type] "movie") or shows ("show") like the one with Trakt id [traktId]. */
    suspend fun related(type: String, traktId: Long, limit: Int = 10): List<TraktTitle> =
        (get("$apiUrl/${type}s/$traktId/related?limit=$limit", token = null) as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::title) }

    /** Every film ([type] "movie") or show ("show") the person has watched (a show: any episode). */
    suspend fun watched(token: String, type: String): List<TraktTitle> =
        (get("$apiUrl/sync/watched/${type}s" + if (type == "show") "?extended=noseasons" else "", token) as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.obj(type)?.let(::title) }

    // ---- Plumbing ----

    /** Throws unless a write was accepted ([TraktUnauthorizedException] when the sign-in was refused). */
    private fun check(r: Reply) {
        if (r.code == 401 || r.code == 403) throw TraktUnauthorizedException()
        if (r.code !in 200..299) throw java.io.IOException("Trakt answered ${r.code}")
    }

    private fun instantMs(text: String): Long? = runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()

    private fun kotlinx.serialization.json.JsonObjectBuilder.titleFields(t: TraktTitle) {
        put("title", t.title)
        t.year?.let { put("year", it) }
        put("ids", buildJsonObject {
            t.ids.trakt?.let { put("trakt", it) }
            t.ids.slug?.let { put("slug", it) }
            t.ids.imdb?.let { put("imdb", it) }
            t.ids.tmdb?.let { put("tmdb", it) }
        })
    }

    private class Reply(val code: Int, val body: String) {
        fun json(): JsonObject = runCatching { JSON.parseToJsonElement(body) as JsonObject }
            .getOrElse { throw java.io.IOException("Trakt sent something unreadable") }
    }

    private fun request(url: String, token: String?) = Request.Builder().url(url)
        .header("Content-Type", "application/json")
        .header("trakt-api-version", "2")
        .header("trakt-api-key", clientId)
        .header("User-Agent", userAgent)
        .apply { if (token != null) header("Authorization", "Bearer $token") }

    private suspend fun post(url: String, body: JsonObject, token: String?): Reply = withContext(Dispatchers.IO) {
        val req = request(url, token).post(body.toString().toRequestBody(JSON_TYPE)).build()
        http.newCall(req).execute().use { Reply(it.code, it.body?.string().orEmpty()) }
    }

    /** The parsed body; null on 404. A refused sign-in throws [TraktUnauthorizedException]. */
    private suspend fun get(url: String, token: String?): JsonElement? = withContext(Dispatchers.IO) {
        http.newCall(request(url, token).get().build()).execute().use { r ->
            when {
                r.code == 404 -> null
                r.code == 401 -> throw TraktUnauthorizedException()
                !r.isSuccessful -> throw java.io.IOException("Trakt answered ${r.code}")
                else -> runCatching { JSON.parseToJsonElement(r.body?.string().orEmpty()) }.getOrNull()
            }
        }
    }

    private fun tokens(o: JsonObject): TraktTokens {
        val createdSec = o.long("created_at") ?: (now() / 1000)
        val expiresIn = o.long("expires_in") ?: SEVEN_DAYS_SEC
        return TraktTokens(
            accessToken = o.string("access_token") ?: throw java.io.IOException("No access token"),
            refreshToken = o.string("refresh_token") ?: throw java.io.IOException("No refresh token"),
            expiresAtMs = (createdSec + expiresIn) * 1000,
        )
    }

    private fun title(o: JsonObject): TraktTitle? {
        val ids = o.obj("ids") ?: JsonObject(emptyMap())
        return TraktTitle(
            title = o.string("title") ?: return null,
            year = o.int("year"),
            ids = TraktIds(ids.long("trakt"), ids.string("slug"), ids.string("imdb"), ids.long("tmdb")),
        )
    }

    private fun titleJson(t: TraktTitle) = buildJsonObject {
        put("title", t.title)
        t.year?.let { put("year", it) }
        put("ids", buildJsonObject {
            t.ids.trakt?.let { put("trakt", it) }
            t.ids.slug?.let { put("slug", it) }
            t.ids.imdb?.let { put("imdb", it) }
            t.ids.tmdb?.let { put("tmdb", it) }
        })
    }

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
        val JSON_TYPE = "application/json".toMediaType()
        const val SEVEN_DAYS_SEC = 7 * 24 * 3600L

        fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
        fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull
        fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    }
}
