package dev.jbos.tv.ui.movies

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.SportTeam
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.PosterItem
import dev.jbos.domain.rules.SortOrder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import dev.jbos.domain.rules.HomeSlot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [hiddenWatched]: how many watched films were left out (Movies, with watched films hidden). */
data class PosterList(val categoryId: String, val items: List<PosterItem>, val hiddenWatched: Int = 0)

/**
 * Movies or series: categories, and the posters of the selected category. Same shape as
 * LiveViewModel.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class PosterBrowserViewModel(
    val type: ContentType,
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
    /** The Sport section: sport replays (films to the player) in lists by sport (TODO 50). */
    private val sport: Boolean = false,
    /** A film marked watched goes to Trakt too; null in tests. */
    private val trakt: dev.jbos.data.repo.TraktRepository? = null,
) : ViewModel() {

    val categories: StateFlow<List<Category>?> = (if (sport) repo.sportCategories() else repo.categories(type))
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until the favourites have loaded, so an empty Favourites isn't assumed before then. */
    private val loadedFavoriteIds: StateFlow<Set<Long>?> = library.favoriteIds(type)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val favoriteIds: StateFlow<Set<Long>> = loadedFavoriteIds.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /**
     * The Watchlist (kept as the profile's favourites): what the user means to watch, shown as a
     * row above For you's picks. Null until loaded; always empty in Sport.
     */
    val watchlist: StateFlow<List<PosterItem>?> = (if (sport) flowOf(emptyList()) else repo.posters(type, Category.FAVORITES_ID))
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Categories of this type pinned to Home. */
    val pinnedCategoryIds: StateFlow<Set<String>> = repo.homeLayout()
        .map { l -> l.entries.mapNotNullTo(HashSet()) { (it.slot as? HomeSlot.Pinned)?.takeIf { p -> p.type == type }?.categoryId } as Set<String> }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Adds [categoryId] to Home as a row, or takes it off. Returns true when it was added. */
    fun togglePinned(categoryId: String): Boolean {
        val pin = categoryId !in pinnedCategoryIds.value
        save("pin the category") { repo.updateHomeLayout { if (pin) it.pin(type, categoryId) else it.unpin(type, categoryId) } }
        return pin
    }

    /** The teams the profile follows in Sport (their keys); empty elsewhere. */
    val followedTeams: StateFlow<Set<String>> = (if (sport) repo.followedSportTeams() else flowOf(emptySet()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** The two sides of a sport replay, when its name says. */
    suspend fun teamsOf(item: PosterItem): List<SportTeam> = repo.sportTeamsOf(item.id)

    fun setTeamFollowed(key: String, followed: Boolean) {
        save("follow the team") { repo.setSportTeamFollowed(key, followed) }
    }

    /** Series with new episodes (always empty for movies). */
    val newEpisodeIds: StateFlow<Set<Long>> = (if (type == ContentType.SERIES) repo.seriesWithNewEpisodes().map { l -> l.mapTo(HashSet()) { it.id } as Set<Long> } else flowOf(emptySet<Long>()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** How far through each movie (or the current episode of each series) the user is, for progress bars. */
    val progress: StateFlow<Map<Long, Float>> = progressFlow()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private fun progressFlow(): Flow<Map<Long, Float>> = when (type) {
        ContentType.SERIES -> library.seriesProgress().map { all ->
            // A finished episode means "next one is up", not a full bar.
            all.mapValues { (_, p) -> p.resumePoint.fraction }.filterValues { it < 0.95f }
        }
        else -> library.resumePoints().map { all -> all.mapValues { (_, p) -> p.fraction } }
    }

    /** How every category in this section is sorted; remembered per section. */
    val sortOrder: StateFlow<SortOrder> = repo.catalogRules(type).map { it.sortOrder }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, SortOrder.POPULAR)

    /** Set by [cycleSort]: the grid scrolls back to the top once the re-sorted list arrives. */
    var scrollToTop by mutableStateOf(false)

    private var lastAskedSort: SortOrder? = null

    /** Moves to the next sort order: Provider order, A–Z, Recently added, Rating, Year, Popular. */
    fun cycleSort(): SortOrder {
        // From the order last asked for: the saved one lags behind quick presses.
        val next = SortOrder.entries[((lastAskedSort ?: sortOrder.value).ordinal + 1) % SortOrder.entries.size]
        lastAskedSort = next
        lastFocusedId = null
        scrollToTop = true
        save("save the sort order") { repo.setSortOrder(type, next) }
        return next
    }

    /** Picks a sort order from the menu; the grid goes back to the top. */
    fun setSort(order: SortOrder) {
        if (order == (lastAskedSort ?: sortOrder.value)) return
        lastAskedSort = order
        lastFocusedId = null
        scrollToTop = true
        save("save the sort order") { repo.setSortOrder(type, order) }
    }

    /** Films watched to the end or marked by hand: a tick on their posters (none for series). */
    val watchedIds: StateFlow<Set<Long>> = (if (type == ContentType.MOVIE) library.watchedMovieIds() else flowOf(emptySet()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val filmWatched = dev.jbos.tv.ui.common.FilmWatched(repo, library, trakt)

    /** Marks a film watched or not (from its menu). */
    fun setWatched(item: PosterItem, watched: Boolean) {
        // With watched films hidden, one marked here stays until the category changes: focus is on it.
        if (watched) markedHere.value = markedHere.value + item.id
        save("mark the film watched") { filmWatched.set(item.id, watched) }
    }

    /** Movies (Sort menu): films already watched are left out of the grids, to find something new. */
    val hideWatched: StateFlow<Boolean> = (if (type == ContentType.MOVIE && !sport) repo.hideWatchedFilms() else flowOf(false))
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Films marked watched in this category while it is shown: kept, though watched films are hidden. */
    private val markedHere = MutableStateFlow<Set<Long>>(emptySet())

    fun setHideWatched(hide: Boolean) {
        lastFocusedId = null
        scrollToTop = true
        save("save hiding watched films") { repo.setHideWatchedFilms(hide) }
    }

    private val requestedCategory = MutableStateFlow<String?>(null)

    /** For you with neither picks (no Trakt yet) nor anything on the Watchlist; null until known. */
    private val forYouEmpty: Flow<Boolean?> =
        if (sport) flowOf(false)
        else combine(watchlist, repo.posters(type, Category.FOR_YOU_ID)) { w, picks -> w?.let { it.isEmpty() && picks.isEmpty() } }

    /**
     * The focused category, else the first one, skipping an empty Favourites (Live) or an empty
     * For you. Null until all of those have loaded: deciding earlier skipped a list that just
     * hadn't loaded yet.
     */
    val selectedCategoryId: StateFlow<String?> = combine(categories, requestedCategory, loadedFavoriteIds, forYouEmpty) { cats, requested, favs, forYouIsEmpty ->
        if (cats.isNullOrEmpty() || favs == null || forYouIsEmpty == null) null
        else requested?.takeIf { r -> cats.any { it.id == r } }
            ?: cats.firstOrNull { !(it.id == Category.FAVORITES_ID && favs.isEmpty()) && !(it.id == Category.FOR_YOU_ID && forYouIsEmpty) }?.id
            ?: cats.first().id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val allItems: Flow<PosterList?> = selectedCategoryId
        .debounce(150)
        .distinctUntilChanged()
        .flatMapLatest { id ->
            markedHere.value = emptySet()
            if (id == null) flow { emit(null) }
            else flow {
                emit(null)
                emitAll(repo.posters(type, id).map { PosterList(id, it) })
            }
        }

    /** The selected category's posters, less the watched films when those are hidden. */
    val items: StateFlow<PosterList?> = combine(allItems, hideWatched, watchedIds, markedHere) { list, hide, watched, kept ->
        if (list == null || !hide || watched.isEmpty()) list
        else list.items.filter { it.id !in watched || it.id in kept }.let { shown -> list.copy(items = shown, hiddenWatched = list.items.size - shown.size) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Last item that had focus: restored after returning from the player/details, and the tab's
     * entry point when coming down from the tab bar. Compose state, so modifiers follow it. */
    var lastFocusedId by mutableStateOf<Long?>(null)

    /** Whether focus was last in the poster grid (true) or the category list (false). */
    var focusInGrid by mutableStateOf(false)

    /** In For you: whether that focus was in the Watchlist row above the picks. */
    var focusInWatchlist by mutableStateOf(false)

    fun selectCategory(id: String) {
        requestedCategory.value = id
    }

    /** Moves [item] by [delta] places in Favourites, as shown in [shown]. */
    fun moveFavorite(item: PosterItem, delta: Int, shown: List<PosterItem>) {
        save("move the favourite") { library.moveFavorite(type, shown.map { it.id }, item.id, delta) }
    }

    private val favourites = dev.jbos.tv.ui.common.FavouriteToggles(viewModelScope, type, library, favoriteIds)

    /** Adds or removes [item] from Favourites; returns whether it is now a favourite. */
    fun toggleFavorite(item: PosterItem): Boolean = favourites.toggle(item.id)

    /** Takes [item] off the Watchlist (its Remove): never adds it, whatever has loaded yet. */
    /** Returns whether Undo puts [item] back (see [FavouriteToggles.remove]). */
    fun removeFavorite(item: PosterItem): Boolean = favourites.remove(item.id)

    /** Puts back the favourite removed last, in its old place. */
    fun undoFavoriteRemoval() = favourites.undo()

    /** A save from a key press: a failure is logged, not thrown (it would crash the app). */
    private fun save(what: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                dev.jbos.data.log.JbosLog.w("Browser", "Couldn't $what", e)
            }
        }
    }
}
