package dev.jbos.tv.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.Channel
import dev.jbos.domain.Movie
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.components.BlurredBackdrop
import dev.jbos.tv.ui.components.SideRail
import dev.jbos.tv.ui.components.clockTime
import dev.jbos.tv.ui.live.LiveScreen
import dev.jbos.tv.ui.movies.MoviesScreen
import dev.jbos.tv.ui.settings.SettingsScreen
import dev.jbos.tv.ui.theme.JbosPalette
import dev.jbos.tv.ui.theme.JbosType
import kotlinx.coroutines.delay

/** Lets a section set the blurred artwork behind the shell (null = plain background). */
val LocalBackdrop = staticCompositionLocalOf<(String?) -> Unit> { {} }

/** What a section gets from the shell: where focus enters it, and the restore-after-return signal. */
class SectionContext(
    val entry: EntryFocus,
    val restoreFocus: Boolean,
    /** Changes each time the shell is shown again; re-triggers the restore attempt. */
    val restoreKey: Int,
    val onFocusRestored: () -> Unit,
    /** Call before leaving to another screen so focus comes back to the item afterwards. */
    val beforeLeave: () -> Unit,
)

/**
 * The "OS" shell: the side rail (Home · Live · Movies · Series · Search · Settings) next to the
 * selected section, over a blurred backdrop.
 *
 * Focus model (tvOS / Google TV-like):
 *  - Initial focus is the selected rail item. Moving up/down the rail switches section at once.
 *  - Right enters the section at its entry point (where you last were in it, else its default).
 *  - Left from the section's left edge returns to the rail, which widens to show labels.
 *  - Back inside a section jumps to the rail; Back on the rail exits the app.
 *  - Returning from the player or a detail screen restores focus to the item you left from.
 */
@Composable
fun AppShell(
    onPlayChannel: (Channel) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onPlayMovie: (Movie, Long) -> Unit = { _, _ -> },
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val vm = jbosViewModel { ShellViewModel() }
    val sections = Section.entries
    val railRequesters = remember { sections.map { FocusRequester() } }
    var contentHasFocus by remember { mutableStateOf(false) }
    val contentEntry = rememberEntryFocus()
    val railFocus = { railRequesters[vm.selected.ordinal] }

    // The shell's visibility (RESUMED) drives focus decisions, so they also run on every return
    // from the player or a detail screen, however Navigation keeps it composed during transitions.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.onResumed() }
    }
    val restoring = vm.shouldRestoreContentFocus

    // Initial focus on each resume, unless the section is restoring its own focus: the selected
    // rail item at once, so something is always focused, then Home's first item as soon as its
    // rows load (up to ~1.5 s), provided the user hasn't moved off Home or into it already.
    // Keyed only on the resume count.
    LaunchedEffect(vm.resumeCount) {
        if (vm.resumeCount > 0 && !vm.shouldRestoreContentFocus) {
            withFrameNanos { }
            if (!contentHasFocus) railFocus().tryRequestFocus()
            val deadline = System.nanoTime() + 1_500_000_000L
            while (vm.selected == Section.HOME && !contentHasFocus && System.nanoTime() < deadline) {
                if (contentEntry.tryFocus()) break
                delay(50)
            }
        }
    }
    BackHandler(enabled = contentHasFocus) { railFocus().tryRequestFocus() }

    CompositionLocalProvider(LocalBackdrop provides { vm.backdropUrl = it }) {
        Box(Modifier.fillMaxSize()) {
            BlurredBackdrop(vm.backdropUrl)
            Row(Modifier.fillMaxSize()) {
                SideRail(
                    entries = sections.map { it.entry },
                    selected = vm.selected.ordinal,
                    requesters = railRequesters,
                    onFocusEntry = { i ->
                        if (vm.selected != sections[i]) vm.backdropUrl = null
                        vm.selected = sections[i]
                    },
                    onClickEntry = { contentEntry.tryFocus() },
                    contentEntry = { contentEntry.orDefault() },
                    footer = { Clock() },
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .onFocusChanged { contentHasFocus = it.hasFocus },
                ) {
                    val ctx = SectionContext(
                        entry = contentEntry,
                        restoreFocus = restoring,
                        restoreKey = vm.resumeCount,
                        onFocusRestored = { vm.onRestoreDone() },
                        beforeLeave = { vm.requestRestoreOnReturn() },
                    )
                    SectionContent(vm.selected, ctx, onPlayChannel, onOpenMovie, onPlayMovie, onChangeAccount, onResync, onSignedOut)

                    // Safety net: if a section couldn't restore focus after we came back, use the rail.
                    LaunchedEffect(vm.resumeCount) {
                        if (restoring) {
                            delay(600)
                            if (vm.shouldRestoreContentFocus) {
                                vm.onRestoreDone()
                                if (!contentHasFocus) railFocus().tryRequestFocus()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionContent(
    section: Section,
    ctx: SectionContext,
    onPlayChannel: (Channel) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onPlayMovie: (Movie, Long) -> Unit,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onSignedOut: () -> Unit,
) {
    when (section) {
        Section.HOME -> HomeScreen(
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            beforeLeave = ctx.beforeLeave,
            onOpenMovie = onOpenMovie,
            onPlayMovie = onPlayMovie,
            onPlayChannel = onPlayChannel,
        )
        Section.LIVE -> LiveScreen(
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            onPlay = { ctx.beforeLeave(); onPlayChannel(it) },
        )
        Section.MOVIES -> MoviesScreen(
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            onOpen = { ctx.beforeLeave(); onOpenMovie(it) },
        )
        Section.SERIES -> MessageState(
            title = "Series are coming soon",
            message = "Seasons and episodes arrive in the next phase. Live TV and Movies are ready now.",
        )
        Section.SEARCH -> MessageState(
            title = "Search is coming soon",
            message = "Search across channels, films and series will live here.",
        )
        Section.SETTINGS -> SettingsScreen(
            entry = ctx.entry,
            onChangeAccount = { ctx.beforeLeave(); onChangeAccount() },
            onResync = onResync,
            onSignedOut = onSignedOut,
        )
    }
}

@Composable
private fun Clock() {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(15_000)
        }
    }
    Text(clockTime(now), style = JbosType.BodyStrong, color = JbosPalette.Secondary, modifier = Modifier.padding(start = 8.dp))
}
