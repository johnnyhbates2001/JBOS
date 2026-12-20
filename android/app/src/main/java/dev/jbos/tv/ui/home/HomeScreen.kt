package dev.jbos.tv.ui.home

import kotlinx.coroutines.flow.first
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.jbos.domain.Channel
import dev.jbos.domain.ContinueItem
import dev.jbos.domain.Movie
import dev.jbos.domain.NowNext
import dev.jbos.domain.Series
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.common.ToastHost
import dev.jbos.tv.ui.common.entryFocus
import dev.jbos.tv.ui.common.jbosViewModel
import dev.jbos.tv.ui.common.onMenuKey
import dev.jbos.tv.ui.common.rememberEntryFocus
import dev.jbos.tv.ui.common.rememberFocusMemory
import dev.jbos.tv.ui.common.rememberToastState
import dev.jbos.tv.ui.common.rememberedFocus
import dev.jbos.tv.ui.common.restoreFocus
import dev.jbos.tv.ui.common.tryRequestFocus
import dev.jbos.tv.ui.movies.PosterCard
import dev.jbos.tv.ui.nav.PlayerRoute
import dev.jbos.tv.ui.theme.JbosColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The home page (tvOS-inspired): clock and date, a cog for Settings, four big tiles for the
 * sections, then rows: Continue watching, On now (favourite channels), recently added movies
 * and recently updated TV shows. Focusing a card shows its artwork behind the page.
 *
 * Focus starts on the first tile and returns to the item you left from. Back does nothing here:
 * this is the bottom of the app (the Home button leaves it).
 */
