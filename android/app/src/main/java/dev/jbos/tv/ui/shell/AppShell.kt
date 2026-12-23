package dev.jbos.tv.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.domain.Series
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.components.BlurredBackdrop
import dev.jbos.tv.ui.components.SideRail
import dev.jbos.tv.ui.components.clockTime
import dev.jbos.tv.ui.guide.GuideScreen
import dev.jbos.tv.ui.movies.PosterBrowserScreen
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.search.SearchScreen
import dev.jbos.tv.ui.profiles.ProfileChip
import dev.jbos.tv.ui.profiles.ProfilePickerDialog
import dev.jbos.tv.ui.profiles.ProfilesViewModel
import dev.jbos.tv.ui.settings.SettingsScreen
import dev.jbos.tv.ui.theme.JbosMotion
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
    onPlay: (PlayerRoute) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Long) -> Unit,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onManageCategories: (ContentType) -> Unit,
    onSignedOut: () -> Unit,
    /** Opens search for one kind (from Movies or Series). */
    onSearch: (ContentType) -> Unit = {},
    /** Opens sport search (from Sport). */
    onSearchSport: () -> Unit = {},
    /** The section shown first (Home in the app; tests open others directly). */
    initialSection: Section = Section.HOME,
) {
    val vm = jbosViewModel { ShellViewModel(initialSection) }
    val sections = Section.entries
    val railRequesters = remember { sections.map { FocusRequester() } }
    var contentHasFocus by remember { mutableStateOf(false) }
    val contentEntry = rememberEntryFocus()
    val railFocus = { railRequesters[vm.selected.ordinal] }
    val profilesVm = jbosViewModel { ProfilesViewModel(profileRepository) }
    val profiles by profilesVm.profiles.collectAsStateWithLifecycle()
    val activeProfile by profilesVm.active.collectAsStateWithLifecycle()
    var pickingProfile by remember { mutableStateOf(false) }

    // The shell's visibility (RESUMED) drives focus decisions, so they also run on every return
    // from the player or a detail screen, however Navigation keeps it composed during transitions.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.onResumed() }
    }
    val restoring = vm.shouldRestoreContentFocus

    // Initial focus on each resume, unless the section is restoring its own focus: the selected
    // rail item at once, so something is always focused, then Home's first item as soon as its
    // rows load (up to ~3 s), provided the user hasn't moved off Home or into it already.
    // Keyed only on the resume count.
    LaunchedEffect(vm.resumeCount) {
        if (vm.resumeCount > 0 && !vm.shouldRestoreContentFocus) {
            withFrameNanos { }
            if (!contentHasFocus) railFocus().tryRequestFocus()
            val deadline = System.nanoTime() + 3_000_000_000L
            val enterInto = if (vm.resumeCount == 1) initialSection else Section.HOME
            while (vm.selected == enterInto && !contentHasFocus && System.nanoTime() < deadline) {
                if (contentEntry.tryFocus()) break
                delay(50)
            }
        }
    }
    BackHandler(enabled = contentHasFocus) { railFocus().tryRequestFocus() }

    CompositionLocalProvider(LocalBackdrop provides { vm.backdropUrl = it }) {
        // A remote with a Search or Guide key: straight to Search or Live TV (selected first: the rail
        // sends focus to the selected entry).
        var keyedTo by remember { mutableStateOf<Pair<Section, Int>?>(null) }
        LaunchedEffect(keyedTo) {
            val (section, _) = keyedTo ?: return@LaunchedEffect
            withFrameNanos { }
            railRequesters[section.ordinal].tryRequestFocus()
        }
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            val section = when (e.key) { Key.Search -> Section.SEARCH; Key.Guide -> Section.LIVE; else -> null }
            if (section != null && e.type == KeyEventType.KeyDown) {
                // Already there and in it: keep the place (Search goes to its box).
                if (vm.selected == section && contentHasFocus) {
                    if (section == Section.SEARCH) contentEntry.tryFocus()
                    return@onPreviewKeyEvent true
                }
                // Not putting focus back where it was in the section being left.
                vm.onRestoreDone()
                if (vm.selected != section) vm.backdropUrl = null
                vm.selected = section
                keyedTo = section to ((keyedTo?.second ?: 0) + 1)
                true
            } else false
        }) {
            // The section's own colour glows faintly over the artwork (baked into the backdrop).
            ShellBackdrop(vm)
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
                    // Who is watching (TODO 10): Up from the top section, then OK.
                    header = { expanded -> ProfileChip(activeProfile, expanded, onClick = { pickingProfile = true }) },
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
                    // A switch of section fades the new one in, quickly; only one is ever composed.
                    key(vm.selected) {
                        val shown = remember { Animatable(0f) }
                        LaunchedEffect(Unit) { shown.animateTo(1f, tween(JbosMotion.CrossfadeMs, easing = JbosMotion.Ease)) }
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }) {
                            SectionContent(
                                vm.selected, ctx, onPlay, onOpenMovie, onOpenSeries, onChangeAccount, onResync, onManageCategories, onSignedOut, onSearch, onSearchSport,
                                openCategory = vm.openCategory,
                                onCategoryOpened = { vm.openCategory = null },
                                // "See all" on a Home row: that category in Movies or Series, its first poster focused.
                                onOpenCategory = { type, categoryId ->
                                    vm.onRestoreDone()
                                    vm.backdropUrl = null
                                    vm.openCategory = categoryId
                                    vm.selected = if (type == ContentType.SERIES) Section.SERIES else Section.MOVIES
                                },
                            )
                        }
                    }

                    if (pickingProfile) {
                        ProfilePickerDialog(
                            profiles, activeProfile,
                            onPick = { profilesVm.switchTo(it); pickingProfile = false },
                            onDismiss = { pickingProfile = false },
                        )
                    }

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

