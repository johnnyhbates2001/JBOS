package dev.jbos.tv.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jbos.domain.Channel
import dev.jbos.domain.Movie
import dev.jbos.domain.Programme
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.MessageState
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.components.AppTile
import dev.jbos.tv.ui.components.ChannelLogo
import dev.jbos.tv.ui.components.ChannelTile
import dev.jbos.tv.ui.components.FeatureBanner
import dev.jbos.tv.ui.components.JbosButton
import dev.jbos.tv.ui.components.JbosIcons
import dev.jbos.tv.ui.components.JbosRow
import dev.jbos.tv.ui.components.LandscapeCard
import dev.jbos.tv.ui.components.LivePreviewTile
import dev.jbos.tv.ui.components.PosterCard
import dev.jbos.tv.ui.player.LivePreviewVideo
import dev.jbos.tv.ui.player.PreviewWhenSettled
import dev.jbos.tv.ui.player.rememberLivePreview
import dev.jbos.tv.ui.shell.LocalBackdrop
import dev.jbos.tv.ui.theme.JbosMotion
import dev.jbos.tv.ui.theme.JbosSpacing
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch

/** Columns don't scroll to the focused child: Home scrolls whole rows to the top itself. */
@OptIn(ExperimentalFoundationApi::class)
private object NoBringIntoView : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * Home: films and series first. A featured film, Continue watching, Live now (a small preview of
 * the last channel, then favourites), Recently added and the apps row. Rows without data are
 * left out.
 *
 * Focus: initial focus is the first Continue watching card, else the banner's Play. Up/Down
 * move between rows and the focused row scrolls to the top; each row remembers its card.
 * Returning from the player or details puts focus back on the item you left.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    entry: EntryFocus,
    restoreFocus: Boolean,
    restoreKey: Int,
    onFocusRestored: () -> Unit,
    beforeLeave: () -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onPlayMovie: (Movie, Long) -> Unit,
    onPlayChannel: (Channel) -> Unit,
) {
    val vm = jbosViewModel { HomeViewModel(catalogRepository, libraryRepository, epgRepository, settingsStore, InstalledApps(app)) }
    val featured by vm.featured.collectAsStateWithLifecycle()
    val continueWatching by vm.continueWatching.collectAsStateWithLifecycle()
    val liveNow by vm.liveNow.collectAsStateWithLifecycle()
    val onNow by vm.onNow.collectAsStateWithLifecycle()
    val recentlyAdded by vm.recentlyAdded.collectAsStateWithLifecycle()
    val apps by vm.installedApps.collectAsStateWithLifecycle()
    val previewsOn by vm.livePreviews.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val setBackdrop = LocalBackdrop.current

    val preview = rememberLivePreview()
    var previewFocused by remember { mutableStateOf(false) }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    val previewChannel = liveNow.preview
    LaunchedEffect(previewChannel?.id, previewFocused, previewsOn) {
        previewUrl = if (previewChannel != null && previewFocused && previewsOn) {
            runCatching { vm.streamUrl(previewChannel) }.getOrNull()
        } else null
    }
    PreviewWhenSettled(preview, previewUrl, enabled = previewsOn)

    // Every focusable item's key, in screen order. The first is where focus lands by default.
    val keys = buildList {
        continueWatching.forEach { add("cw:${it.movie.id}") }
        featured?.let { add("feature:play"); add("feature:details") }
        previewChannel?.let { add("live:preview") }
        liveNow.tiles.forEach { add("live:${it.id}") }
        recentlyAdded.forEach { add("new:${it.id}") }
        apps.forEach { add("app:${it.packageName}") }
    }
    if (!ready) return
    if (keys.isEmpty()) {
        return MessageState(
            title = "Welcome to JBOS",
            message = "Films you start, channels you watch and your favourites will gather here. Pick Live TV or Movies to begin.",
        )
    }
    val current = vm.lastFocusedKey?.takeIf { it in keys } ?: keys.first()
    val restoreEntry = rememberEntryFocus()
    // Entering a row for the first time lands on its first card, not the geometrically nearest.
    val rowFirst = remember { mutableMapOf<String, EntryFocus>() }
    fun firstOf(row: String): EntryFocus = rowFirst.getOrPut(row) { EntryFocus() }

    /** Marks [key]'s item as the shell's way in and the restore target, and records focus. */
    @Composable
    fun Modifier.homeItem(key: String, first: EntryFocus? = null, onFocus: () -> Unit = {}): Modifier = this
        .then(if (first != null) Modifier.entryFocus(first) else Modifier)
        .onFocusChanged {
            if (it.isFocused) {
                vm.lastFocusedKey = key
                onFocus()
            }
        }
        .entryFocus(entry, active = key == current)
        .entryFocus(restoreEntry, active = key == current)

    val leave: () -> Unit = {
        beforeLeave()
        preview.stop() // free the provider connection before the player opens
        previewUrl = null
    }

    LaunchedEffect(restoreFocus, restoreKey) {
        if (!restoreFocus) return@LaunchedEffect
        var restored = false
        repeat(10) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
        if (restored) onFocusRestored()
    }

    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val rowTops = remember { mutableStateMapOf<String, Int>() }
    // The banner and the row just below it share the first screen; later rows scroll to the top.
    val firstRow = listOfNotNull(
        "cw".takeIf { continueWatching.isNotEmpty() },
        "live".takeIf { !liveNow.isEmpty },
        "new".takeIf { recentlyAdded.isNotEmpty() },
        "apps".takeIf { apps.isNotEmpty() },
    ).firstOrNull()
    fun Modifier.homeRow(id: String): Modifier = this
        .onGloballyPositioned { rowTops[id] = it.positionInParent().y.toInt() }
        .onFocusChanged { state ->
            if (state.hasFocus) {
                val top = if (featured != null && id == firstRow) 0 else rowTops[id] ?: return@onFocusChanged
                scope.launch { scroll.animateScrollTo(top, JbosMotion.scroll()) }
            }
        }

    CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoView) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(top = JbosSpacing.SafeVertical, bottom = JbosSpacing.SafeVertical + 120.dp),
            verticalArrangement = Arrangement.spacedBy(JbosSpacing.RowGap),
        ) {
            featured?.let { f ->
                val art = f.details?.backdropUrl ?: f.movie.posterUrl
                val meta = listOfNotNull(
                    (f.details?.year ?: f.movie.year)?.toString(),
                    f.details?.durationSecs?.takeIf { it > 0 }?.let(Format::duration),
                    f.details?.genre,
                ).joinToString("  ·  ").ifEmpty { null }
                FeatureBanner(
                    title = f.details?.title ?: f.movie.name,
                    imageUrl = art,
                    kicker = "New film",
                    meta = meta,
                    description = f.details?.plot,
                    modifier = Modifier
                        .homeRow("feature")
                        .padding(start = JbosSpacing.XL, end = JbosSpacing.SafeHorizontal),
                ) {
                    JbosButton(
                        text = "Play",
                        icon = JbosIcons.Play,
                        primary = true,
                        onClick = { leave(); onPlayMovie(f.movie, 0) },
                        modifier = Modifier.homeItem("feature:play") { setBackdrop(art) },
                    )
                    JbosButton(
                        text = "Details",
                        icon = JbosIcons.Info,
                        onClick = { leave(); onOpenMovie(f.movie) },
                        modifier = Modifier.homeItem("feature:details") { setBackdrop(art) },
                    )
                }
            }

            if (continueWatching.isNotEmpty()) {
                val first = firstOf("cw")
                JbosRow("Continue watching", Modifier.homeRow("cw"), fallback = { first.orDefault() }) {
                    itemsIndexed(continueWatching, key = { _, it -> it.movie.id }) { i, item ->
                        LandscapeCard(
                            title = item.movie.name,
                            imageUrl = item.movie.posterUrl,
                            subtitle = "${Format.duration((item.remainingMs / 1000).toInt())} left",
                            progress = item.progress,
                            onClick = { leave(); onPlayMovie(item.movie, item.positionMs) },
                            modifier = Modifier.homeItem("cw:${item.movie.id}", first.takeIf { i == 0 }) { setBackdrop(item.movie.posterUrl) },
                        )
                    }
                }
            }

            if (!liveNow.isEmpty) {
                val first = firstOf("live")
                JbosRow("Live now", Modifier.homeRow("live"), fallback = { first.orDefault() }) {
                    previewChannel?.let { channel ->
                        item(key = "preview") {
                            val now = onNow[channel.id]
                            LivePreviewTile(
                                channelName = channel.name,
                                nowTitle = now?.title,
                                nowProgress = now?.progress(),
                                onClick = { leave(); onPlayChannel(channel) },
                                onFocusChanged = { previewFocused = it },
                                width = 240.dp,
                                modifier = Modifier.homeItem("live:preview", first) { setBackdrop(null) },
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    ChannelLogo(channel.name, channel.logoUrl, Modifier.size(width = 96.dp, height = 60.dp))
                                    LivePreviewVideo(preview)
                                }
                            }
                        }
                    }
                    itemsIndexed(liveNow.tiles, key = { _, it -> it.id }) { i, channel ->
                        val now = onNow[channel.id]
                        ChannelTile(
                            name = channel.name,
                            logoUrl = channel.logoUrl,
                            number = channel.number,
                            nowTitle = now?.title,
                            nowProgress = now?.progress(),
                            onClick = { leave(); onPlayChannel(channel) },
                            modifier = Modifier.homeItem("live:${channel.id}", first.takeIf { i == 0 && previewChannel == null }) { setBackdrop(null) },
                        )
                    }
                }
            }

            if (recentlyAdded.isNotEmpty()) {
                val first = firstOf("new")
                JbosRow("Recently added", Modifier.homeRow("new"), fallback = { first.orDefault() }) {
                    itemsIndexed(recentlyAdded, key = { _, it -> it.id }) { i, movie ->
                        PosterCard(
                            title = movie.name,
                            imageUrl = movie.posterUrl,
                            width = 128.dp,
                            onClick = { leave(); onOpenMovie(movie) },
                            modifier = Modifier.homeItem("new:${movie.id}", first.takeIf { i == 0 }) { setBackdrop(movie.posterUrl) },
                        )
                    }
                }
            }

            if (apps.isNotEmpty()) {
                val first = firstOf("apps")
                JbosRow("Apps", Modifier.homeRow("apps"), fallback = { first.orDefault() }) {
                    itemsIndexed(apps, key = { _, it -> it.packageName }) { i, app ->
                        AppTile(
                            label = app.label,
                            banner = app.banner,
                            icon = JbosIcons.Apps,
                            onClick = { vm.launchApp(app.packageName) },
                            modifier = Modifier.homeItem("app:${app.packageName}", first.takeIf { i == 0 }) { setBackdrop(null) },
                        )
                    }
                }
            }
        }
    }
}

private fun Programme.progress(nowMs: Long = System.currentTimeMillis()): Float =
    if (stopEpochMs > startEpochMs) ((nowMs - startEpochMs).toFloat() / (stopEpochMs - startEpochMs)).coerceIn(0f, 1f) else 0f
