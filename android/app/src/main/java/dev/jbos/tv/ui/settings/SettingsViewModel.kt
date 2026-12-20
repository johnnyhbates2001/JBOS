package dev.jbos.tv.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.AccountRepository
import dev.jbos.data.repo.CatalogRepository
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StatusState(val loading: Boolean = false, val status: AccountStatus? = null, val error: String? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel(
    private val accounts: AccountRepository,
    private val settings: SettingsStore,
    private val catalog: CatalogRepository,
) : ViewModel() {
    val credentials: StateFlow<XtreamCredentials?> =
        accounts.credentials.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val liveFormat: StateFlow<LiveFormat> = settings.liveFormat.stateIn(viewModelScope, SharingStarted.Eagerly, LiveFormat.TS)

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

    /** Whether country tags ("UK| ", "UK: ", "EN - ") are removed from names. */
    val stripPrefixes: StateFlow<Boolean> = catalog.stripPrefixes().stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setStripPrefixes(enabled: Boolean) {
        viewModelScope.launch { catalog.setStripPrefixes(enabled) }
    }

    fun setLiveFormat(format: LiveFormat) {
        viewModelScope.launch { settings.setLiveFormat(format) }
    }

    fun signOut(onDone: () -> Unit) {
        viewModelScope.launch {
            accounts.signOut()
            onDone()
        }
    }
}
