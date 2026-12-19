package dev.jbos.tv.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/** Home-level UI state that must survive trips to the player or detail screens. */
class HomeViewModel : ViewModel() {
    var selectedTab by mutableIntStateOf(0)

    /**
     * Set when we navigate away from a tab's content (to the player or a detail page). When Home is
     * shown again, the tab puts focus back on the item the user left from instead of the tab bar.
     */
    var restoreContentFocus by mutableStateOf(false)
}

enum class HomeTab(val title: String) { LIVE("Live"), MOVIES("Movies"), SERIES("Series"), SETTINGS("Settings") }
