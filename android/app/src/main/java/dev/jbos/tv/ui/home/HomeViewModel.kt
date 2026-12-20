package dev.jbos.tv.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.InProgress
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.Channel
import dev.jbos.domain.Movie
import dev.jbos.domain.MovieDetails
import dev.jbos.domain.Programme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The featured film; [details] arrives later (backdrop and plot) or never. */
data class Featured(val movie: Movie, val details: MovieDetails? = null)

/** Live now row: a preview of the last channel, then favourites (or recent channels until there are favourites). */
data class LiveNow(val preview: Channel?, val tiles: List<Channel>) {
    val isEmpty get() = preview == null && tiles.isEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val catalog: CatalogRepository,
    library: LibraryRepository,
    private val epg: EpgRepository,
    settings: SettingsStore,
    private val apps: InstalledApps,
) : ViewModel() {

    // null until first loaded, so Home doesn't take focus on a half-built screen.
    private val continueLoaded: StateFlow<List<InProgress>?> = library.continueWatching()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val recentLoaded: StateFlow<List<Movie>?> = catalog.recentlyAddedMovies(20)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val continueWatching: StateFlow<List<InProgress>> = continueLoaded.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recentlyAdded: StateFlow<List<Movie>> = recentLoaded.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val featuredDetails = MutableStateFlow<MovieDetails?>(null)

    /** Newest film with a poster; its details are fetched once for the backdrop and plot. */
    val featured: StateFlow<Featured?> = combine(
        recentlyAdded.map { list -> list.firstOrNull { it.posterUrl != null } ?: list.firstOrNull() }.distinctUntilChanged(),
        featuredDetails,
    ) { movie, details -> movie?.let { Featured(it, details?.takeIf { d -> d.movie.id == it.id }) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val liveLoaded: StateFlow<LiveNow?> = combine(library.recentChannels(10), library.favouriteChannels()) { recents, favourites ->
        val preview = recents.firstOrNull() ?: favourites.firstOrNull()
        val tiles = (favourites.ifEmpty { recents }).filter { it.id != preview?.id }
        LiveNow(preview, tiles)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val liveNow: StateFlow<LiveNow> = liveLoaded.map { it ?: LiveNow(null, emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveNow(null, emptyList()))

    /** True once the rows that decide where focus starts have loaded. */
    val ready: StateFlow<Boolean> = combine(continueLoaded, recentLoaded, liveLoaded) { a, b, c -> a != null && b != null && c != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val clock = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000)
        }
    }

    /** What's on now, for the Live now channels. */
    val onNow: StateFlow<Map<Long, Programme>> = combine(liveNow, clock) { live, now -> live to now }
        .flatMapLatest { (live, now) ->
            val ids = listOfNotNull(live.preview?.id) + live.tiles.map { it.id }
            viewModelScope.launch { runCatching { epg.refresh(ids) } }
            epg.programmes(ids, now, now + 1).map { map ->
                map.mapNotNull { (id, list) -> list.firstOrNull { it.isOnAt(now) }?.let { id to it } }.toMap()
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val livePreviews: StateFlow<Boolean> = settings.livePreviews.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _apps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val installedApps: StateFlow<List<InstalledApp>> = _apps

    /** Key of the last focused item ("cw:123", "feature:play"…): restored after the player. */
    var lastFocusedKey by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch { _apps.value = apps.list() }
        viewModelScope.launch {
            featured.map { it?.movie?.id }.distinctUntilChanged().collect { id ->
                if (id != null && featuredDetails.value?.movie?.id != id) {
                    featuredDetails.value = runCatching { catalog.movieDetails(id) }.getOrNull()
                }
            }
        }
    }

    fun launchApp(packageName: String) = apps.launch(packageName)

    suspend fun streamUrl(channel: Channel): String = catalog.liveStreamUrl(channel.id)
}
