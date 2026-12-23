package dev.jbos.tv.ui.search

import dev.jbos.domain.ContentType
import dev.jbos.domain.Category
import dev.jbos.domain.PosterItem
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.domain.Series
import dev.jbos.tv.ui.common.FavouriteToggles
import dev.jbos.data.repo.SearchResults
import dev.jbos.data.repo.SportSearch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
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
    /** Sport search: matches and teams. */
    data class Sport(val results: SportSearch) : SearchUi
}

/** A row of titles for the empty search page. */
data class Suggestions(val title: String, val items: List<PosterItem>) {
    companion object {
        val NONE = Suggestions("", emptyList())
    }
}

/** Search as you type: results follow the text field after a short pause. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val repo: CatalogRepository,
    /** Only this kind of result (Movies, Series or Live: channels and programmes), or everything. */
    private val scope: ContentType? = null,
    /** Search only sport replays and teams (from the Sport section). */
    private val sport: Boolean = false,
    /** For Watchlist and watched badges and the posters' menu; null leaves them off. */
    private val library: LibraryRepository? = null,
    /** A film marked watched goes to Trakt too; null in tests. */
    private val trakt: dev.jbos.data.repo.TraktRepository? = null,
) : ViewModel() {
    /** The result opened last ("m12", "s34", "c5"…), until focus has gone back to it. */
    var lastOpened: String? = null


    /** Sport: the teams the profile follows (their keys). */
    val followedTeams: StateFlow<Set<String>> = (if (sport) repo.followedSportTeams() else kotlinx.coroutines.flow.flowOf(emptySet()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun setTeamFollowed(key: String, followed: Boolean) {
        viewModelScope.launch { repo.setSportTeamFollowed(key, followed) }
    }

    val query = MutableStateFlow("")

    val recent: StateFlow<List<String>> = repo.recentSearches()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * For the empty page: what's trending that the provider has (films and shows in turn), or
     * its newest films when nothing is trending. None for live TV and sport.
     */
    val suggestions: StateFlow<Suggestions> = (
        if (sport || scope == ContentType.LIVE) flowOf(Suggestions.NONE)
        else combine(
            if (scope != ContentType.SERIES) repo.movies(Category.TRENDING_ID) else flowOf(emptyList()),
            if (scope != ContentType.MOVIE) repo.series(Category.TRENDING_ID) else flowOf(emptyList()),
            if (scope != ContentType.SERIES) repo.recentMovies() else repo.recentSeries(),
        ) { films, shows, newest ->
            val trending = (0 until maxOf(films.size, shows.size)).flatMap { i -> listOfNotNull(films.getOrNull(i), shows.getOrNull(i)) }
            if (trending.isNotEmpty()) Suggestions("Trending now", trending.take(SUGGESTIONS))
            else Suggestions("New on your provider", newest.take(SUGGESTIONS))
        }
    ).stateIn(viewModelScope, SharingStarted.Eagerly, Suggestions.NONE)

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
                    if (sport) {
                        val found = runCatching { repo.searchSport(q) }
                            .onFailure { JbosLog.w(TAG, "Sport search failed", it) }
                            .getOrDefault(SportSearch(q, emptyList(), emptyList()))
                        emit(SearchUi.Sport(found))
                        return@flow
                    }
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

    // ---- Posters: the Watchlist and watched films, as in the Movies and Series grids ----

    /** Films and shows on the Watchlist, and films watched: badges on result posters. */
    val movieWatchlist: StateFlow<Set<Long>> = (if (library == null || sport) flowOf(emptySet()) else library.favoriteIds(ContentType.MOVIE))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val seriesWatchlist: StateFlow<Set<Long>> = (if (library == null || sport) flowOf(emptySet()) else library.favoriteIds(ContentType.SERIES))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val watchedMovieIds: StateFlow<Set<Long>> = (if (library == null || sport) flowOf(emptySet()) else library.watchedMovieIds())
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    private val movieToggles = library?.let { FavouriteToggles(viewModelScope, ContentType.MOVIE, it, movieWatchlist) }
    private val seriesToggles = library?.let { FavouriteToggles(viewModelScope, ContentType.SERIES, it, seriesWatchlist) }
    private fun togglesFor(item: PosterItem) = if (item is Series) seriesToggles else movieToggles

    /** Whether [item] is on the Watchlist (or about to be, as asked). */
    fun onWatchlist(item: PosterItem): Boolean = togglesFor(item)?.isFavourite(item.id) ?: false

    /** Adds [item] to the Watchlist or takes it off; returns whether it is on it now. */
    fun toggleWatchlist(item: PosterItem): Boolean = togglesFor(item)?.toggle(item.id) ?: false

    /** Puts back the title taken off the Watchlist last. */
    fun undoWatchlistRemoval(item: PosterItem) = togglesFor(item)?.undo()

    /** Marks a film watched or not (from its menu). */
    fun setWatched(item: PosterItem, watched: Boolean) {
        val films = library?.let { dev.jbos.tv.ui.common.FilmWatched(repo, it, trakt) } ?: return
        viewModelScope.launch {
            runCatching { films.set(item.id, watched) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else JbosLog.w(TAG, "Couldn't mark the film watched", it) }
        }
    }

    private companion object {
        const val TAG = "Search"
        const val MIN_LENGTH = 2
        const val DEBOUNCE_MS = 350L
        const val SUGGESTIONS = 20
    }
}

/** Keeps only the results of [scope]'s kind; everything when it is null. */
internal fun SearchResults.only(scope: ContentType?): SearchResults = when (scope) {
    null -> this
    ContentType.LIVE -> copy(movies = emptyList(), series = emptyList())
    ContentType.MOVIE -> copy(channels = emptyList(), series = emptyList(), programmes = emptyList())
    ContentType.SERIES -> copy(channels = emptyList(), movies = emptyList(), programmes = emptyList())
}
