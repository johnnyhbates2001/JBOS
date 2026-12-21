package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.domain.Episode
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.TraktMatch
import dev.jbos.xtream.trakt.TraktPlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Brings films and episodes paused part-way on Trakt, in any app, into the profile's Continue
 * watching (TODO 26). Each is matched to the provider's copy by title and year; anything without
 * a sure match is left out.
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
        changed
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

    private suspend fun importMovie(p: TraktPlayback, title: String, year: Int?, tmdbId: Long?): Boolean {
        // By TMDB id when the provider's copy was matched there; else by title and year.
        val found = tmdbId?.let { catalog.moviesWithTmdbId(it).firstOrNull() } ?: run {
            val hits = catalog.search(TitleDedupe.plainTitle(title)).movies
            TraktMatch.pick(title, year, hits.map { it.name to (it.year ?: TitleNormalizer.extractYear(it.name)) })?.let { hits[it] }
        } ?: return false.also { JbosLog.i(TAG, "No sure match here for a film paused on Trakt") }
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
        // By TMDB id when the provider's copy was matched there; else by title and year.
        val found = tmdbId?.let { catalog.seriesWithTmdbId(it).firstOrNull() } ?: run {
            val hits = catalog.search(TitleDedupe.plainTitle(title)).series
            TraktMatch.pick(title, year, hits.map { it.name to (it.year ?: TitleNormalizer.extractYear(it.name)) })?.let { hits[it] }
        } ?: return false.also { JbosLog.i(TAG, "No sure match here for a show paused on Trakt") }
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
        /** A Trakt pause this close to JBOS's own is the same pause, sent by JBOS. */
        const val SAME_PAUSE_MS = 5 * 60_000L
    }
}
