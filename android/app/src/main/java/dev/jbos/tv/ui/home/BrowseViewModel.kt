package dev.jbos.tv.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/** The sections opened from the home page, as tabs so you can switch without going back. */
enum class BrowseTab(val title: String) {
    GUIDE("TV Guide"), MOVIES("Movies"), SERIES("TV Shows"), SEARCH("Search")
}

/** Browse-level UI state that must survive trips to the player or detail screens. */
class BrowseViewModel(initialTab: BrowseTab) : ViewModel() {
    var selectedTab by mutableIntStateOf(initialTab.ordinal)

    /** How many times the page has become visible (RESUMED). Survives it leaving composition. */
    var resumeCount by mutableIntStateOf(0)
        private set

    private var restoreRequested by mutableStateOf(false)
    private var restoreRequestedAt by mutableIntStateOf(-1)

    /**
     * True right after returning from a screen opened from the tab content: the tab should put
     * focus back on the item the user left from (instead of the tab bar).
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