private val Section.tint: Color
    get() = when (this) {
        Section.HOME -> Color(0xFF4A6FB5)
        Section.LIVE -> Color(0xFFB04848)
        Section.MOVIES -> Color(0xFFC08A3A)
        Section.SERIES -> Color(0xFF7A4FC0)
        Section.SPORT -> Color(0xFF3A9A66)
        Section.SEARCH -> Color(0xFF3A8AB0)
        Section.SETTINGS -> Color(0xFF6A707C)
    }

@Composable
private fun SectionContent(
    section: Section,
    ctx: SectionContext,
    onPlay: (PlayerRoute) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Long) -> Unit,
    onChangeAccount: () -> Unit,
    onResync: () -> Unit,
    onManageCategories: (ContentType) -> Unit,
    onSignedOut: () -> Unit,
    onSearch: (ContentType) -> Unit,
    onSearchSport: () -> Unit,
    openCategory: String? = null,
    onCategoryOpened: () -> Unit = {},
    onOpenCategory: (ContentType, String) -> Unit = { _, _ -> },
) {
    when (section) {
        Section.HOME -> HomeScreen(
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            beforeLeave = ctx.beforeLeave,
            onPlay = onPlay,
            onOpenMovie = onOpenMovie,
            onOpenSeries = onOpenSeries,
            onOpenCategory = onOpenCategory,
        )
        Section.LIVE -> GuideScreen(
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            onPlay = { channel, categoryId ->
                ctx.beforeLeave()
                onPlay(PlayerRoute(PlayerKind.LIVE, channel.id, categoryId, channel.name))
            },
            onPlayCatchup = { channel, prog ->
                ctx.beforeLeave()
                val day = dev.jbos.tv.ui.common.Format.relativeDay(prog.startMs)?.let { "$it " }.orEmpty()
                onPlay(
                    PlayerRoute(
                        PlayerKind.CATCHUP, channel.id, title = "${prog.title}  ·  ${channel.name}  ·  $day${dev.jbos.tv.ui.common.Format.timeRange(prog.startMs, prog.stopMs)}",
                        catchupStartMs = prog.startMs, catchupEndMs = prog.stopMs, channelName = channel.name,
                    ),
                )
            },
            onSearch = { ctx.beforeLeave(); onSearch(ContentType.LIVE) },
        )
        Section.MOVIES -> PosterBrowserScreen(
            type = ContentType.MOVIE,
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            onOpen = { item -> if (item is Movie) { ctx.beforeLeave(); onOpenMovie(item) } },
            onSearch = { ctx.beforeLeave(); onSearch(ContentType.MOVIE) },
            openCategory = openCategory,
            onCategoryOpened = onCategoryOpened,
        )
        Section.SERIES -> PosterBrowserScreen(
            type = ContentType.SERIES,
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            onOpen = { item -> if (item is Series) { ctx.beforeLeave(); onOpenSeries(item.id) } },
            onSearch = { ctx.beforeLeave(); onSearch(ContentType.SERIES) },
            openCategory = openCategory,
            onCategoryOpened = onCategoryOpened,
        )
        Section.SPORT -> PosterBrowserScreen(
            type = ContentType.MOVIE,
            sport = true,
            entry = ctx.entry,
            restoreFocus = ctx.restoreFocus,
            restoreKey = ctx.restoreKey,
            onFocusRestored = ctx.onFocusRestored,
            onOpen = { item -> if (item is Movie) { ctx.beforeLeave(); onOpenMovie(item) } },
            onSearch = { ctx.beforeLeave(); onSearchSport() },
        )
        Section.SEARCH -> SearchScreen(
            entry = ctx.entry,
            onPlayChannel = { channel -> onPlay(PlayerRoute(PlayerKind.LIVE, channel.id, channel.categoryId, channel.name)) },
            onOpenMovie = onOpenMovie,
            onOpenSeries = { onOpenSeries(it.id) },
            beforeLeave = ctx.beforeLeave,
            onFocusRestored = ctx.onFocusRestored,
        )
        Section.SETTINGS -> SettingsScreen(
            entry = ctx.entry,
            onChangeAccount = { ctx.beforeLeave(); onChangeAccount() },
            onResync = onResync,
            onManageCategories = { ctx.beforeLeave(); onManageCategories(it) },
            onSignedOut = onSignedOut,
            onFocusRestored = ctx.onFocusRestored,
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
    // One line always: in the collapsed rail some times ("03:04") are a little wider than the room.
    Text(clockTime(now), style = JbosType.BodyStrong, color = JbosPalette.Secondary, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
}

/**
 * The shell's backdrop. It reads the backdrop's state itself, so a new backdrop (on most focus
 * moves) recomposes only this, not the shell around it and the section inside.
 */
@Composable
private fun ShellBackdrop(vm: ShellViewModel) {
    BlurredBackdrop(vm.backdropUrl, tint = vm.selected.tint)
}
