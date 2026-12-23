package dev.jbos.tv.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.TraktRepository
import dev.jbos.data.repo.TraktSignIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Settings → Trakt (TODO 26): connect the current profile to Trakt, or disconnect it. */
class TraktViewModel(private val repo: TraktRepository) : ViewModel() {
    val available: Boolean get() = repo.available

    /** The profile's Trakt username ("" if unnamed), or null when not connected. */
    val connectedAs: StateFlow<String?> = repo.connectedAs.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val signIn: StateFlow<TraktSignIn> = repo.signIn

    /** The one button: connect, cancel the code on screen, or disconnect. */
    fun onButton() {
        when {
            signIn.value is TraktSignIn.Waiting || signIn.value is TraktSignIn.Starting -> repo.cancelSignIn()
            connectedAs.value != null -> viewModelScope.launch { runCatching { repo.disconnect() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; dev.jbos.data.log.JbosLog.w("Trakt", "Couldn't disconnect", it) } }
            else -> repo.startSignIn()
        }
    }
}
