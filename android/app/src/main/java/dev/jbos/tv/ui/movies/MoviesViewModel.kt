package dev.jbos.tv.ui.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class MovieList(val categoryId: String, val movies: List<Movie>)

/** Same shape as LiveViewModel: categories + items of the selected category. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MoviesViewModel(repo: CatalogRepository) : ViewModel() {

    val categories: StateFlow<List<Category>?> = repo.categories(ContentType.MOVIE)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val requestedCategory = MutableStateFlow<String?>(null)

    val selectedCategoryId: StateFlow<String?> = combine(categories, requestedCategory) { cats, requested ->
        if (cats.isNullOrEmpty()) null
        else requested?.takeIf { r -> cats.any { it.id == r } } ?: cats.first().id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val movies: StateFlow<MovieList?> = selectedCategoryId
        .debounce(150)
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flow { emit(null) }
            else flow {
                emit(null)
                emitAll(repo.movies(id).map { MovieList(id, it) })
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var lastFocusedMovieId: Long? = null

    fun selectCategory(id: String) {
        requestedCategory.value = id
    }
}
