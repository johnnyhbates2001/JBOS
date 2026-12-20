package dev.jbos.tv.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Tab
import androidx.tv.material3.TabDefaults
import androidx.tv.material3.TabRow
import androidx.tv.material3.TabRowDefaults
import androidx.tv.material3.Text
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.domain.Series
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.live.LiveScreen
import dev.jbos.tv.ui.guide.GuideScreen
import dev.jbos.tv.ui.movies.PosterBrowserScreen
import dev.jbos.tv.ui.search.SearchScreen
import dev.jbos.tv.ui.settings.SettingsScreen
import dev.jbos.tv.ui.theme.JbosColors
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * The "OS" shell: a top tab bar (Live · Guide · Movies · Series · Search · Settings) over the selected tab.
 *
 * Focus model (tvOS-like):
 *  - Initial focus is the selected tab. Moving left/right over tabs switches content immediately.
 *  - Down enters the content at the tab's entry point (where you last were in it, else the
 *    selected category); Up from the top of the content returns to the selected tab.
 *  - Back inside the content jumps to the tab bar; Back on the tab bar exits the app.
 *  - Returning from the player/detail screen restores focus to the item you left from.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    /** The channel, and the category to zap through in the player. */
    onPlayChannel: (Channel, String) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Series) -> Unit,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onManageCategories: (ContentType) -> Unit,
    onSignedOut: () -> Unit,
) {
    val vm = jbosViewModel { HomeViewModel() }
    val tabs = HomeTab.entries
    val tabRequesters = remember { tabs.map { FocusRequester() } }
    var contentHasFocus by remember { mutableStateOf(false) }
    // Where Down from the tab bar lands; each tab decides (see LiveScreen / GuideScreen / PosterBrowserScreen / SettingsScreen).
    val contentEntry = rememberEntryFocus()

    // Home's visibility (RESUMED) drives focus decisions, so they also run on every return from
    // the player or a detail screen, however Navigation keeps Home's composition during transitions.
    val lifecycleOwner = LocalLifecycleOwner.current
    val container = LocalAppContainer.current
    // Keep the TV guide fresh: downloads it if it's missing or older than 12 hours.
    LaunchedEffect(Unit) {
        container.epgRepository.refreshIfStale()
        container.syncManager.syncSeriesIfMissing()
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.onResumed() }
    }
    val restoring = vm.shouldRestoreContentFocus

    // Initial focus: the selected tab, on each resume, unless the content is restoring its focus.
    // Keyed only on the resume count: it must not re-fire when the restore finishes.
    LaunchedEffect(vm.resumeCount) {
        if (vm.resumeCount > 0 && !vm.shouldRestoreContentFocus) {
            withFrameNanos { }
            tabRequesters[vm.selectedTab].tryRequestFocus()
        }
    }
    BackHandler(enabled = contentHasFocus) { tabRequesters[vm.selectedTab].tryRequestFocus() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("JBOS", style = MaterialTheme.typography.titleLarge, color = JbosColors.Accent)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                TabRow(
                    selectedTabIndex = vm.selectedTab,
                    // Re-entering the tab row (pressing Up) lands on the selected tab. (focusRestorer is safe
                    // here: the tab row is not a lazy list, so nothing gets pinned. See FocusMemory.)
                    modifier = Modifier.focusRestorer { tabRequesters[vm.selectedTab] },
                    indicator = { tabPositions, doesTabRowHaveFocus ->
                        TabRowDefaults.PillIndicator(
                            currentTabPosition = tabPositions[vm.selectedTab],
                            doesTabRowHaveFocus = doesTabRowHaveFocus,
                            activeColor = JbosColors.Focused,
                            inactiveColor = JbosColors.SurfaceHigh,
                        )
                    },
                ) {
                    tabs.forEachIndexed { index, tab ->
                        Tab(
                            selected = index == vm.selectedTab,
                            onFocus = { vm.selectedTab = index },
                            modifier = Modifier
                                .focusProperties { down = contentEntry.orDefault() }
                                .focusRequester(tabRequesters[index]),
                            colors = TabDefaults.pillIndicatorTabColors(
                                contentColor = JbosColors.Muted,
                                selectedContentColor = JbosColors.OnBackground,
                                focusedContentColor = JbosColors.OnFocused,
                                focusedSelectedContentColor = JbosColors.OnFocused,
                            ),
                        ) {
                            Text(
                                tab.title,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
            Clock()
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onFocusChanged { contentHasFocus = it.hasFocus },
        ) {
            val onRestored = { vm.onRestoreDone() }
            when (tabs[vm.selectedTab]) {
                HomeTab.LIVE -> LiveScreen(
                    entry = contentEntry,
                    restoreFocus = restoring,
                    restoreKey = vm.resumeCount,
                    onFocusRestored = onRestored,
                    onPlay = { channel, categoryId -> vm.requestRestoreOnReturn(); onPlayChannel(channel, categoryId) },
                )
                HomeTab.GUIDE -> GuideScreen(
                    entry = contentEntry,
                    restoreFocus = restoring,
                    restoreKey = vm.resumeCount,
                    onFocusRestored = onRestored,
                    onPlay = { channel, categoryId -> vm.requestRestoreOnReturn(); onPlayChannel(channel, categoryId) },
                )
                HomeTab.MOVIES -> PosterBrowserScreen(
                    type = ContentType.MOVIE,
                    entry = contentEntry,
                    restoreFocus = restoring,
                    restoreKey = vm.resumeCount,
                    onFocusRestored = onRestored,
                    onOpen = { item -> if (item is Movie) { vm.requestRestoreOnReturn(); onOpenMovie(item) } },
                )
                HomeTab.SERIES -> PosterBrowserScreen(
                    type = ContentType.SERIES,
                    entry = contentEntry,
                    restoreFocus = restoring,
                    restoreKey = vm.resumeCount,
                    onFocusRestored = onRestored,
                    onOpen = { item -> if (item is Series) { vm.requestRestoreOnReturn(); onOpenSeries(item) } },
                )
                HomeTab.SEARCH -> SearchScreen(
                    entry = contentEntry,
                    onPlayChannel = { channel -> onPlayChannel(channel, channel.categoryId.orEmpty()) },
                    onOpenMovie = onOpenMovie,
                    onOpenSeries = onOpenSeries,
                )
                HomeTab.SETTINGS -> SettingsScreen(
                    entry = contentEntry,
                    onChangeAccount = { vm.requestRestoreOnReturn(); onChangeAccount() },
                    onResync = onResync,
                    onManageCategories = onManageCategories,
                    onSignedOut = onSignedOut,
                )
            }
            // Safety net: if a tab couldn't restore focus after we came back, fall back to the tab bar.
            LaunchedEffect(vm.resumeCount) {
                if (restoring) {
                    delay(600)
                    if (vm.shouldRestoreContentFocus) {
                        vm.onRestoreDone()
                        if (!contentHasFocus) tabRequesters[vm.selectedTab].tryRequestFocus()
                    }
                }
            }
        }
    }
}

@Composable
private fun Clock() {
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(15_000)
        }
    }
    Row(horizontalArrangement = Arrangement.End) {
        Text(now.format(formatter), style = MaterialTheme.typography.titleLarge, color = JbosColors.OnBackground)
    }
}
