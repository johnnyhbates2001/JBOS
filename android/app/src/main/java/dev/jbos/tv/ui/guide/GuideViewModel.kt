package dev.jbos.tv.ui.guide

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.GuideState
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.Channel
import dev.jbos.domain.ChannelList
import dev.jbos.data.repo.epgIds
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.EpgProgramme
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** The channels of one category. */
data class GuideChannels(val categoryId: String, val channels: List<Channel>)

/** Programmes for the channels of one category, inside one time window. */
data class GuidePage(val categoryId: String, val windowStartMs: Long, val programmes: Map<String, List<EpgProgramme>>)

/**
 * The TV guide: live categories on the left, a grid of channels against time on the right.
 *
 * The grid shows [WINDOW_MS] at a time from [windowStartMs]. A shared time cursor picks the
 * highlighted programme in the focused row; Left/Right step it a programme at a time and slide
 * the window along when it reaches an edge.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class GuideViewModel(
    private val repo: CatalogRepository,
    private val epg: EpgRepository,
    private val library: LibraryRepository,
    settings: SettingsStore? = null,
) : ViewModel() {

    /** Muted preview of the focused channel (off for providers that allow one connection). */
    val livePreviews: StateFlow<Boolean> = (settings?.livePreviews ?: flowOf(false))
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    suspend fun streamUrl(channel: Channel): String = repo.liveStreamUrl(channel.id)

    val categories: StateFlow<List<Category>?> = repo.categories(ContentType.LIVE)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Favourite channel ids, for the stars. */
    val favoriteIds: StateFlow<Set<Long>> = library.favoriteIds(ContentType.LIVE)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Channels that failed to play recently: greyed out in the grid. */
    val failedIds: StateFlow<Set<Long>> = library.failedChannelIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Moves [channel] one place up (−1) or down (+1) in Favourites or in one of the user's lists, as shown in [shown]. */
    fun moveFavorite(channel: Channel, delta: Int, shown: List<Channel>, categoryId: String = Category.FAVORITES_ID) {
        val listId = Category.channelListOf(categoryId)
        viewModelScope.launch {
            if (listId != null) library.moveInChannelList(listId, shown.map { it.id }, channel.id, delta)
            else library.moveFavorite(ContentType.LIVE, shown.map { it.id }, channel.id, delta)
        }
    }

    /** The user's own channel lists. */
    val channelLists: StateFlow<List<ChannelList>> = library.channelLists()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    suspend fun listsContaining(channel: Channel): Set<Long> = library.listsContaining(channel.id)

    fun setInList(listId: Long, channel: Channel, inList: Boolean) {
        viewModelScope.launch { library.setInChannelList(listId, channel.id, inList) }
    }

    /** Creates a list called [name] holding [channel]. */
    fun createListWith(name: String, channel: Channel) {
        viewModelScope.launch {
            val listId = library.createChannelList(name)
            library.setInChannelList(listId, channel.id, true)
        }
    }

    /** Adds or removes [channel] from Favourites; returns whether it is now one. */
    fun toggleFavorite(channel: Channel): Boolean {
        val add = channel.id !in favoriteIds.value
        if (add) {
            viewModelScope.launch { library.setFavorite(ContentType.LIVE, channel.id, true) }
        } else {
            // A failed removal mustn't surface later, from Undo's await(), and crash the app.
            lastRemoval = viewModelScope.async {
                runCatching { library.removeFavorite(ContentType.LIVE, channel.id) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; dev.jbos.data.log.JbosLog.w("Guide", "Couldn't remove the favourite", it) }
                    .getOrNull()
            }
        }
        return add
    }

    private var lastRemoval: Deferred<(suspend () -> Unit)?>? = null

    /** Puts back the favourite removed last, in its old place. */
    fun undoFavoriteRemoval() {
        val removal = lastRemoval ?: return
        lastRemoval = null
        viewModelScope.launch { removal.await()?.invoke() }
    }

    private val requestedCategory = MutableStateFlow<String?>(null)

    val selectedCategoryId: StateFlow<String?> = combine(categories, requestedCategory) { cats, requested ->
        if (cats.isNullOrEmpty()) null
        else requested?.takeIf { r -> cats.any { it.id == r } }
            // Favourites/Continue watching may be empty; start on the first real category.
            ?: cats.firstOrNull { !it.isVirtual }?.id
            ?: cats.first().id
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val channels: StateFlow<GuideChannels?> = selectedCategoryId
        .debounce(120)
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id == null) flowOf<GuideChannels?>(null)
            else flow {
                emit(null)
                // Channels that failed recently are hidden when the user asked for that, else greyed out.
                emitAll(
                    combine(repo.channels(id), library.failedChannelIds(), repo.hideDeadChannels()) { list, failed, hide ->
                        GuideChannels(id, if (hide) list.filterNot { it.id in failed } else list)
                    },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val windowStart = MutableStateFlow(floorToSlot(System.currentTimeMillis()))

    /** Start of the visible time window, as Compose state for the ruler. */
    val windowStartMs: StateFlow<Long> = windowStart

    /** Programmes of the selected category's channels in the visible window; null while loading. */
    val page: StateFlow<GuidePage?> = combine(channels, windowStart) { list, start -> list to start }
        .flatMapLatest { (list, start) ->
            if (list == null) flowOf<GuidePage?>(null)
            else epg.programmes(list.channels.epgIds(), start, start + WINDOW_MS)
                .map<Map<String, List<EpgProgramme>>, GuidePage?> { GuidePage(list.categoryId, start, it) }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val guideState: StateFlow<GuideState> = epg.state
    val updatedAt: StateFlow<Long?> = epg.updatedAt().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The time whose programme is highlighted. Only a catch-up channel's row (TODO 1) shows it in
     * the past; other rows never go earlier than now.
     */
    private var cursor by mutableLongStateOf(System.currentTimeMillis())

    /** [archiveFromMs]: how far back the focused row's channel keeps programmes; null without catch-up. */
    fun cursorMs(archiveFromMs: Long? = null): Long =
        if (archiveFromMs != null) maxOf(cursor, archiveFromMs) else maxOf(cursor, System.currentTimeMillis())

    /** How far back [channel]'s archive goes, or null when it has no catch-up. */
    fun archiveFrom(channel: Channel): Long? = channel.archiveDays.takeIf { it > 0 }?.let { days ->
        System.currentTimeMillis() - minOf(days, EpgRepository.CATCHUP_MAX_DAYS) * DAY_MS
    }

    /** Focus moved to a row: one without catch-up can't show the past, so the guide comes back to now. */
    fun onRowFocused(archiveFromMs: Long?) {
        when {
            archiveFromMs == null -> if (cursor < System.currentTimeMillis()) resetToNow()
            // A shorter archive than the row before: the guide comes forward to where this one's starts.
            cursor < archiveFromMs -> {
                cursor = archiveFromMs
                windowStart.value = floorToSlot(archiveFromMs)
            }
        }
    }

    var lastFocusedChannelId by mutableStateOf<Long?>(null)
    var focusInGrid by mutableStateOf(false)

    fun selectCategory(id: String) {
        requestedCategory.value = id
    }

    fun refreshGuide() = epg.refresh()

    /** The programme on at the cursor in [programmes], if any. */
    fun programmeAtCursor(programmes: List<EpgProgramme>?, archiveFromMs: Long? = null): EpgProgramme? {
        val at = cursorMs(archiveFromMs)
        return programmes?.firstOrNull { it.isOnAt(at) }
    }

    /** Right: move to the next programme (or half hour when there's no data). Always handled. */
    fun moveRight(programmes: List<EpgProgramme>?, archiveFromMs: Long? = null) {
        val now = System.currentTimeMillis()
        val at = cursorMs(archiveFromMs)
        val current = programmes?.firstOrNull { it.isOnAt(at) }
        val target = current?.stopMs
            ?: programmes?.firstOrNull { it.startMs > at }?.startMs
            ?: (floorToSlot(at) + SLOT_MS)
        cursor = minOf(target, floorToSlot(now) + MAX_AHEAD_MS)
        // Keep the highlighted programme's start on screen with some room after it.
        if (cursor >= windowStart.value + WINDOW_MS - SLOT_MS) {
            windowStart.value = floorToSlot(cursor) - SLOT_MS
        }
    }

    /**
     * Left: move to the previous programme. Returns false when already on what's on now, so the
     * key falls through and focus moves to the categories.
     */
    fun moveLeft(programmes: List<EpgProgramme>?, archiveFromMs: Long? = null): Boolean {
        val at = cursorMs(archiveFromMs)
        // Read after the cursor, so a cursor at "now" counts as now.
        val now = System.currentTimeMillis()
        // A catch-up channel's row goes back through its archive; others stop at what's on now.
        val floor = archiveFromMs ?: now
        val current = programmes?.firstOrNull { it.isOnAt(at) }
        if (at <= floor || (current != null && current.startMs <= floor)) return false
        val probe = (current?.startMs ?: at) - 1
        val previous = programmes?.firstOrNull { it.isOnAt(probe) }
        cursor = maxOf(previous?.startMs ?: floorToSlot(probe), floor)
        if (cursor < windowStart.value) {
            windowStart.value = maxOf(floorToSlot(cursor), floorToSlot(floor))
        }
        return true
    }

    /** Fast-forward: the window jumps [PAGE_MS] ahead; the cursor goes to its start. */
    fun pageAhead(archiveFromMs: Long? = null) {
        val now = System.currentTimeMillis()
        val last = floorToSlot(now) + MAX_AHEAD_MS - WINDOW_MS
        // Never backwards: moving right can take the window past `last` already.
        val start = maxOf(windowStart.value, minOf(windowStart.value + PAGE_MS, maxOf(last, floorToSlot(now))))
        windowStart.value = start
        // A catch-up row paged back into its archive keeps the cursor in the window it now shows.
        cursor = maxOf(start, archiveFromMs ?: now)
    }

    /** Rewind: the window jumps [PAGE_MS] back, but not before now. Returns false when already at now. */
    fun pageBack(archiveFromMs: Long? = null): Boolean {
        val now = System.currentTimeMillis()
        val floor = floorToSlot(archiveFromMs ?: now)
        if (windowStart.value <= floor) return false
        val start = maxOf(windowStart.value - PAGE_MS, floor)
        windowStart.value = start
        cursor = if (archiveFromMs != null) maxOf(start, archiveFromMs) else maxOf(start, now)
        return true
    }

    /** Back to now: used when the guide is opened again, and by Play/Pause in the grid. */
    fun resetToNow() {
        cursor = System.currentTimeMillis()
        windowStart.value = floorToSlot(cursor)
    }

    companion object {
        const val SLOT_MS = 30 * 60 * 1000L
        const val WINDOW_MS = 4 * SLOT_MS
        /** How far Fast-forward and Rewind move the window. */
        const val PAGE_MS = 4 * SLOT_MS
        /** The guide download keeps about 30 hours ahead. */
        const val MAX_AHEAD_MS = 28 * 60 * 60 * 1000L

        private const val DAY_MS = 24 * 60 * 60 * 1000L

        fun floorToSlot(ms: Long): Long = ms - Math.floorMod(ms, SLOT_MS)
    }
}
