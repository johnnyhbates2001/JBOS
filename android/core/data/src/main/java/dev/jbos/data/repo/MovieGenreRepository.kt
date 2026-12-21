package dev.jbos.data.repo

import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.MovieGenreEntity
import dev.jbos.data.db.SeriesTmdbEntity
import dev.jbos.data.log.JbosLog
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Genre
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.TraktMatch
import dev.jbos.xtream.tmdb.TmdbMovie
import dev.jbos.xtream.tmdb.TmdbBusyException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

/**
 * Looks films up on TMDB in the background and stores their genres (TODO 43), so the genre
 * lists go by the film rather than the provider's category. When the match is sure (same title
 * and year) it also keeps TMDB's id, which finds the film on Trakt exactly (TODO 26), and its
 * popularity. Only films in categories the user
 * shows are looked up, newest first, one title per set of copies; only the title and year are
 * sent. Does nothing without the owner's TMDB key ([lookup] null).
 */
class MovieGenreRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val catalog: CatalogRepository,
    /** TMDB's films for a title and year, best first. Null when there is no key. */
    private val lookup: (suspend (title: String, year: Int?) -> List<TmdbMovie>)?,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    /** TMDB's shows for a title and first-air year. Null when there is no key. */
    private val showLookup: (suspend (title: String, year: Int?) -> List<TmdbMovie>)? = null,
    /** TMDB ids of this week's trending films (MOVIE) or shows (SERIES). Null when there is no key. */
    private val trendingLookup: (suspend (ContentType) -> List<Long>)? = null,
    private val settings: dev.jbos.data.store.SettingsStore? = null,
    /** Today's TMDB popularity for a film (MOVIE) or show (SERIES) by TMDB id; null when TMDB dropped it. Null without a key. */
    private val popularityLookup: (suspend (ContentType, Long) -> Double?)? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val enabled: Boolean get() = lookup != null
    private val running = Mutex()

    /** Looks up to [maxTitles] films. Returns how many films got genres stored. */
    suspend fun fetch(maxTitles: Int = MAX_TITLES_PER_RUN): Int {
        val lookup = lookup ?: return 0
        if (!running.tryLock()) return 0
        try {
            val id = accounts.currentCredentials().accountId
            val cats = catalog.providerCategories(ContentType.MOVIE).first().filterNot { it.isVirtual }.map { it.id }
            if (cats.isEmpty()) return 0
            val dao = db.movieGenreDao()
            val known = HashMap<String, Found>()
            // TMDB keeps adding films: ones it didn't know are asked about again after a while.
            val retryBefore = System.currentTimeMillis() - RETRY_MISSES_AFTER_MS
            var looked = 0
            var stored = 0
            var sure = 0
            while (looked < maxTitles) {
                val batch = cats.chunked(SQL_CHUNK).flatMap { dao.toLookUp(id, it, BATCH, retryBefore) }.take(BATCH)
                if (batch.isEmpty()) break
                val rows = mutableListOf<MovieGenreEntity>()
                for (film in batch) {
                    val key = TitleDedupe.key(film.name)
                    val found = known[key] ?: run {
                        val title = TitleDedupe.plainTitle(film.name)
                        val year = film.year ?: TitleNormalizer.extractYear(film.name)
                        val results = try {
                            lookup(title, year)
                        } catch (e: TmdbBusyException) {
                            pause(BUSY_PAUSE_MS)
                            lookup(title, year)
                        }
                        looked++
                        pause(BETWEEN_LOOKUPS_MS)
                        found(title, year, results).also { known[key] = it }
                    }
                    rows += MovieGenreEntity(id, film.streamId, Genre.encode(found.genres), System.currentTimeMillis(), found.tmdbId, found.popularity)
                    if (found.genres.isNotEmpty()) stored++
                    if (found.tmdbId > 0) sure++
                }
                dao.upsertAll(rows)
            }
            JbosLog.i(TAG, "Looked up $looked films on TMDB; $stored got genres, $sure a sure match")
            return stored
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "TMDB lookups stopped", e)
            return 0
        } finally {
            running.unlock()
        }
    }

    /**
     * Looks up to [maxTitles] shows, most recently updated first, for their TMDB id and popularity
     * (series genres come from the provider). Returns how many got a sure match.
     */
    suspend fun fetchShows(maxTitles: Int = MAX_TITLES_PER_RUN): Int {
        val lookup = showLookup ?: return 0
        if (!running.tryLock()) return 0
        try {
            val id = accounts.currentCredentials().accountId
            val cats = catalog.providerCategories(ContentType.SERIES).first().filterNot { it.isVirtual }.map { it.id }
            if (cats.isEmpty()) return 0
            val dao = db.seriesTmdbDao()
            val known = HashMap<String, Found>()
            val retryBefore = System.currentTimeMillis() - RETRY_MISSES_AFTER_MS
            var looked = 0
            var sure = 0
            while (looked < maxTitles) {
                val batch = cats.chunked(SQL_CHUNK).flatMap { dao.toLookUp(id, it, BATCH, retryBefore) }.take(BATCH)
                if (batch.isEmpty()) break
                val rows = batch.map { show ->
                    val key = TitleDedupe.key(show.name)
                    val found = known[key] ?: run {
                        val title = TitleDedupe.plainTitle(show.name)
                        val year = show.year ?: TitleNormalizer.extractYear(show.name)
                        val results = try {
                            lookup(title, year)
                        } catch (e: TmdbBusyException) {
                            pause(BUSY_PAUSE_MS)
                            lookup(title, year)
                        }
                        looked++
                        pause(BETWEEN_LOOKUPS_MS)
                        found(title, year, results).also { known[key] = it }
                    }
                    if (found.tmdbId > 0) sure++
                    SeriesTmdbEntity(id, show.seriesId, found.tmdbId, found.popularity, System.currentTimeMillis())
                }
                dao.upsertAll(rows)
            }
            JbosLog.i(TAG, "Looked up $looked shows on TMDB; $sure a sure match")
            return sure
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "TMDB show lookups stopped", e)
            return 0
        } finally {
            running.unlock()
        }
    }

    /**
     * Brings popularity scores older than a month up to date (oldest first, up to [maxTitles]
     * films and shows), so the Popular sort follows what's popular now. Returns how many it updated.
     */
    suspend fun refreshPopularity(maxTitles: Int = MAX_TITLES_PER_RUN): Int {
        val lookup = popularityLookup ?: return 0
        if (!running.tryLock()) return 0
        try {
            val id = accounts.currentCredentials().accountId
            val before = now() - POPULARITY_EVERY_MS
            var updated = 0
            for (type in listOf(ContentType.MOVIE, ContentType.SERIES)) {
                val stale = if (type == ContentType.MOVIE) db.movieGenreDao().staleTmdbIds(id, before, maxTitles - updated)
                else db.seriesTmdbDao().staleTmdbIds(id, before, maxTitles - updated)
                for (tmdbId in stale) {
                    val popularity = try {
                        lookup(type, tmdbId)
                    } catch (e: TmdbBusyException) {
                        pause(BUSY_PAUSE_MS)
                        lookup(type, tmdbId)
                    }
                    // Gone from TMDB: no score (it sorts after the rest), asked again next month.
                    if (type == ContentType.MOVIE) db.movieGenreDao().setPopularity(id, tmdbId, popularity, now())
                    else db.seriesTmdbDao().setPopularity(id, tmdbId, popularity, now())
                    updated++
                    pause(BETWEEN_LOOKUPS_MS)
                }
                if (updated >= maxTitles) break
            }
            if (updated > 0) JbosLog.i(TAG, "Brought $updated popularity scores up to date")
            return updated
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "Popularity refresh stopped", e)
            return 0
        } finally {
            running.unlock()
        }
    }

    /** Fetches this week's trending films and shows from TMDB, once a day. Returns true when it did. */
    suspend fun refreshTrending(): Boolean {
        val lookup = trendingLookup ?: return false
        val settings = settings ?: return false
        var fetched = false
        for (type in listOf(ContentType.MOVIE, ContentType.SERIES)) {
            val at = settings.trendingAt(type).first()
            if (at != null && now() - at < TRENDING_EVERY_MS) continue
            try {
                val ids = lookup(type)
                if (ids.isNotEmpty()) settings.setTrending(type, ids, now())
                JbosLog.i(TAG, "Fetched ${ids.size} trending ${if (type == ContentType.MOVIE) "films" else "shows"} from TMDB")
                fetched = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't fetch what's trending", e)
            }
        }
        return fetched
    }

    private class Found(val genres: Set<Genre>, val tmdbId: Long, val popularity: Double?)

    /**
     * The sure match (same title, English or original, and year) gives the id; genres come from
     * it, else from TMDB's best guess as before.
     */
    private fun found(title: String, year: Int?, results: List<TmdbMovie>): Found {
        val sure = TraktMatch.pick(title, year, results.map { it.title to it.year })
            ?: TraktMatch.pick(title, year, results.map { (it.originalTitle ?: "") to it.year })
        val best = sure?.let { results[it] }
        val genreSource = best ?: results.firstOrNull()
        return Found(Genre.fromTmdb(genreSource?.genreIds.orEmpty()), best?.id ?: 0L, best?.popularity)
    }

    private companion object {
        const val TAG = "MovieGenres"
        const val BATCH = 50
        const val SQL_CHUNK = 500
        /** A run stays a few minutes at most; the next one carries on. */
        const val MAX_TITLES_PER_RUN = 3000
        /** About 12 a second: well under TMDB's limit, and gentle on a Stick. */
        const val BETWEEN_LOOKUPS_MS = 80L
        const val BUSY_PAUSE_MS = 10_000L
        const val RETRY_MISSES_AFTER_MS = 30L * 24 * 60 * 60 * 1000
        const val TRENDING_EVERY_MS = 24L * 60 * 60 * 1000
        const val POPULARITY_EVERY_MS = 30L * 24 * 60 * 60 * 1000
    }
}
