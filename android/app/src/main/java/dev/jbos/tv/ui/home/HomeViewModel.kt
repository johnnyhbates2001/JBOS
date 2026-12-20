package dev.jbos.tv.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/** Home-level UI state that must survive trips to the player or detail screens. */
class HomeViewModel : ViewModel() {
    var selectedTab by mutableIntStateOf(0)

    /** How many times Home has become visible (RESUMED). Survives Home leaving composition. */
    var resumeCount by mutableIntStateOf(0)
        private set

    private var restoreRequested by mutableStateOf(false)
    private var restoreRequestedAt by mutableIntStateOf(-1)

    /**
     * True right after returning to Home from a screen opened from the tab content: the tab
     * should put focus back on the item the user left from (instead of the tab bar).
     */
    val shouldRestoreContentFocus: Boolean
        get() = restoreRequested && resumeCount > restoreRequestedAt

    fun onResumed() { resumeCount++ }

    /** Call when navigating away from the tab content (to the player, details…). */
    fun requestRestoreOnReturn() {
        restoreRequested = true
        restoreRequestedAt = resumeCount
    }

    fun onRestoreDone() { restoreRequested = false }
}

enum class HomeTab(val title: String) {
    LIVE("Live"), GUIDE("Guide"), MOVIES("Movies"), SERIES("Series"), SEARCH("Search"), SETTINGS("Settings")
}
