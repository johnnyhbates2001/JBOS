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
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.guide.GuideScreen
import dev.jbos.tv.ui.movies.PosterBrowserScreen
import dev.jbos.tv.ui.search.SearchScreen
import dev.jbos.tv.ui.theme.JbosColors
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * The sections opened from the home page (TV Guide · Movies · TV Shows · Search), with a tab bar
 * so you can switch between them without going back.
 *
 * Focus model (tvOS-like):
 *  - Opening a section puts focus straight into its content. Moving left/right over the tabs
 *    switches content immediately.
 *  - Down from the tab bar enters the content at the tab's entry point (where you last were in
 *    it, else the selected category); Up from the top of the content returns to the tab bar.
 *  - Back inside the content jumps to the tab bar; Back on the tab bar returns to the home page.
 *  - Returning from the player/detail screen restores focus to the item you left from.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun BrowseScreen(
    initialTab: BrowseTab,
    /** The channel, and the category to zap through in the player ("" for none). */
    onPlayChannel: (Channel, String) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Series) -> Unit,
    onBack: () -> Unit,
) {
    val vm = jbosViewModel { BrowseViewModel(initialTab) }
    val tabs = BrowseTab.entries
    val tabRequesters = remember { tabs.map { FocusRequester() } }
    var contentHasFocus by remember { mutableStateOf(false) }
    // Where Down from the tab bar lands; each tab decides (see GuideScreen / PosterBrowserScreen / SearchScreen).
    val contentEntry = rememberEntryFocus()

    // Visibility (RESUMED) drives focus decisions, so they also run on every return from the
    // player or a detail screen, however Navigation keeps the composition during transitions.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.onResumed() }
    }
    val restoring = vm.shouldRestoreContentFocus

    // Initial focus. Opening the page: straight into the content once it has loaded (falling back
    // to the tab). Later resumes: the selected tab, unless the content is restoring its focus.
    // Keyed only on the resume count: it must not re-fire when the restore finishes.
    LaunchedEffect(vm.resumeCount) {
        when {
            vm.resumeCount == 1 -> {
                // Focus the tab at once so the remote works, then move into the content when it
                // has loaded, unless the user has moved on (another tab, or into the content).
                val tab = vm.selectedTab
                withFrameNanos { }
                tabRequesters[tab].tryRequestFocus()
                val start = System.currentTimeMillis()
                while (System.currentTimeMillis() - start < ENTER_TIMEOUT_MS && vm.selectedTab == tab && !contentHasFocus) {
                    if (contentEntry.tryFocus()) break
                    delay(30)
                }
            }
            vm.resumeCount > 1 && !vm.shouldRestoreContentFocus -> {
                withFrameNanos { }
                tabRequesters[vm.selectedTab].tryRequestFocus()
            }
        }
    }
    BackHandler(enabled = contentHasFocus) { tabRequesters[vm.selectedTab].tryRequestFocus() }
    BackHandler(enabled = !contentHasFocus, onBack = onBack)

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("JBOS", style = MaterialTheme.typography.titleLarge, color = JbosColors.Accent)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                TabRow(
                    selectedTabIndex = vm.selectedTab,
                    // Re-entering the tab row (pressing Up) lands on the selected tab. (focusRestorer is
                    // safe here: the tab row is not a lazy list, so nothing gets pinned. See FocusMemory.)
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
                BrowseTab.GUIDE -> GuideScreen(
                    entry = contentEntry,
                    restoreFocus = restoring,
                    restoreKey = vm.resumeCount,
                    onFocusRestored = onRestored,
                    onPlay = { channel, categoryId -> vm.requestRestoreOnReturn(); onPlayChannel(channel, categoryId) },
                )
                BrowseTab.MOVIES -> PosterBrowserScreen(
                    type = ContentType.MOVIE,
                    entry = contentEntry,
                    restoreFocus = restoring,
                    restoreKey = vm.resumeCount,
                    onFocusRestored = onRestored,
                    onOpen = { item -> if (item is Movie) { vm.requestRestoreOnReturn(); onOpenMovie(item) } },
                )
                BrowseTab.SERIES -> PosterBrowserScreen(
                    type = ContentType.SERIES,
                    entry = contentEntry,
                    restoreFocus = restoring,
                    restoreKey = vm.resumeCount,
                    onFocusRestored = onRestored,
                    onOpen = { item -> if (item is Series) { vm.requestRestoreOnReturn(); onOpenSeries(item) } },
                )
                BrowseTab.SEARCH -> SearchScreen(
                    entry = contentEntry,
                    onPlayChannel = { channel -> onPlayChannel(channel, channel.categoryId.orEmpty()) },
                    onOpenMovie = onOpenMovie,
                    onOpenSeries = onOpenSeries,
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
internal fun Clock() {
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

/** How long opening a section waits for its content before leaving focus on the tab. */
private const val ENTER_TIMEOUT_MS = 3_000L
