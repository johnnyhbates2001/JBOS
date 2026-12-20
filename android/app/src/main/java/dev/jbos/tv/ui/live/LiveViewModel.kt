package dev.jbos.tv.ui.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.Programme
import dev.jbos.tv.ui.components.GUIDE_WINDOW_MS
import dev.jbos.tv.ui.components.guideWindowStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ChannelList(val categoryId: String, val channels: List<Channel>)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class LiveViewModel(
    private val repo: CatalogRepository,
    private val epg: EpgRepository,
    settings: SettingsStore,
    private val library: LibraryRepository,
) : ViewModel() {

    val favouriteIds: StateFlow<Set<Long>> = library.favouriteChannelIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /**
     * The provider's categories, with "Favourites" first once there are any.
     * null while loading. Eagerly shared so returning from the player shows data instantly.
     */
    val categories: StateFlow<List<Category>?> = combine(repo.categories(ContentType.LIVE), favouriteIds) { cats, favs ->
        if (favs.isEmpty()) cats else listOf(Category(FAVOURITES, ContentType.LIVE, "Favourites")) + cats
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val requestedCategory = MutableStateFlow<String?>(null)

    /** The highlighted category: the one the user focused, else the first. */
    val selectedCategoryId: StateFlow<String?> = combine(categories, requestedCategory) { cats, requested ->
        if (cats.isNullOrEmpty()) null
        else requested?.takeIf { r -> cats.any { it.id == r } } ?: cats.first().id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Channels of the selected category; null while that category is loading. */
    val channels: StateFlow<ChannelList?> = selectedCategoryId
        // Moving quickly along the pills shouldn't run a query per step.
        .debounce(120)
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flow { emit(null) }
            else flow {
                emit(null)
                val source = if (id == FAVOURITES) library.favouriteChannels() else repo.channels(id)
                emitAll(source.map { ChannelList(id, it) })
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Wall clock for the guide's now-line, ticking every 30 s. */
    val nowMs: StateFlow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(30_000)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, System.currentTimeMillis())

    private val windowStart = nowMs.map(::guideWindowStart).distinctUntilChanged()
    private val visibleIds = MutableStateFlow<List<Long>>(emptyList())

    /** Guide programmes for the rows on screen, by stream id. */
    val programmes: StateFlow<Map<Long, List<Programme>>> =
        combine(visibleIds.debounce(250).distinctUntilChanged(), windowStart) { ids, start -> ids to start }
            .flatMapLatest { (ids, start) -> epg.programmes(ids, start, start + GUIDE_WINDOW_MS) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val livePreviews: StateFlow<Boolean> = settings.livePreviews.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // Fetch guide data for whatever scrolls into view (and again when the window moves on).
        combine(visibleIds.debounce(400), windowStart) { ids, _ -> ids }
            .onEach { ids -> launch { epg.refresh(ids) } }
            .launchIn(viewModelScope)
    }

    private fun launch(block: suspend () -> Unit) = viewModelScope.launch { runCatching { block() } }

    fun onVisible(ids: List<Long>) { visibleIds.value = ids }

    /** Last item that had focus: restored after returning from the player, and the section's
     * entry point when coming from the rail. Compose state, so modifiers follow it. */
    var lastFocusedChannelId by mutableStateOf<Long?>(null)

    /** The channel shown in the preview and info panel (last focused row). */
    var focusedChannel by mutableStateOf<Channel?>(null)

    /** Whether focus was last in the guide rows (true) or the category pills (false). */
    var focusInChannels by mutableStateOf(false)

    fun selectCategory(id: String) {
        requestedCategory.value = id
    }

    suspend fun streamUrl(channel: Channel): String = repo.liveStreamUrl(channel.id)

    fun toggleFavourite(channel: Channel) {
        viewModelScope.launch { runCatching { library.toggleFavouriteChannel(channel.id) } }
    }

    companion object {
        /** Id of the pseudo-category holding favourite channels. */
        const val FAVOURITES = "jbos:favourites"
    }
}
