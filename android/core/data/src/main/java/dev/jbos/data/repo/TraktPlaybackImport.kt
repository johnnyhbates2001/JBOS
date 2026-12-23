package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.domain.Episode
import dev.jbos.domain.Movie
import dev.jbos.domain.Series
import dev.jbos.domain.SeriesDetails
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.TraktMatch
import dev.jbos.xtream.trakt.TraktPlayback
import dev.jbos.xtream.trakt.TraktWatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Brings films and episodes paused part-way on Trakt, in any app, into the profile's Continue
 * watching (TODO 26), and what was watched to the end elsewhere: a show's next episode is up, a
 * film's old resume point goes, and a show's page ticks the episodes watched anywhere. Each is
 * matched to the provider's copy by TMDB id, else title and year; anything without a sure match
 * is left out.
 *
 * Trakt keeps only a percentage, so the place is worked out from the length (the provider's,
 * else Trakt's). JBOS's own resume point wins unless Trakt's is clearly newer: JBOS tells Trakt
 * about its own pauses, and those shouldn't come back rounded.
 */
class TraktPlaybackImport(
    private val trakt: TraktRepository,
    private val catalog: CatalogRepository,
    private val library: LibraryRepository,
    private val profiles: ProfileRepository,
    private val now: () -> Long = System::currentTimeMillis,
    /** A show's episodes, from the provider. */
    private val episodesOf: suspend (seriesId: Long) -> List<Episode> = { catalog.seriesDetails(it).episodes },
) {
    private val lock = Mutex()
    private val lastRun = mutableMapOf<String, Long>()

    /**
     * Imports what's paused on Trakt for the profile in use, at most every few minutes unless
     * [force]. Returns how many items were added or moved on. Never throws (except cancellation).
     */
    suspend fun run(force: Boolean = false): Int = lock.withLock {
        if (!trakt.available) return 0
        val libraryId = profiles.currentLibrary().id
        if (!force && lastRun[libraryId]?.let { now() - it < EVERY_MS } == true) return 0
        val paused = trakt.paused() ?: return 0
        lastRun[libraryId] = now()
        var changed = 0
        val shows = mutableSetOf<Long>()
        // Newest first: for a show, only its most recent episode is a place to carry on from.
        for (p in paused.sortedByDescending { it.pausedAtMs }.take(MAX_ITEMS)) {
            try {
                if (importOne(p, shows)) changed++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't bring a paused item in from Trakt", e)
            }
        }
        JbosLog.i(TAG, "Trakt has ${paused.size} paused item(s); brought $changed into Continue watching")
        changed + importWatched(libraryId)
    }

    /** When each profile's history was last read up to: only newer watches are looked at again. */
    private val historyUpTo = mutableMapOf<String, Long>()

    /** Films and episodes watched to the end elsewhere lately: they move Continue watching on. */
    private suspend fun importWatched(libraryId: String): Int {
        val since = historyUpTo[libraryId] ?: (now() - HISTORY_FOR_MS)
        val watched = trakt.recentlyWatched(since, HISTORY_LIMIT) ?: return 0
        watched.maxOfOrNull { it.watchedAtMs }?.let { historyUpTo[libraryId] = it + 1 }
        var changed = 0
        val shows = mutableSetOf<Long>()
        val movies = mutableSetOf<Long>()
        for (w in watched.sortedByDescending { it.watchedAtMs }) {
            try {
                val movie = w.movie
                val show = w.show
                if (movie != null) {
                    if (movies.add(movie.ids.trakt ?: continue) && finishedMovie(w, movie.title, movie.year, movie.ids.tmdb)) changed++
                } else if (show != null && w.season != null && w.number != null) {
                    // Only a show's latest episode says where it's up to.
                    if (shows.add(show.ids.trakt ?: continue) && finishedEpisode(w, show.title, show.year, show.ids.tmdb, w.season!!, w.number!!)) changed++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't bring something watched on Trakt in", e)
            }
        }
        if (watched.isNotEmpty()) JbosLog.i(TAG, "Trakt has ${watched.size} new watch(es); $changed moved Continue watching on")
        return changed
    }

    /**
     * A film finished elsewhere: an older resume point here goes, and it gets its watched tick (on
     * every copy, so the poster shown has it), unless it's being watched again here since.
     */
    private suspend fun finishedMovie(w: TraktWatch, title: String, year: Int?, tmdbId: Long?): Boolean {
        val found = findMovie(title, year, tmdbId) ?: return false
        val copies = catalog.movieVersions(found.id).map { it.movie.id }.ifEmpty { listOf(found.id) }
        val (older, newer) = library.movieSavedAt(copies).entries.partition { it.value < w.watchedAtMs - SAME_PAUSE_MS }
        older.forEach { library.clearPosition(it.key) }
        val ticked = if (newer.isEmpty()) library.tickMovies(copies, w.watchedAtMs) else 0
        return older.isNotEmpty() || ticked > 0
    }

    /** An episode finished elsewhere: ticked, and the show's next episode is up in Continue watching. */
    private suspend fun finishedEpisode(w: TraktWatch, title: String, year: Int?, tmdbId: Long?, season: Int, number: Int): Boolean {
        val found = findShow(title, year, tmdbId) ?: return false
        val copies = catalog.seriesVersions(found.id).map { it.series.id }.ifEmpty { listOf(found.id) }
        val saved = copies.mapNotNull { id -> library.seriesSavedAt(id)?.let { id to it } }.maxByOrNull { it.second }
        if (saved != null && saved.second >= w.watchedAtMs - SAME_PAUSE_MS) return false
        val target = saved?.first ?: found.id
        val episodes = episodesOf(target)
        val episode = episodes.firstOrNull { it.season == season && it.number == number } ?: return false
        val hasNext = SeriesDetails(found, null, null, null, null, null, emptyList(), episodes).nextAfter(episode) != null
        if (!hasNext) {
            // The last one the provider has: nothing to carry on with, so just tick it.
            return library.tickEpisodes(listOf(episode to w.watchedAtMs)) > 0
        }
        val durationMs = (episode.durationSecs?.takeIf { it > 0 }?.let { it * 1000L }) ?: 1L
        library.saveEpisodePosition(episode, durationMs, durationMs, w.watchedAtMs)
        return true
    }

    /** When each show's page last asked Trakt for its ticks. */
    private val showsChecked = mutableMapOf<String, Long>()

    /**
     * Ticks the episodes of [details] watched to the end on Trakt, in any app (opening a show's
     * page). At most every few minutes per show. Returns how many were new. Never throws.
     */
    suspend fun tickFromTrakt(details: SeriesDetails): Int {
        if (!trakt.available) return 0
        return try {
            val libraryId = profiles.currentLibrary().id
            val key = "$libraryId|${details.series.id}"
            if (showsChecked[key]?.let { now() - it < SHOW_EVERY_MS } == true) return 0
            showsChecked[key] = now()
            val series = details.series
            val year = series.year ?: TitleNormalizer.extractYear(series.name)
            val done = trakt.watchedEpisodes(series.name, year, catalog.showTmdbId(series.id)) ?: return 0
            val ticks = details.episodes.mapNotNull { e -> e.number?.let { n -> done[e.season to n]?.let { at -> e to (at.takeIf { it > 0 } ?: now()) } } }
            library.tickEpisodes(ticks).also { if (it > 0) JbosLog.i(TAG, "Ticked $it episode(s) watched on Trakt") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "Couldn't tick episodes from Trakt", e)
            0
        }
    }

    private suspend fun importOne(p: TraktPlayback, shows: MutableSet<Long>): Boolean {
        val movie = p.movie
        val show = p.show
        return when {
            movie != null -> importMovie(p, movie.title, movie.year, movie.ids.tmdb)
            show != null && p.season != null && p.number != null -> {
                val key = show.ids.trakt ?: return false
                if (!shows.add(key)) return false
                importEpisode(p, show.title, show.year, show.ids.tmdb, p.season!!, p.number!!)
            }
            else -> false
        }
    }

    /** The provider's film: by TMDB id when its copy was matched there, else by title and year. */
    private suspend fun findMovie(title: String, year: Int?, tmdbId: Long?): Movie? =
        tmdbId?.let { catalog.moviesWithTmdbId(it).firstOrNull() } ?: run {
            val hits = catalog.searchMovies(TitleDedupe.plainTitle(title))
            TraktMatch.pick(title, year, hits.map { it.name to (it.year ?: TitleNormalizer.extractYear(it.name)) })?.let { hits[it] }
        }

    /** The provider's show: by TMDB id when its copy was matched there, else by title and year. */
    private suspend fun findShow(title: String, year: Int?, tmdbId: Long?): Series? =
        tmdbId?.let { catalog.seriesWithTmdbId(it).firstOrNull() } ?: run {
            val hits = catalog.searchSeries(TitleDedupe.plainTitle(title))
            TraktMatch.pick(title, year, hits.map { it.name to (it.year ?: TitleNormalizer.extractYear(it.name)) })?.let { hits[it] }
        }

    private suspend fun importMovie(p: TraktPlayback, title: String, year: Int?, tmdbId: Long?): Boolean {
        val found = findMovie(title, year, tmdbId)
            ?: return false.also { JbosLog.i(TAG, "No sure match here for a film paused on Trakt") }
        // A resume point on any copy of the film is the one to compare with (and update).
        val copies = catalog.movieVersions(found.id).map { it.movie.id }.ifEmpty { listOf(found.id) }
        val saved = library.movieSavedAt(copies)
        val newest = saved.maxByOrNull { it.value }
        if (newest != null && newest.value >= p.pausedAtMs - SAME_PAUSE_MS) return false
        val target = newest?.key ?: found.id
        val durationMs = p.runtimeMin?.let { it * 60_000L }
            ?: catalog.movieDetails(target).durationSecs?.let { it * 1000L }
            ?: return false
        val positionMs = (durationMs * p.progress / 100.0).toLong()
        if (!LibraryRepository.isResumable(positionMs, durationMs)) return false
        library.savePosition(target, positionMs, durationMs, p.pausedAtMs)
        return true
    }

    private suspend fun importEpisode(p: TraktPlayback, title: String, year: Int?, tmdbId: Long?, season: Int, number: Int): Boolean {
        val found = findShow(title, year, tmdbId)
            ?: return false.also { JbosLog.i(TAG, "No sure match here for a show paused on Trakt") }
        // The copy already in Continue watching, if any, is the one to compare with (and update).
        val copies = catalog.seriesVersions(found.id).map { it.series.id }.ifEmpty { listOf(found.id) }
        val saved = copies.mapNotNull { id -> library.seriesSavedAt(id)?.let { id to it } }.maxByOrNull { it.second }
        if (saved != null && saved.second >= p.pausedAtMs - SAME_PAUSE_MS) return false
        val target = saved?.first ?: found.id
        val episode = episodesOf(target).firstOrNull { it.season == season && it.number == number }
            ?: return false.also { JbosLog.i(TAG, "The provider doesn't have the episode paused on Trakt") }
        val durationMs = episode.durationSecs?.takeIf { it > 0 }?.let { it * 1000L }
            ?: p.runtimeMin?.let { it * 60_000L }
            ?: return false
        val positionMs = (durationMs * p.progress / 100.0).toLong()
        if (!LibraryRepository.isResumable(positionMs, durationMs)) return false
        library.saveEpisodePosition(episode, positionMs, durationMs, p.pausedAtMs)
        return true
    }

    private companion object {
        const val TAG = "Trakt"
        /** How often Home looks at Trakt. */
        const val EVERY_MS = 10 * 60_000L
        /** Continue watching shows about this many; older pauses are left. */
        const val MAX_ITEMS = 20
        /** How far back the first look at a profile's history goes. */
        const val HISTORY_FOR_MS = 30 * 24 * 3600_000L
        const val HISTORY_LIMIT = 100
        /** How often a show's page asks Trakt for its ticks. */
        const val SHOW_EVERY_MS = 5 * 60_000L
        /** A Trakt pause this close to JBOS's own is the same pause, sent by JBOS. */
        const val SAME_PAUSE_MS = 5 * 60_000L
    }
}
