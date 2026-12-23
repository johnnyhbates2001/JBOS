package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.data.store.TraktSession
import dev.jbos.data.store.TraktStore
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.TraktMatch
import dev.jbos.xtream.trakt.ScrobbleAction
import dev.jbos.xtream.trakt.ScrobbleResult
import dev.jbos.xtream.trakt.ScrobbleTarget
import dev.jbos.xtream.trakt.TraktClient
import dev.jbos.xtream.trakt.TraktEpisodeRef
import dev.jbos.xtream.trakt.TraktWatch
import dev.jbos.xtream.trakt.TraktPlayback
import dev.jbos.xtream.trakt.TraktPoll
import dev.jbos.xtream.trakt.TraktTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel

/** Something being watched, as the provider names it. */
sealed interface WatchItem {
    /** [tmdbId]: TMDB's id when the film was surely matched there; it finds the film on Trakt exactly. */
    data class Movie(val name: String, val year: Int?, val tmdbId: Long? = null) : WatchItem
    /** [showTmdbId]: TMDB's id for the show, when surely matched there. */
    data class Episode(val seriesName: String, val seriesYear: Int?, val season: Int, val number: Int, val showTmdbId: Long? = null) : WatchItem
}

/** 👍 or 👎, sent to Trakt as a rating out of 10 ([rating]); Trakt's own ratings read back as one or the other. */
enum class Thumb(val rating: Int) {
    UP(8), DOWN(3);

    companion object {
        fun of(rating: Int): Thumb = if (rating >= 6) UP else DOWN
    }
}

/**
 * Ask for a 👍 / 👎 on [name] when the screen showing it ([kind] "movie" with the film's stream id,
 * or "show" with the series id, as [contentId]) is back in front, after the player.
 */
data class RatePrompt(val kind: String, val contentId: Long, val name: String, val year: Int?, val tmdbId: Long?)

/** Signing a profile in to Trakt. */
sealed interface TraktSignIn {
    data object Idle : TraktSignIn
    data object Starting : TraktSignIn
    /** Enter [code] at [url] (on a phone); it expires at [expiresAtMs]. */
    data class Waiting(val code: String, val url: String, val expiresAtMs: Long) : TraktSignIn
    data class Failed(val message: String) : TraktSignIn
}

