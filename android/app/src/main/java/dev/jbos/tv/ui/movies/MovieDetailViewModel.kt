package dev.jbos.tv.ui.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.LibraryRepository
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
)

class MovieDetailViewModel(
    private val streamId: Long,
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MovieDetailState())
    val state: StateFlow<MovieDetailState> = _state.asStateFlow()

    val isFavorite: StateFlow<Boolean> = library.favoriteIds(ContentType.MOVIE)
        .map { streamId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Where the user stopped last time, if anywhere worth resuming. Updates on return from the player. */
    val resumePoint: StateFlow<ResumePoint?> = library.resumePoints()
        .map { it[streamId] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init { load() }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val cached = runCatching { repo.movie(streamId) }.getOrNull()
            _state.update { it.copy(movie = cached) }
            try {
                val details = repo.movieDetails(streamId)
                _state.update { it.copy(details = details, movie = details.movie, loading = false) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = Format.error(e)) }
            }
        }
    }

    /** Returns whether the movie is now a favourite. */
    fun toggleFavorite(): Boolean {
        val nowFavorite = !isFavorite.value
        viewModelScope.launch { library.setFavorite(ContentType.MOVIE, streamId, nowFavorite) }
        return nowFavorite
    }
}
