package dev.jbos.tv.ui.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.domain.Movie
import dev.jbos.domain.MovieDetails
import dev.jbos.tv.ui.common.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
) : ViewModel() {
    private val _state = MutableStateFlow(MovieDetailState())
    val state: StateFlow<MovieDetailState> = _state.asStateFlow()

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
}
