package dev.jbos.tv.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.AccountRepository
import dev.jbos.domain.AccountStatus
import dev.jbos.tv.ui.common.Format
import dev.jbos.xtream.XtreamCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnboardingState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val checking: Boolean = false,
    val error: String? = null,
    /** Set after a successful check; the user then confirms with "Save & sync". */
    val validated: XtreamCredentials? = null,
    val status: AccountStatus? = null,
    val saving: Boolean = false,
)

class OnboardingViewModel(private val accounts: AccountRepository) : ViewModel() {
    private val _state = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    init {
        // Pre-fill when editing an existing account.
        viewModelScope.launch {
            accounts.credentials.first()?.let { c ->
                _state.update { it.copy(serverUrl = c.serverUrl, username = c.username, password = c.password) }
            }
        }
    }

    // Editing any field invalidates a previous successful check.
    /** A pasted playlist link with the login in it fills in all three fields (only pasted: typed letter by letter,
     * it would match at the password's first letter). */
    fun onServerUrl(v: String) {
        val pasted = v.length - _state.value.serverUrl.length > 1
        val link = if (pasted) dev.jbos.xtream.XtreamCredentials.fromLink(v) else null
        _state.update {
            if (link != null) it.copy(serverUrl = link.first, username = link.second, password = link.third, validated = null, status = null, error = null)
            else it.copy(serverUrl = v, validated = null, status = null, error = null)
        }
    }
    fun onUsername(v: String) = _state.update { it.copy(username = v, validated = null, status = null, error = null) }
    fun onPassword(v: String) = _state.update { it.copy(password = v, validated = null, status = null, error = null) }

    fun check() {
        val s = _state.value
        if (s.checking) return
        if (s.serverUrl.isBlank() || s.username.isBlank() || s.password.isBlank()) {
            _state.update { it.copy(error = "Please fill in the server URL, username and password.") }
            return
        }
        _state.update { it.copy(checking = true, error = null, validated = null, status = null) }
        viewModelScope.launch {
            try {
                val (creds, status) = accounts.validate(s.serverUrl, s.username, s.password)
                _state.update {
                    // A field edited while it was checking: this result is for the old values.
                    if (it.serverUrl != s.serverUrl || it.username != s.username || it.password != s.password) it.copy(checking = false)
                    else it.copy(checking = false, validated = creds, status = status, serverUrl = creds.serverUrl)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(checking = false, error = Format.error(e)) }
            }
        }
    }

    fun save(onSaved: () -> Unit) {
        val creds = _state.value.validated ?: return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                accounts.save(creds)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                dev.jbos.data.log.JbosLog.w("Onboarding", "Couldn't save the login", e)
                _state.update { it.copy(saving = false, error = "Couldn't save the login: " + Format.error(e)) }
                return@launch
            }
            onSaved()
        }
    }
}