@Composable
fun HomeScreen(
    onOpenSection: (BrowseTab) -> Unit,
    onOpenSettings: () -> Unit,
    onPlay: (PlayerRoute) -> Unit,
    onOpenMovie: (Movie) -> Unit,
    onOpenSeries: (Long) -> Unit,
) {
    val vm = jbosViewModel { HomeViewModel(catalogRepository, libraryRepository, epgRepository, accountRepository, networkMonitor.online) }
    val continueWatching by vm.continueWatching.collectAsStateWithLifecycle()
    val favourites by vm.favouriteChannels.collectAsStateWithLifecycle()
    val recentChannels by vm.recentChannels.collectAsStateWithLifecycle()
    val failedChannelIds by vm.failedChannelIds.collectAsStateWithLifecycle()
    val nowNext by vm.nowNext.collectAsStateWithLifecycle()
    val recentMovies by vm.recentMovies.collectAsStateWithLifecycle()
    val recentSeries by vm.recentSeries.collectAsStateWithLifecycle()
    val warning by vm.accountWarning.collectAsStateWithLifecycle()
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val toast = rememberToastState()

    // Keep the TV guide fresh, and fetch series for catalogs synced before series support.
    // Offline, this waits until the connection is back.
    LaunchedEffect(Unit) {
        container.networkMonitor.online.first { it }
        container.epgRepository.refreshIfStale()
        container.syncManager.syncSeriesIfMissing()
    }
    BackHandler { /* The home page is the bottom of the app: Back does nothing. */ }

    // Focus: the first tile at first, then the item you left from on every return.
    val firstTile = remember { FocusRequester() }
    val restoreEntry = rememberEntryFocus()
    var lastFocusKey by rememberSaveable { mutableStateOf<String?>(null) }
    var resumeCount by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { resumeCount++ }
    }
    LaunchedEffect(resumeCount) {
        if (resumeCount == 0) return@LaunchedEffect
        var restored = false
        if (lastFocusKey != null) repeat(20) { if (!restored) { withFrameNanos { }; restored = restoreEntry.tryFocus() } }
        if (!restored) { withFrameNanos { }; firstTile.tryRequestFocus() }
    }
    var backdrop by remember { mutableStateOf<String?>(null) }

    @Composable
    fun Modifier.tracked(key: String, art: String?): Modifier =
        onFocusChanged { if (it.hasFocus) { lastFocusKey = key; backdrop = art } }
            .entryFocus(restoreEntry, active = key == lastFocusKey)

    val open: (ContinueItem) -> Unit = { item ->
        scope.launch {
            when (val t = vm.target(item)) {
                is HomeTarget.Play -> onPlay(t.route)
                is HomeTarget.OpenSeries -> onOpenSeries(t.seriesId)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(JbosColors.Background)
            // Quick resume: ▶ anywhere on the home page carries on with the first Continue watching item.
            .onPreviewKeyEvent { event ->
                val code = event.nativeKeyEvent.keyCode
                val isPlay = code == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                if (!isPlay) return@onPreviewKeyEvent false
                val first = continueWatching?.firstOrNull() ?: return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) open(first)
                true
            },
    ) {
        Backdrop(backdrop)
        LazyColumn(
            state = rememberLazyListState(),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "header") {
                Header(onOpenSettings, Modifier.tracked("settings", null))
            }
            warning?.let { text ->
                item(key = "warning") {
                    Text(
                        "⚠  $text",
                        style = MaterialTheme.typography.bodyLarge,
                        color = JbosColors.Error,
                        modifier = Modifier
                            .padding(horizontal = 48.dp)
                            .background(JbosColors.Error.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            item(key = "tiles") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    SECTIONS.forEachIndexed { index, (tab, glyph) ->
                        SectionTile(
                            label = tab.title,
                            glyph = glyph,
                            onClick = { onOpenSection(tab) },
                            modifier = Modifier
                                .weight(1f)
                                .then(if (index == 0) Modifier.focusRequester(firstTile) else Modifier)
                                .tracked("tile:${tab.name}", null),
                        )
                    }
                }
            }

            val items = continueWatching.orEmpty()
            if (items.isNotEmpty()) {
                item(key = "continue") {
                    Section(title = "Continue watching", hint = "▶ to resume  ·  Hold OK (or press ☰) to remove") {
                        val memory = rememberFocusMemory()
                        LazyRow(
                            modifier = Modifier.restoreFocus(memory),
                            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(items, key = { _, it -> it.key }) { index, item ->
                                val remove = {
                                    // The card is about to disappear: move focus off it first.
                                    when {
                                        index < items.lastIndex -> focusManager.moveFocus(FocusDirection.Right)
                                        index > 0 -> focusManager.moveFocus(FocusDirection.Left)
                                        else -> firstTile.tryRequestFocus()
                                    }
                                    vm.remove(item)
                                    toast.show("Removed ${continueTitle(item)} from Continue watching")
                                }
                                ContinueCard(
                                    item = item,
                                    nowNext = (item as? ContinueItem.LiveChannel)?.channel?.epgChannelId?.let { nowNext[it] },
                                    onClick = { open(item) },
                                    onLongClick = remove,
                                    modifier = Modifier
                                        .onMenuKey(remove)
                                        .rememberedFocus(memory, item.key)
                                        .tracked("continue:${item.key}", continueArt(item)),
                                )
                            }
                        }
                    }
                }
            }

            if (recentChannels.isNotEmpty()) {
                item(key = "recent-channels") {
                    Section(title = "Recent channels", hint = "Hold OK (or press ☰) to remove") {
                        val memory = rememberFocusMemory()
                        LazyRow(
                            modifier = Modifier.restoreFocus(memory),
                            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(recentChannels, key = { _, it -> it.id }) { index, channel ->
                                val remove = {
                                    // The card is about to go: move focus to a neighbour first.
                                    when {
                                        index < recentChannels.lastIndex -> focusManager.moveFocus(FocusDirection.Right)
                                        index > 0 -> focusManager.moveFocus(FocusDirection.Left)
                                        else -> focusManager.moveFocus(FocusDirection.Up)
                                    }
                                    vm.removeRecent(channel)
                                    toast.show("Removed ${channel.name} from Recent channels")
                                }
                                OnNowCard(
                                    channel = channel,
                                    nowNext = channel.epgChannelId?.let { nowNext[it] },
                                    notWorking = channel.id in failedChannelIds,
                                    onClick = { onPlay(vm.recentRoute(channel)) },
                                    onLongClick = remove,
                                    modifier = Modifier
                                        .onMenuKey(remove)
                                        .rememberedFocus(memory, channel.id)
                                        .tracked("recent:${channel.id}", null),
                                )
                            }
                        }
                    }
                }
            }

            if (favourites.isNotEmpty()) {
                item(key = "onnow") {
                    Section(title = "On now", hint = "Your favourite channels") {
                        val memory = rememberFocusMemory()
                        LazyRow(
                            modifier = Modifier.restoreFocus(memory),
                            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(favourites, key = { _, it -> it.id }) { _, channel ->
                                OnNowCard(
                                    channel = channel,
                                    nowNext = channel.epgChannelId?.let { nowNext[it] },
                                    notWorking = channel.id in failedChannelIds,
                                    onClick = { onPlay(vm.favouriteRoute(channel)) },
                                    modifier = Modifier
                                        .rememberedFocus(memory, channel.id)
                                        .tracked("onnow:${channel.id}", null),
                                )
                            }
                        }
                    }
                }
            }

            if (recentMovies.isNotEmpty()) {
                item(key = "recent-movies") {
                    PosterRow("Recently added movies", recentMovies, keyPrefix = "movie", onClick = { onOpenMovie(it) }) { key, art ->
                        Modifier.tracked(key, art)
                    }
                }
            }
            if (recentSeries.isNotEmpty()) {
                item(key = "recent-series") {
                    PosterRow("Recently updated TV shows", recentSeries, keyPrefix = "series", onClick = { onOpenSeries(it.id) }) { key, art ->
                        Modifier.tracked(key, art)
                    }
                }
            }
        }
        ToastHost(toast)
    }
}

/** The four sections and their tile glyphs. */
private val SECTIONS = listOf(
    BrowseTab.GUIDE to "📺",
    BrowseTab.MOVIES to "🎬",
    BrowseTab.SERIES to "🎞",
    BrowseTab.SEARCH to "🔍",
)

private fun continueTitle(item: ContinueItem): String = when (item) {
    is ContinueItem.LiveChannel -> item.channel.name
    is ContinueItem.MovieItem -> item.movie.name
    is ContinueItem.SeriesItem -> item.series.name
}

private fun continueArt(item: ContinueItem): String? = when (item) {
    is ContinueItem.LiveChannel -> null
    is ContinueItem.MovieItem -> item.movie.posterUrl
    is ContinueItem.SeriesItem -> item.series.posterUrl
}

/** The focused item's artwork, faded in behind the top right of the page. */
@Composable
private fun Backdrop(url: String?) {
    Crossfade(targetState = url, label = "backdrop") { art ->
        if (art == null) return@Crossfade
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(0.6f).fillMaxHeight(0.75f).alpha(0.35f),
            )
            // Fade the artwork into the background on the left and at the bottom.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(0.25f to JbosColors.Background, 0.7f to Color.Transparent),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.4f to Color.Transparent, 0.8f to JbosColors.Background),
                ),
            )
        }
    }
}

