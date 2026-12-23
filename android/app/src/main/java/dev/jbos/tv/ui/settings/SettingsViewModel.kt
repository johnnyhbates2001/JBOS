package dev.jbos.tv.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.AccountRepository
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.GuideState
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.Reminder
import dev.jbos.domain.ChannelList
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.data.store.BackgroundSyncRun
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.AccountStatus
import dev.jbos.tv.ui.common.Format
import dev.jbos.xtream.LiveFormat
import dev.jbos.xtream.XtreamCredentials
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.HomeSlot
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A row in Settings → Home page. [pinned]: a category the user added, removed rather than hidden. */
data class HomeRowSetting(val key: String, val title: String, val visible: Boolean, val pinned: Boolean)

data class StatusState(val loading: Boolean = false, val status: AccountStatus? = null, val error: String? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val accounts: AccountRepository,
    private val settings: SettingsStore,
    private val catalog: CatalogRepository,
    private val epg: EpgRepository,
    /** Schedules or cancels the nightly sync job. */
    private val applyNightlySync: (Boolean) -> Unit = {},
    private val library: LibraryRepository? = null,
) : ViewModel() {
    /** The user's own channel lists, managed here. */
    val channelLists: StateFlow<List<ChannelList>> = (library?.channelLists() ?: flowOf(emptyList()))
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun renameList(list: ChannelList, name: String) {
        if (name.isBlank()) return
        save { library?.renameChannelList(list.id, name) }
    }

    fun deleteList(list: ChannelList) {
        save { library?.deleteChannelList(list.id) }
    }

    fun moveList(list: ChannelList, delta: Int) {
        save { library?.moveChannelList(list.id, delta) }
    }

    /** Home's rows for Settings → Home page, with pinned categories named. */
    val homeRows: StateFlow<List<HomeRowSetting>> = combine(
        catalog.homeLayout(), catalog.namedCategories(ContentType.MOVIE), catalog.namedCategories(ContentType.SERIES),
    ) { layout, movieCats, seriesCats ->
        layout.entries.mapNotNull { e ->
            when (val slot = e.slot) {
                is HomeSlot.BuiltIn -> HomeRowSetting(slot.key, slot.row.title, e.visible, pinned = false)
                is HomeSlot.Pinned -> {
                    val cats = if (slot.type == ContentType.MOVIE) movieCats else seriesCats
                    val name = cats.firstOrNull { it.id == slot.categoryId }?.name ?: return@mapNotNull null
                    HomeRowSetting(slot.key, (if (slot.type == ContentType.MOVIE) "Movies: " else "TV Shows: ") + name, e.visible, pinned = true)
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun moveHomeRow(key: String, delta: Int) {
        save { catalog.updateHomeLayout { it.move(key, delta) } }
    }

    fun setHomeRowVisible(key: String, visible: Boolean) {
        save { catalog.updateHomeLayout { it.setVisible(key, visible) } }
    }

    fun unpinHomeRow(key: String) {
        val slot = HomeSlot.parse(key) as? HomeSlot.Pinned ?: return
        save { catalog.updateHomeLayout { it.unpin(slot.type, slot.categoryId) } }
    }

    /** Whether programmes matching what you follow pop up as they start. */
    val remindFollows: StateFlow<Boolean> = settings.remindFollows.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setRemindFollows(on: Boolean) {
        save { settings.setRemindFollows(on) }
    }

    /** The reminders set and still to come, soonest first. */
    val reminders: StateFlow<List<Reminder>> = catalog.reminders().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun cancelReminder(reminder: Reminder) {
        viewModelScope.launch { runCatching { catalog.clearReminders(listOf(reminder.key)) } }
    }

    /** Keywords for "Coming up for you" on Home. */
    val follows: StateFlow<List<String>> = catalog.follows().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun setFollowing(keyword: String, follow: Boolean) {
        if (keyword.isBlank()) return
        save { catalog.setFollowing(keyword, follow) }
    }

    val navigationSounds: StateFlow<Boolean> = settings.navigationSounds.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val autoplayNext: StateFlow<Boolean> = settings.autoplayNext.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val autoSkipIntros: StateFlow<Boolean> = settings.autoSkipIntros.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setAutoSkipIntros(enabled: Boolean) {
        save { settings.setAutoSkipIntros(enabled) }
    }
    fun setAutoplayNext(enabled: Boolean) {
        save { settings.setAutoplayNext(enabled) }
    }

    fun setNavigationSounds(enabled: Boolean) {
        save { settings.setNavigationSounds(enabled) }
    }

    val nightlySync: StateFlow<Boolean> = settings.nightlySync.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val lastBackgroundSync: StateFlow<BackgroundSyncRun?> = settings.lastBackgroundSync.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setNightlySync(enabled: Boolean) {
        save {
            settings.setNightlySync(enabled)
            runCatching { applyNightlySync(enabled) }
        }
    }

    val credentials: StateFlow<XtreamCredentials?> =
        accounts.credentials.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val liveFormat: StateFlow<LiveFormat> = settings.liveFormat.stateIn(viewModelScope, SharingStarted.Eagerly, LiveFormat.TS)

    val livePreviews: StateFlow<Boolean> = settings.livePreviews.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val matchFrameRate: StateFlow<Boolean> = settings.matchFrameRate.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setMatchFrameRate(enabled: Boolean) {
        save { settings.setMatchFrameRate(enabled) }
    }

    val lastSync: StateFlow<Long?> = accounts.credentials
        .flatMapLatest { c -> if (c == null) flowOf(null) else settings.lastSyncEpochMs(c.accountId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _status = MutableStateFlow(StatusState())
    val status: StateFlow<StatusState> = _status.asStateFlow()

    init { refreshStatus() }

    fun refreshStatus() {
        _status.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val s = accounts.refreshStatus()
                _status.value = StatusState(status = s)
            } catch (e: Exception) {
                _status.update { it.copy(loading = false, error = Format.error(e)) }
            }
        }
    }

    // ---------- The provider's server URLs (TODO 23) ----------

    val servers: StateFlow<List<String>> = accounts.servers.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _serverTimes = MutableStateFlow<Map<String, Long?>>(emptyMap())
    /** Each server's answer time from the last "Test all", in ms; null if it failed. */
    val serverTimes: StateFlow<Map<String, Long?>> = _serverTimes.asStateFlow()

    private val _serverMessage = MutableStateFlow<String?>(null)
    /** "Checking…", or why a server couldn't be added. */
    val serverMessage: StateFlow<String?> = _serverMessage.asStateFlow()

    fun addServer(url: String) {
        _serverMessage.value = "Checking the address…"
        viewModelScope.launch {
            _serverMessage.value = try {
                accounts.addServer(url)
                null
            } catch (e: Exception) {
                "Couldn't add it: " + Format.error(e)
            }
        }
    }

    fun useServer(url: String) {
        save {
            accounts.useServer(url)
            refreshStatus()
        }
    }

    fun removeServer(url: String) {
        save { accounts.removeServer(url) }
    }

    fun testServers() {
        _serverMessage.value = "Testing…"
        save(onError = { _serverMessage.value = "Couldn't test them: " + Format.error(it) }) {
            _serverTimes.value = accounts.timeServers()
            _serverMessage.value = null
        }
    }

    /** Whether country tags ("UK| ", "UK: ", "EN - ") are removed from names. */
    val stripPrefixes: StateFlow<Boolean> = catalog.stripPrefixes().stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setStripPrefixes(enabled: Boolean) {
        save { catalog.setStripPrefixes(enabled) }
    }

    /** Copies of categories in other formats (HEVC, SD) that are hidden. */
    val hiddenFormats: StateFlow<Set<CategoryFormat>> = catalog.hiddenFormats().stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun setFormatHidden(format: CategoryFormat, hidden: Boolean) {
        save { catalog.setFormatHidden(format, hidden) }
    }

    /** Whether heading rows such as "##### NEWS #####" are left out of lists. */
    val hideSeparators: StateFlow<Boolean> = catalog.hideSeparators().stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setHideSeparators(hide: Boolean) {
        save { catalog.setHideSeparators(hide) }
    }

    /** Hide live channels that failed to play recently, instead of greying them out. */
    val hideDeadChannels: StateFlow<Boolean> = catalog.hideDeadChannels().stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setHideDeadChannels(hide: Boolean) {
        save { catalog.setHideDeadChannels(hide) }
    }

    /** Browse by the provider's own categories instead of JBOS's genres. */
    val providerCategories: StateFlow<Boolean> = catalog.useProviderCategories().stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setProviderCategories(on: Boolean) {
        save { catalog.setUseProviderCategories(on) }
    }

    val guideState: StateFlow<GuideState> = epg.state
    val guideUpdatedAt: StateFlow<Long?> = epg.updatedAt().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun updateGuide() = epg.refresh()

    fun setLiveFormat(format: LiveFormat) {
        save { settings.setLiveFormat(format) }
    }

    fun setLivePreviews(enabled: Boolean) {
        save { settings.setLivePreviews(enabled) }
    }

    fun signOut(onDone: () -> Unit) {
        save {
            accounts.signOut()
            onDone()
        }
    }

    /** A setting saved from a key press: a failure (a full disk, say) is logged, not thrown, which would crash the app. */
    private fun save(onError: (Exception) -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                dev.jbos.data.log.JbosLog.w("Settings", "Couldn't save a setting", e)
                onError(e)
            }
        }
    }
}
