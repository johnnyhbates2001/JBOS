package dev.jbos.tv.ui.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.epgIds
import dev.jbos.domain.NowNext
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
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
import kotlinx.coroutines.launch

data class ChannelList(val categoryId: String, val channels: List<Channel>)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class LiveViewModel(repo: CatalogRepository, private val library: LibraryRepository, epg: EpgRepository) : ViewModel() {

    /** null while loading. Eagerly shared so returning from the player shows data instantly. */
    val categories: StateFlow<List<Category>?> = repo.categories(ContentType.LIVE)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Favourite channel ids, for the stars in the list. */
    val favoriteIds: StateFlow<Set<Long>> = library.favoriteIds(ContentType.LIVE)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val requestedCategory = MutableStateFlow<String?>(null)

    /**
     * The highlighted category: the one the user focused, else the first. An empty Favourites
     * category is skipped as the default, so a first visit opens on real channels.
     */
    val selectedCategoryId: StateFlow<String?> = combine(categories, requestedCategory, favoriteIds) { cats, requested, favs ->
        if (cats.isNullOrEmpty()) null
        else requested?.takeIf { r -> cats.any { it.id == r } }
            ?: cats.firstOrNull { !(it.id == Category.FAVORITES_ID && favs.isEmpty()) }?.id
            ?: cats.first().id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Channels of the selected category; null while that category is loading. */
    val channels: StateFlow<ChannelList?> = selectedCategoryId
        // Scrolling quickly through categories shouldn't run a query per step.
        .debounce(120)
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flow { emit(null) }
            else flow {
                emit(null)
                emitAll(repo.channels(id).map { ChannelList(id, it) })
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What's on now and next, by guide id, for the channels on screen. Empty without a guide. */
    val nowNext: StateFlow<Map<String, NowNext>> = channels
        .map { it?.channels?.epgIds().orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { ids -> epg.nowNext(ids) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Last item that had focus: restored after returning from the player/details, and the tab's
     * entry point when coming down from the tab bar. Compose state, so modifiers follow it. */
    var lastFocusedChannelId by mutableStateOf<Long?>(null)

    /** Whether focus was last in the item list (true) or the category list (false). */
    var focusInChannels by mutableStateOf(false)

    fun selectCategory(id: String) {
        requestedCategory.value = id
    }

    /** Adds or removes [channel] from Favourites; returns whether it is now a favourite. */
    fun toggleFavorite(channel: Channel): Boolean {
        val nowFavorite = channel.id !in favoriteIds.value
        viewModelScope.launch { library.setFavorite(ContentType.LIVE, channel.id, nowFavorite) }
        return nowFavorite
    }
}
