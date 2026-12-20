package dev.jbos.tv.ui.search

import dev.jbos.domain.ContentType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.SearchResults
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SearchUi {
    /** Nothing typed yet (or too short): show recent searches. */
    data object Idle : SearchUi
    data object Searching : SearchUi
    data class Results(val results: SearchResults) : SearchUi
}

/** Search as you type: results follow the text field after a short pause. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val repo: CatalogRepository,
    /** Only this kind of result (Movies, Series or Live: channels and programmes), or everything. */
    private val scope: ContentType? = null,
) : ViewModel() {

    val query = MutableStateFlow("")

    val recent: StateFlow<List<String>> = repo.recentSearches()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val ui: StateFlow<SearchUi> = query
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce { if (it.length < MIN_LENGTH) 0L else DEBOUNCE_MS }
        .flatMapLatest { q ->
            flow {
                if (q.length < MIN_LENGTH) {
                    emit(SearchUi.Idle)
                } else {
                    emit(SearchUi.Searching)
                    val results = runCatching { repo.search(q).only(scope) }
                        .onFailure { JbosLog.w(TAG, "Search failed", it) }
                        .getOrDefault(SearchResults.EMPTY.copy(query = q))
                    emit(SearchUi.Results(results))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchUi.Idle)

    /** Called when a result is opened: the query is worth remembering. */
    fun remember() {
        val q = query.value.trim()
        if (q.length >= MIN_LENGTH) viewModelScope.launch { repo.addRecentSearch(q) }
    }

    fun clearRecent() {
        viewModelScope.launch { repo.clearRecentSearches() }
    }

    private companion object {
        const val TAG = "Search"
        const val MIN_LENGTH = 2
        const val DEBOUNCE_MS = 350L
    }
}

/** Keeps only the results of [scope]'s kind; everything when it is null. */
internal fun SearchResults.only(scope: ContentType?): SearchResults = when (scope) {
    null -> this
    ContentType.LIVE -> copy(movies = emptyList(), series = emptyList())
    ContentType.MOVIE -> copy(channels = emptyList(), series = emptyList(), programmes = emptyList())
    ContentType.SERIES -> copy(channels = emptyList(), movies = emptyList(), programmes = emptyList())
}
