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

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        val started = System.nanoTime()
        // The catalog row first, so the page shows at once; the other copies and get_vod_info
        // then arrive side by side, neither waiting for the other.
        viewModelScope.launch {
            val cached = runCatching { repo.movie(streamId) }.getOrNull()
            if (cached != null) _state.update { it.copy(movie = it.movie ?: cached) }
            if (cached != null && titleExtras != null) launch { titleExtras.movie(cached)?.let { _extras.value = it } }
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
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = Format.error(e)) }
            }
        }
    }

    /** The user chose another copy: the Movies grid shows it for this title from now on. */
    fun pickVersion(version: MovieVersion) {
        val versions = _state.value.versions
        viewModelScope.launch { repo.pickMovieVersion(version.movie.id, versions) }
    }

    private companion object { const val TAG = "MovieDetail" }

    /** Returns whether the movie is now a favourite. */
    fun toggleFavorite(): Boolean {
        val nowFavorite = !isFavorite.value
        viewModelScope.launch { library.setFavorite(ContentType.MOVIE, streamId, nowFavorite) }
        return nowFavorite
    }
}
