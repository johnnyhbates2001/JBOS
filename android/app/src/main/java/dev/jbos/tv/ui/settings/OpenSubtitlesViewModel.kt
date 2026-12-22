package dev.jbos.tv.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.repo.SubtitleRepository
import dev.jbos.data.store.OpenSubtitlesStore
import dev.jbos.data.store.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Settings > Playback > Subtitles: the household's OpenSubtitles account, for more downloads a day. */
class OpenSubtitlesViewModel(
    private val subtitles: SubtitleRepository,
    store: OpenSubtitlesStore,
    private val settings: SettingsStore,
) : ViewModel() {
    /** Whether subtitles can be found online at all (this build has an OpenSubtitles key). */
    val available: Boolean get() = subtitles.available

    /** The signed-in username, or null. */
    val signedInAs: StateFlow<String?> = store.account.map { it?.username }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The language looked for online (OpenSubtitles' code). */
    val language: StateFlow<String> = settings.subtitles.map { it.online }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "en")

    fun setLanguage(code: String) {
        viewModelScope.launch { settings.setOnlineSubtitleLanguage(code) }
    }

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun signIn(username: String, password: String) {
        _message.value = "Signing in…"
        viewModelScope.launch {
            _message.value = try {
                if (subtitles.signIn(username, password)) null else "OpenSubtitles didn't accept that username and password."
            } catch (e: Exception) {
                "Couldn't reach OpenSubtitles. Try again later."
            }
        }
    }

    fun signOut() {
        _message.value = null
        viewModelScope.launch { subtitles.signOut() }
    }
}