/**
 * Trakt for each profile (TODO 26): sign-in, and telling Trakt what is being watched. Does
 * nothing without the app's Trakt client id ([client] null) or for a profile that isn't signed in.
 * Failures are logged and never get in the way of playback.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TraktRepository(
    private val profiles: ProfileRepository,
    private val store: TraktStore,
    private val client: TraktClient?,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    /** False when the build has no Trakt client id. */
    val available: Boolean get() = client != null

    /** The current profile's Trakt sign-in, or null. */
    val session: Flow<TraktSession?> = profiles.library.flatMapLatest { lib ->
        if (lib == null) flowOf(null) else store.session(lib.id)
    }

    /** The current profile's Trakt username ("" when signed in but unnamed), or null when not signed in. */
    val connectedAs: Flow<String?> = session.map { it?.let { s -> s.username.orEmpty() } }

    private val _signIn = MutableStateFlow<TraktSignIn>(TraktSignIn.Idle)
    val signIn: StateFlow<TraktSignIn> = _signIn.asStateFlow()
    private var signInJob: Job? = null

    /** Shows a code for the current profile and waits (up to its expiry) for it to be entered. */
    fun startSignIn() {
        val client = client ?: return
        signInJob?.cancel()
        _signIn.value = TraktSignIn.Starting
        signInJob = scope.launch {
            try {
                val libraryId = profiles.currentLibrary().id
                val code = client.deviceCode()
                val expiresAt = now() + code.expiresInSec * 1000L
                _signIn.value = TraktSignIn.Waiting(code.userCode, code.verificationUrl, expiresAt)
                JbosLog.i(TAG, "Showing a Trakt code; waiting for it to be entered")
                var interval = code.intervalSec * 1000L
                while (now() < expiresAt) {
                    pause(interval)
                    when (val poll = client.pollDeviceToken(code.deviceCode)) {
                        TraktPoll.Pending -> Unit
                        TraktPoll.SlowDown -> interval += 1000
                        TraktPoll.Denied -> { _signIn.value = TraktSignIn.Failed("Trakt sign-in was cancelled."); return@launch }
                        TraktPoll.Expired -> break
                        is TraktPoll.Done -> {
                            val name = runCatching { client.username(poll.tokens.accessToken) }.getOrNull()
                            store.save(libraryId, TraktSession(poll.tokens, name))
                            JbosLog.i(TAG, "Signed in to Trakt")
                            _signIn.value = TraktSignIn.Idle
                            return@launch
                        }
                    }
                }
                _signIn.value = TraktSignIn.Failed("The code expired. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Trakt sign-in failed", e)
                _signIn.value = TraktSignIn.Failed("Couldn't reach Trakt. Check the connection and try again.")
            }
        }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        _signIn.value = TraktSignIn.Idle
    }

    /** Signs the current profile out of Trakt (and tells Trakt to forget the sign-in). */
    suspend fun disconnect() {
        val libraryId = profiles.currentLibrary().id
        val session = store.session(libraryId).first()
        store.clear(libraryId)
        if (session != null) runCatching { client?.revoke(session.tokens.accessToken) }
        JbosLog.i(TAG, "Signed out of Trakt")
    }

    /** Forgets a deleted profile's sign-in. */
    suspend fun forget(libraryId: String) = store.clear(libraryId)

    // ---- Watching ----

    private var lastPostAt = 0L

    /** Events in the order they happened, sent one at a time. */
    private val events = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val sender: Job? = client?.let { scope.launch { for (event in events) event() } }

    fun scrobble(item: WatchItem, action: ScrobbleAction, progress: Double) = scrobble({ item }, action, progress)

    /**
     * Whose Trakt hears about what's watched now: the profile in use, and on Household (watching
     * together) everyone's own too, as they all watched it (owner's decision, 21 December 2026).
     */
    private suspend fun watchers(): List<String> {
        val library = profiles.currentLibrary()
        if (library.id != library.accountId) return listOf(library.id)
        val people = profiles.profiles.first().filter { !it.isHousehold }.map { dev.jbos.domain.rules.Profiles.libraryId(library.accountId, it.id) }
        return listOf(library.id) + people.filter { store.session(it).first() != null }
    }

    /**
     * Tells Trakt that [item] started, paused or stopped at [progress] percent, for the profile
     * in use now (on Household, everyone's Trakt). Events go in order, in the background; never throws.
     */
    fun scrobble(item: suspend () -> WatchItem?, action: ScrobbleAction, progress: Double) {
        val client = client ?: return
        events.trySend {
            val target = try {
                item()?.let { target(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't find that on Trakt", e)
                null
            }
            for (libraryId in watchers()) {
                try {
                    val token = accessToken(libraryId) ?: continue
                    target ?: continue
                    // Trakt allows one POST a second.
                    val wait = lastPostAt + POST_GAP_MS - now()
                    if (wait > 0) pause(wait)
                    val result = client.scrobble(token, action, target, progress).also { lastPostAt = now() }
                    when (result) {
                        ScrobbleResult.Ok -> JbosLog.i(TAG, "Told Trakt: ${action.name.lowercase()} at ${progress.toInt()} %")
                        ScrobbleResult.Duplicate -> JbosLog.i(TAG, "Trakt already had that")
                        ScrobbleResult.NotFound -> JbosLog.w(TAG, "Trakt didn't know that ${if (target is ScrobbleTarget.Movie) "film" else "episode"}")
                        ScrobbleResult.TooEarly -> JbosLog.i(TAG, "Too early for Trakt (under 1 %)")
                        ScrobbleResult.Unauthorized -> {
                            JbosLog.w(TAG, "Trakt refused the sign-in; signing this profile out")
                            store.clear(libraryId)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    JbosLog.w(TAG, "Couldn't tell Trakt", e)
                }
            }
        }
    }

    /**
     * What the current profile has paused part-way on Trakt (in any app), most recent first; null
     * when not signed in or Trakt can't be reached.
     */
    suspend fun paused(): List<TraktPlayback>? {
        val client = client ?: return null
        val libraryId = profiles.currentLibrary().id
        return try {
            val token = accessToken(libraryId) ?: return null
            client.playback(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: dev.jbos.xtream.trakt.TraktUnauthorizedException) {
            JbosLog.w(TAG, "Trakt refused the sign-in; signing this profile out")
            store.clear(libraryId)
            null
        } catch (e: Exception) {
            JbosLog.w(TAG, "Couldn't read what's paused on Trakt", e)
            null
        }
    }

    /**
     * Takes a film, or every episode of a show, off Trakt's paused list for the profile in use
     * now ([kind] "movie" or "show"), after any events still waiting to be sent. Never throws.
     */
    fun forgetProgress(kind: String, name: String, year: Int?, tmdbId: Long? = null) {
        val client = client ?: return
        events.trySend {
            try {
                val libraryId = profiles.currentLibrary().id
                val token = accessToken(libraryId) ?: return@trySend
                val traktId = find(kind, name, year, tmdbId)?.ids?.trakt ?: return@trySend
                val paused = client.playback(token).filter { p ->
                    (if (kind == "movie") p.movie else p.show)?.ids?.trakt == traktId
                }
                for (p in paused) client.removePlayback(token, p.id)
                if (paused.isNotEmpty()) JbosLog.i(TAG, "Took ${paused.size} paused item(s) off Trakt")
            } catch (e: CancellationException) {
                throw e
            } catch (e: dev.jbos.xtream.trakt.TraktUnauthorizedException) {
                JbosLog.w(TAG, "Trakt refused the sign-in; signing this profile out")
                runCatching { store.clear(profiles.currentLibrary().id) }
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't update Trakt", e)
            }
        }
    }

    /**
     * Runs [block] with a valid token for [libraryId] (the profile in use when null): null when
     * not signed in, or when Trakt can't be reached or refuses (a refused sign-in is dropped).
     */
    internal suspend fun <T> withToken(what: String, libraryId: String? = null, block: suspend (TraktClient, String) -> T): T? {
        val client = client ?: return null
        val lib = libraryId ?: profiles.currentLibrary().id
        return try {
            val token = accessToken(lib) ?: return null
            block(client, token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: dev.jbos.xtream.trakt.TraktUnauthorizedException) {
            JbosLog.w(TAG, "Trakt refused the sign-in; signing this profile out")
            store.clear(lib)
            null
        } catch (e: Exception) {
            JbosLog.w(TAG, "Couldn't $what", e)
            null
        }
    }

    /** Whether [libraryId] (the profile in use when null) is signed in to Trakt. */
    suspend fun isSignedIn(libraryId: String? = null): Boolean =
        client != null && store.session(libraryId ?: profiles.currentLibrary().id).first() != null

    // ---- History ----

    /** What the profile in use watched to the end, in any app, since [sinceMs], newest first; null when not signed in. */
    suspend fun recentlyWatched(sinceMs: Long, limit: Int = 100): List<TraktWatch>? =
        withToken("read what's been watched on Trakt") { c, t -> c.history(t, sinceMs, limit) }

    /** The episodes of a show watched to the end on Trakt: (season, number) to when; null when not signed in or not found. */
    suspend fun watchedEpisodes(seriesName: String, year: Int?, showTmdbId: Long?): Map<Pair<Int, Int>, Long>? {
        if (!isSignedIn()) return null
        val traktId = find("show", seriesName, year, showTmdbId)?.ids?.trakt ?: return null
        return withToken("read a show's progress on Trakt") { c, t -> c.showProgress(t, traktId) }
    }

    /** Ticks or unticks an episode on Trakt by hand, after any events still waiting to be sent. Never throws. */
    fun setEpisodeWatched(item: WatchItem.Episode, watched: Boolean) = setEpisodesWatched(listOf(item), watched)

    /**
     * Ticks or unticks several episodes (a season, or everything up to one) in one request per show
     * and profile, not one each: a long show would otherwise queue hundreds of posts, a second
     * apart, ahead of any scrobble. Never throws.
     */
    fun setEpisodesWatched(items: List<WatchItem.Episode>, watched: Boolean) {
        if (client == null || items.isEmpty()) return
        events.trySend {
            val shows = items.groupBy { Triple(it.seriesName, it.seriesYear, it.showTmdbId) }
            // On Household, everyone's history too.
            for (libraryId in watchers()) {
                withToken("update Trakt's history", libraryId) { c, t ->
                    val at = if (watched) now() else null
                    val refs = shows.flatMap { (key, eps) ->
                        val show = find("show", key.first, key.second, key.third) ?: return@flatMap emptyList()
                        eps.map { TraktEpisodeRef(show, it.season, it.number, at) }
                    }
                    if (refs.isEmpty()) return@withToken
                    val wait = lastPostAt + POST_GAP_MS - now()
                    if (wait > 0) pause(wait)
                    c.setEpisodesWatched(t, refs, add = watched)
                    lastPostAt = now()
                    val what = if (refs.size == 1) "an episode" else "${refs.size} episodes"
                    JbosLog.i(TAG, if (watched) "Ticked $what on Trakt" else "Unticked $what on Trakt")
                }
            }
        }
    }

    /**
     * A film marked watched (or not) by hand, from its page or a poster's menu: on Trakt too, as
     * episodes are. Watching one to the end needs no call (the scrobble does it). Never throws.
     */
    fun setMovieWatched(item: WatchItem.Movie, watched: Boolean) {
        if (client == null) return
        events.trySend {
            // On Household, everyone's history too.
            for (libraryId in watchers()) {
                withToken("update Trakt's history", libraryId) { c, t ->
                    val movie = find("movie", item.name, item.year, item.tmdbId) ?: return@withToken
                    val wait = lastPostAt + POST_GAP_MS - now()
                    if (wait > 0) pause(wait)
                    c.setMoviesWatched(t, listOf(movie), add = watched, watchedAtMs = now())
                    lastPostAt = now()
                    JbosLog.i(TAG, if (watched) "Ticked a film on Trakt" else "Unticked a film on Trakt")
                }
            }
        }
    }

    // ---- Ratings ----

    /** Each profile's ratings by kind: Trakt id to rating, and when they were read. */
    private val ratingCache = HashMap<String, Pair<Long, Map<Long, Int>>>()

    private suspend fun ratingsOf(libraryId: String, kind: String, fresh: Boolean = false): Map<Long, Int>? {
        val key = "$libraryId|$kind"
        synchronized(ratingCache) { ratingCache[key] }?.takeIf { !fresh && now() - it.first < RATINGS_FOR_MS }?.let { return it.second }
        val read = withToken("read ratings from Trakt", libraryId) { c, t ->
            c.ratings(t, kind).mapNotNull { r -> r.title.ids.trakt?.let { it to r.rating } }.toMap()
        } ?: return null
        synchronized(ratingCache) { ratingCache[key] = now() to read }
        return read
    }

    /** The profile in use's 👍 / 👎 for a film ([kind] "movie") or show ("show"); null when unrated or not signed in. */
    suspend fun thumbOf(kind: String, name: String, year: Int?, tmdbId: Long?): Thumb? {
        if (!isSignedIn()) return null
        val traktId = find(kind, name, year, tmdbId)?.ids?.trakt ?: return null
        return ratingsOf(profiles.currentLibrary().id, kind)?.get(traktId)?.let(Thumb::of)
    }

    /** Rates a film or show 👍 / 👎 for the profile in use, or takes the rating off ([thumb] null). Never throws. */
    fun rate(kind: String, name: String, year: Int?, tmdbId: Long?, thumb: Thumb?) {
        if (client == null) return
        events.trySend {
            val libraryId = profiles.currentLibrary().id
            withToken("send a rating to Trakt", libraryId) { c, t ->
                val title = find(kind, name, year, tmdbId) ?: return@withToken
                c.rate(t, kind, title, thumb?.rating)
                title.ids.trakt?.let { id ->
                    synchronized(ratingCache) {
                        val key = "$libraryId|$kind"
                        ratingCache[key]?.let { (at, map) -> ratingCache[key] = at to (if (thumb == null) map - id else map + (id to thumb.rating)) }
                    }
                }
                JbosLog.i(TAG, if (thumb == null) "Took a rating off Trakt" else "Rated a $kind on Trakt")
            }
        }
    }

    private val _ratePrompt = MutableStateFlow<RatePrompt?>(null)

    /** A 👍 / 👎 question waiting for its screen (TODO 26): set when the player closes, cleared once answered or skipped. */
    val ratePrompt: StateFlow<RatePrompt?> = _ratePrompt.asStateFlow()

    /** Asks for a rating of [prompt] once its screen is back, if the profile is signed in and hasn't rated it yet. */
    suspend fun askToRate(prompt: RatePrompt) {
        if (!isSignedIn()) return
        if (thumbOf(prompt.kind, prompt.name, prompt.year, prompt.tmdbId) != null) return
        _ratePrompt.value = prompt
    }

    fun clearRatePrompt() {
        _ratePrompt.value = null
    }

    /** A valid access token for [libraryId], refreshed when it is due to expire; null when not signed in. */
    private suspend fun accessToken(libraryId: String): String? {
        val client = client ?: return null
        val session = store.session(libraryId).first() ?: return null
        if (session.tokens.expiresAtMs - now() > REFRESH_BEFORE_MS) return session.tokens.accessToken
        val fresh = client.refresh(session.tokens.refreshToken)
        if (fresh == null) {
            JbosLog.w(TAG, "Trakt sign-in expired; signing this profile out")
            store.clear(libraryId)
            return null
        }
        store.save(libraryId, session.copy(tokens = fresh))
        JbosLog.i(TAG, "Renewed the Trakt sign-in")
        return fresh.accessToken
    }

    private suspend fun target(item: WatchItem): ScrobbleTarget? = when (item) {
        is WatchItem.Movie -> find("movie", item.name, item.year, item.tmdbId)?.let { ScrobbleTarget.Movie(it) }
        is WatchItem.Episode -> find("show", item.seriesName, item.seriesYear, item.showTmdbId)?.let { ScrobbleTarget.Episode(it, item.season, item.number) }
    }

    /**
     * Trakt's film or show for a provider title, remembered once found: by [tmdbId] when known
     * (exact), else by title and year.
     */
    suspend fun find(kind: String, name: String, year: Int?, tmdbId: Long? = null): TraktTitle? {
        val client = client ?: return null
        if (tmdbId != null && tmdbId > 0) {
            val idKey = "tmdb:$tmdbId"
            store.match(kind, idKey)?.let { cached ->
                if (cached.title != null) return cached.title
                if (now() - cached.checkedAtMs < RETRY_MISSES_AFTER_MS) return findByTitle(client, kind, name, year)
            }
            val byId = client.byTmdbId(kind, tmdbId)
            store.saveMatch(kind, idKey, byId, now())
            if (byId != null) {
                JbosLog.i(TAG, "Matched a $kind on Trakt by its TMDB id")
                return byId
            }
        }
        return findByTitle(client, kind, name, year)
    }

    private suspend fun findByTitle(client: TraktClient, kind: String, name: String, year: Int?): TraktTitle? {
        val title = TitleDedupe.plainTitle(name)
        val y = year ?: TitleNormalizer.extractYear(name)
        val key = "${TitleDedupe.key(name)}|${y ?: ""}"
        store.match(kind, key)?.let { cached ->
            if (cached.title != null || now() - cached.checkedAtMs < RETRY_MISSES_AFTER_MS) return cached.title
        }
        val hits = client.search(kind, title)
        val found = TraktMatch.pick(title, y, hits.map { it.title to it.year })?.let { hits[it] }
        store.saveMatch(kind, key, found, now())
        JbosLog.i(TAG, if (found != null) "Matched a $kind on Trakt" else "No sure match on Trakt for a $kind")
        return found
    }

    private companion object {
        const val TAG = "Trakt"
        const val POST_GAP_MS = 1_100L
        /** Renew the 7-day sign-in once it has less than a day left. */
        const val REFRESH_BEFORE_MS = 24 * 3600_000L
        /** Ratings are read again after this (a profile's own changes update them at once). */
        const val RATINGS_FOR_MS = 30 * 60_000L
        /** Titles Trakt didn't know are searched for again after this. */
        const val RETRY_MISSES_AFTER_MS = 14 * 24 * 3600_000L
    }
}