@Composable
private fun Header(onOpenSettings: () -> Unit, cogModifier: Modifier) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(15_000)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 28.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(now.format(TIME), style = MaterialTheme.typography.displayMedium, color = JbosColors.OnBackground)
            Text(now.format(DATE), style = MaterialTheme.typography.titleMedium, color = JbosColors.Muted)
        }
        Surface(
            onClick = onOpenSettings,
            modifier = cogModifier.size(52.dp).semantics { contentDescription = "Settings" },
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = JbosColors.Surface,
                contentColor = JbosColors.OnBackground,
                focusedContainerColor = JbosColors.Focused,
                focusedContentColor = JbosColors.OnFocused,
            ),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("⚙", style = MaterialTheme.typography.headlineSmall)
            }
        }
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private val DATE = DateTimeFormatter.ofPattern("EEEE d MMMM")

@Composable
private fun SectionTile(label: String, glyph: String, onClick: () -> Unit, modifier: Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.height(120.dp),
        shape = CardDefaults.shape(RoundedCornerShape(16.dp)),
        scale = CardDefaults.scale(focusedScale = 1.08f),
        colors = CardDefaults.colors(
            containerColor = JbosColors.Surface,
            contentColor = JbosColors.OnBackground,
            focusedContainerColor = JbosColors.Focused,
            focusedContentColor = JbosColors.OnFocused,
        ),
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(glyph, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** A row heading with an optional hint on the right, then its content. */
@Composable
private fun Section(title: String, hint: String?, content: @Composable () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp).padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = JbosColors.OnBackground, modifier = Modifier.weight(1f))
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = JbosColors.Muted) }
        }
        content()
    }
}

