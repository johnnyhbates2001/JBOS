package dev.jbos.tv.ui.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.RailEntry

enum class Section(val entry: RailEntry) {
    HOME(RailEntry("Home", JbosIcons.Home)),
    LIVE(RailEntry("Live", JbosIcons.Live)),
    MOVIES(RailEntry("Movies", JbosIcons.Movies)),
    SERIES(RailEntry("Series", JbosIcons.Series)),
    /** Sport replays, split out of the films (TODO 50). */
    SPORT(RailEntry("Sport", JbosIcons.Sport)),
    SEARCH(RailEntry("Search", JbosIcons.Search)),
    SETTINGS(RailEntry("Settings", JbosIcons.Settings)),
}

/** Shell-level UI state that must survive trips to the player or detail screens. */
class ShellViewModel(initialSection: Section = Section.HOME) : ViewModel() {
    var selected by mutableStateOf(initialSection)

    /** A category to open in Movies or Series ("See all" on a Home row), until that section has. */
    var openCategory by mutableStateOf<String?>(null)

    /** Artwork behind the current section (blurred). Sections set it as focus moves. */
    var backdropUrl by mutableStateOf<String?>(null)

    /** How many times the shell has become visible (RESUMED). Survives leaving composition. */
    var resumeCount by mutableIntStateOf(0)
        private set

    private var restoreRequested by mutableStateOf(false)
    private var restoreRequestedAt by mutableIntStateOf(-1)

    /**
     * True right after returning from a screen opened from a section: the section should put
     * focus back on the item the user left from (instead of the rail).
     */
    val shouldRestoreContentFocus: Boolean
        get() = restoreRequested && resumeCount > restoreRequestedAt

    fun onResumed() { resumeCount++ }

    /** Call when navigating away from section content (to the player, details…). */
    fun requestRestoreOnReturn() {
        restoreRequested = true
        restoreRequestedAt = resumeCount
    }

    fun onRestoreDone() { restoreRequested = false }
}
