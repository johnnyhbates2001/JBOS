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
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Tab
import androidx.tv.material3.TabDefaults
import androidx.tv.material3.TabRow
import androidx.tv.material3.TabRowDefaults
import androidx.tv.material3.Text
import dev.jbos.domain.Channel
import dev.jbos.domain.Movie
import dev.jbos.tv.ui.common.InitialFocus
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.live.LiveScreen
import dev.jbos.tv.ui.movies.MoviesScreen
import dev.jbos.tv.ui.settings.SettingsScreen
import dev.jbos.tv.ui.theme.JbosColors
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * The "OS" shell: a top tab bar (Live · Movies · Series · Settings) over the selected tab.
 *
 * Focus model (tvOS-like):
 *  - Initial focus is the selected tab. Moving left/right over tabs switches content immediately.
 *  - Down enters the content; Up from the top of the content returns to the selected tab.
 *  - Back inside the content jumps to the tab bar; Back on the tab bar exits the app.
 *  - Returning from the player/detail screen restores focus to the item you left from.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    onPlayChannel: (Channel) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val vm = jbosViewModel { HomeViewModel() }
    val tabs = HomeTab.entries
    val tabRequesters = remember { tabs.map { FocusRequester() } }
    var contentHasFocus by remember { mutableStateOf(false) }

    InitialFocus(tabRequesters[vm.selectedTab], enabled = !vm.restoreContentFocus)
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
                    // Re-entering the tab row (pressing Up) lands on the selected tab.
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
                            modifier = Modifier.focusRequester(tabRequesters[index]),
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
            val restore = vm.restoreContentFocus
            val onRestored = { vm.restoreContentFocus = false }
            when (tabs[vm.selectedTab]) {
                HomeTab.LIVE -> LiveScreen(
                    restoreFocus = restore,
                    onFocusRestored = onRestored,
                    onPlay = { vm.restoreContentFocus = true; onPlayChannel(it) },
                )
                HomeTab.MOVIES -> MoviesScreen(
                    restoreFocus = restore,
                    onFocusRestored = onRestored,
                    onOpen = { vm.restoreContentFocus = true; onOpenMovie(it) },
                )
                HomeTab.SERIES -> MessageState(
                    title = "Series are coming soon",
                    message = "Seasons and episodes arrive in the next phase. Live TV and Movies are ready now.",
                )
                HomeTab.SETTINGS -> SettingsScreen(
                    onChangeAccount = { vm.restoreContentFocus = true; onChangeAccount() },
                    onResync = onResync,
                    onSignedOut = onSignedOut,
                )
            }
            // Safety net: if a tab had nothing to restore to, fall back to the tab bar.
            LaunchedEffect(restore) {
                if (restore) {
                    delay(600)
                    if (vm.restoreContentFocus) {
                        vm.restoreContentFocus = false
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
