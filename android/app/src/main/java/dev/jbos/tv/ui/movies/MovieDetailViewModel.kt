package dev.jbos.tv.ui.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.MovieVersion
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.domain.MovieDetails
import dev.jbos.domain.ResumePoint
import dev.jbos.tv.ui.common.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MovieDetailState(
    /** From the local catalog: available instantly, enough to play. */
    val movie: Movie? = null,
    /** From get_vod_info: plot, cast, backdrop… */
    val details: MovieDetails? = null,
    val loading: Boolean = true,
    val error: String? = null,
    /** Every copy of this title (language, country, quality), this one included. */
    val versions: List<MovieVersion> = emptyList(),
)

class MovieDetailViewModel(
    private val streamId: Long,
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
    /** The profile's Trakt, for 👍 / 👎 (TODO 26); null in tests and without Trakt. */
    trakt: dev.jbos.data.repo.TraktRepository? = null,
    /** Cast, logo, backdrop and "More like this" from TMDB; null in tests and without a key. */
    private val titleExtras: dev.jbos.data.repo.TitleExtrasRepository? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(MovieDetailState())
    val state: StateFlow<MovieDetailState> = _state.asStateFlow()

    private val _extras = MutableStateFlow(dev.jbos.data.repo.TitleExtras())
    /** TMDB's extras: empty until (and unless) they arrive. */
    val extras: StateFlow<dev.jbos.data.repo.TitleExtras> = _extras.asStateFlow()

    /** The profile's 👍 / 👎 for this film on Trakt. */
    val rating = dev.jbos.tv.ui.common.TraktRating(trakt, viewModelScope, "movie", streamId) {
        (_state.value.movie ?: repo.movie(streamId))?.let { m -> dev.jbos.tv.ui.common.RatedTitle(m.name, m.year, repo.tmdbId(m.id)) }
    }

    val isFavorite: StateFlow<Boolean> = library.favoriteIds(ContentType.MOVIE)
        .map { streamId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Where the user stopped last time, if anywhere worth resuming. Updates on return from the player. */
    val resumePoint: StateFlow<ResumePoint?> = library.resumePoints()
        .map { it[streamId] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        load()
        rating.refresh()
    }

    private var loadJob: kotlinx.coroutines.Job? = null
    /** TMDB's extras were asked for (once a film is known: from the catalog, else from the details). */
    private var extrasAsked = false

    private fun askExtras(movie: Movie) {
        if (extrasAsked || titleExtras == null) return
        extrasAsked = true
        viewModelScope.launch { titleExtras.movie(movie)?.let { _extras.value = it } }
    }

    fun load() {
        // Retry pressed again: the load before it mustn't finish late and put its error back.
        loadJob?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        val started = System.nanoTime()
        // The catalog row first, so the page shows at once; the other copies and get_vod_info
        // then arrive side by side, neither waiting for the other.
        loadJob = viewModelScope.launch {
            val cached = runCatching { repo.movie(streamId) }.getOrNull()
            if (cached != null) _state.update { it.copy(movie = it.movie ?: cached) }
            if (cached != null) askExtras(cached)
            dev.jbos.data.log.JbosLog.i(TAG, "Film from catalog in ${dev.jbos.data.log.JbosLog.msSince(started)} ms")
            launch {
                val versions = runCatching { repo.movieVersions(streamId) }.getOrDefault(emptyList())
                _state.update { it.copy(versions = versions) }
                dev.jbos.data.log.JbosLog.i(TAG, "${versions.size} versions in ${dev.jbos.data.log.JbosLog.msSince(started)} ms")
            }
            try {
                val details = repo.movieDetails(streamId)
                _state.update { it.copy(details = details, movie = details.movie, loading = false) }
                dev.jbos.data.log.JbosLog.i(TAG, "Details in ${dev.jbos.data.log.JbosLog.msSince(started)} ms")
                // Not in the catalog (yet): the film is only known now, for TMDB and its Trakt rating.
                if (cached == null) {
                    askExtras(details.movie)
                    rating.refresh()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = Format.error(e)) }
            }
        }
    }

    /** The user chose another copy: the Movies grid shows it for this title from now on. */
    fun pickVersion(version: MovieVersion) {
        val versions = _state.value.versions
        // The page closes straight away (it reopens on the copy chosen): the save mustn't go with it.
        viewModelScope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { repo.pickMovieVersion(version.movie.id, versions) }
                    .onFailure { dev.jbos.data.log.JbosLog.w(TAG, "Couldn't save the version picked", it) }
            }
        }
    }

    private companion object { const val TAG = "MovieDetail" }

    /** Returns whether the movie is now a favourite. */
    private val filmWatched = dev.jbos.tv.ui.common.FilmWatched(repo, library, trakt)

    /** Watched to the end, or marked by hand. */
    val isWatched: StateFlow<Boolean> = library.watchedMovieIds()
        .map { streamId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Marks the film watched (its resume point goes, and it leaves the Watchlist) or not. Returns the new state. */
    fun toggleWatched(): Boolean {
        val now = !isWatched.value
        viewModelScope.launch {
            runCatching { filmWatched.set(streamId, now) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; dev.jbos.data.log.JbosLog.w(TAG, "Couldn't mark the film watched", it) }
        }
        return now
    }

    fun toggleFavorite(): Boolean {
        val nowFavorite = !isFavorite.value
        viewModelScope.launch {
            runCatching { library.setFavorite(ContentType.MOVIE, streamId, nowFavorite) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; dev.jbos.data.log.JbosLog.w(TAG, "Couldn't save the favourite", it) }
        }
        return nowFavorite
    }
}