/** A landscape card: artwork (or a channel logo) with title, subtitle and a progress bar. */
@Composable
private fun WideCard(
    title: String,
    subtitle: String,
    progress: Float?,
    imageUrl: String?,
    isLogo: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier,
) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.size(width = 248.dp, height = 140.dp),
        shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
        scale = CardDefaults.scale(focusedScale = 1.08f),
        border = CardDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, JbosColors.Focused), shape = RoundedCornerShape(12.dp)),
        ),
        colors = CardDefaults.colors(containerColor = JbosColors.SurfaceHigh),
    ) {
        Box(Modifier.fillMaxSize()) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    contentScale = if (isLogo) ContentScale.Fit else ContentScale.Crop,
                    modifier = if (isLogo) {
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(80.dp).padding(14.dp)
                    } else {
                        Modifier.fillMaxSize()
                    },
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f)),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (progress != null) {
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.3f))) {
                        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(JbosColors.Accent))
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(item: ContinueItem, nowNext: NowNext?, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    val now = System.currentTimeMillis()
    when (item) {
        is ContinueItem.LiveChannel -> WideCard(
            title = item.channel.name,
            subtitle = "Live  ·  " + (nowNext?.now?.title ?: "Last watched"),
            progress = nowNext?.now?.progressAt(now),
            imageUrl = item.channel.logoUrl,
            isLogo = true,
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier,
        )
        is ContinueItem.MovieItem -> WideCard(
            title = item.movie.name,
            subtitle = Format.timeLeft(item.resume.positionMs, item.resume.durationMs),
            progress = item.resume.fraction,
            imageUrl = item.movie.posterUrl,
            isLogo = false,
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier,
        )
        is ContinueItem.SeriesItem -> {
            val p = item.progress
            val code = p.episodeNumber?.let { "S${p.season} E$it" } ?: "Season ${p.season}"
            val finished = p.resumePoint.fraction >= HomeViewModel.FINISHED_FRACTION
            WideCard(
                title = item.series.name,
                subtitle = if (finished) "Next episode after $code" else "$code  ·  " + Format.timeLeft(p.positionMs, p.durationMs),
                progress = if (finished) null else p.resumePoint.fraction,
                imageUrl = item.series.posterUrl,
                isLogo = false,
                onClick = onClick,
                onLongClick = onLongClick,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun OnNowCard(
    channel: Channel,
    nowNext: NowNext?,
    notWorking: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val programme = nowNext?.now
    WideCard(
        title = channel.name,
        subtitle = if (notWorking) "✕ Didn't play last time"
            else programme?.let { "${Format.time(it.startMs)}  ${it.title}" } ?: if (channel.epgChannelId.isNullOrBlank()) "No guide information" else "Nothing listed now",
        progress = programme?.progressAt(System.currentTimeMillis()),
        imageUrl = channel.logoUrl,
        isLogo = true,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = if (notWorking) modifier.alpha(0.5f) else modifier,
    )
}

/** A row of posters; [tracked] adds the home page's focus tracking to each one. */
@Composable
private fun <T : dev.jbos.domain.PosterItem> PosterRow(
    title: String,
    items: List<T>,
    keyPrefix: String,
    onClick: (T) -> Unit,
    tracked: @Composable (key: String, art: String?) -> Modifier,
) {
    Section(title = title, hint = null) {
        val memory = rememberFocusMemory()
        LazyRow(
            modifier = Modifier.restoreFocus(memory),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            itemsIndexed(items, key = { _, it -> it.id }) { _, item ->
                Box(Modifier.width(120.dp).rememberedFocus(memory, item.id).then(tracked("$keyPrefix:${item.id}", item.posterUrl))) {
                    PosterCard(item, isFavorite = false, progress = null, onClick = { onClick(item) }, onLongClick = {})
                }
            }
        }
    }
}
