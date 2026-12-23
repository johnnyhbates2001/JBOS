package dev.jbos.tv.ui.nav

import dev.jbos.tv.ui.search.SearchScreen
import dev.jbos.tv.ui.common.rememberEntryFocus
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.jbos.tv.ui.common.OfflineBanner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.platform.LocalView
import dev.jbos.tv.ui.common.navigationSounds
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.shell.AppShell
import dev.jbos.tv.ui.movies.MovieDetailScreen
import dev.jbos.tv.ui.onboarding.OnboardingScreen
import dev.jbos.tv.ui.categories.CategoryManagerScreen
import androidx.compose.ui.input.key.onPreviewKeyEvent
import dev.jbos.tv.ui.player.PlayerScreen
import dev.jbos.tv.ui.series.SeriesDetailScreen
import dev.jbos.tv.ui.sync.SyncScreen
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/*
 * Type-safe routes: each destination is a @Serializable class, and its fields are the arguments.
 * (Navigation turns them into a URL-like route under the hood.)
 */
@Serializable data class OnboardingRoute(val editing: Boolean = false)
@Serializable data object SyncRoute
@Serializable data object HomeRoute
@Serializable data class MovieDetailRoute(val streamId: Long)
@Serializable data class SeriesDetailRoute(val seriesId: Long)

/** [type] is a [ContentType] name: LIVE, MOVIE or SERIES. */
@Serializable data class CategoryManagerRoute(val type: String)

/** Search limited to one kind; [type] is a [ContentType] name, or [SPORT]. */
@Serializable data class SearchRoute(val type: String) {
    companion object {
        /** Sport replays and teams only. */
        const val SPORT = "SPORT"
    }
}

@Serializable
data class PlayerRoute(
    val kind: PlayerKind,
    val streamId: Long,
    /** Live: the category to zap through with channel up/down. */
    val categoryId: String? = null,
    val title: String? = null,
    val containerExtension: String? = null,
    /** Movies and episodes: where to start, for resuming. */
    val startPositionMs: Long = 0,
    /** Episodes: the series, season and episode number (-1 when unknown). */
    val seriesId: Long = 0,
    val season: Int = 0,
    val episodeNumber: Int = -1,
    /** Episodes: the series name, for the title line. */
    val seriesName: String? = null,
    /** Catch-up: the past programme's start and end ([streamId] is its channel). */
    val catchupStartMs: Long = 0,
    val catchupEndMs: Long = 0,
    /** Catch-up: the channel's name, for the title line. */
    val channelName: String? = null,
)

/** [CATCHUP]: a past programme from a channel's archive, seekable like a film (TODO 1). */
@Serializable enum class PlayerKind { LIVE, MOVIE, EPISODE, CATCHUP }

@Composable
fun JbosNavHost(container: AppContainer) {
    val online by container.networkMonitor.online.collectAsState()
    var inPlayer by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // When a key was last pressed: someone browsing is awake (see [rememberSleepStop]).
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { container.lastKeyAtMs = System.currentTimeMillis(); false }) {
        JbosNavGraph(container, onInPlayer = { inPlayer = it })
        // Not over the player: it says so itself (and the strip would cover subtitles and controls).
        OfflineBanner(offline = !online && !inPlayer, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun JbosNavGraph(container: AppContainer, onInPlayer: (Boolean) -> Unit = {}) {
    // Pick the first screen: no account -> onboarding; account but empty cache -> sync; else home.
    val start by produceState<Any?>(initialValue = null) {
        val creds = container.accountRepository.credentials.first()
        value = when {
            creds == null -> OnboardingRoute()
            !container.catalogRepository.hasCatalog().first() -> SyncRoute
            else -> HomeRoute
        }
    }
    val startDestination = start ?: return LoadingState()

    // Leaving the app (Home pressed) turns the sleep timer off: nothing plays out of sight. The app's
    // own lifecycle, here outside the screens: a screen's stops each time another opens, and the
    // timer must carry on from one player to the next.
    val appLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(appLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) container.sleepTimer.cancel()
        }
        appLifecycle.addObserver(observer)
        onDispose { appLifecycle.removeObserver(observer) }
    }

    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val inPlayer = entry?.destination?.hasRoute<PlayerRoute>() == true
    // The live channel on screen, by player entry: Up/Down and the channel list change it in place.
    var zapped by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Pair<String, Long>?>(null) }
    androidx.compose.runtime.LaunchedEffect(inPlayer) { onInPlayer(inPlayer) }
    val soundsOn by container.settingsStore.navigationSounds.collectAsState(initial = false)
    val view = LocalView.current
    NavHost(
        navController = nav,
        startDestination = startDestination,
        // Menus click softly; the player stays silent (its keys seek and zap).
        modifier = Modifier.navigationSounds(soundsOn && !inPlayer) { view.playSoundEffect(it) },
        // A short fade between screens (the default is 700 ms); the player cuts straight in and out.
        enterTransition = { if (targetState.destination.hasRoute<PlayerRoute>()) EnterTransition.None else fadeIn(tween(SCREEN_FADE_MS)) },
        exitTransition = { if (targetState.destination.hasRoute<PlayerRoute>()) ExitTransition.None else fadeOut(tween(SCREEN_FADE_MS)) },
        popEnterTransition = { if (initialState.destination.hasRoute<PlayerRoute>()) EnterTransition.None else fadeIn(tween(SCREEN_FADE_MS)) },
        popExitTransition = { if (initialState.destination.hasRoute<PlayerRoute>()) ExitTransition.None else fadeOut(tween(SCREEN_FADE_MS)) },
    ) {
        composable<OnboardingRoute> { entry ->
            val route = entry.toRoute<OnboardingRoute>()
            OnboardingScreen(
                editing = route.editing,
                onSaved = { nav.resetTo(SyncRoute) },
                onCancel = if (route.editing) ({ nav.popFrom(entry) }) else null,
            )
        }
        composable<SyncRoute> {
            SyncScreen(
                onFinished = { nav.resetTo(HomeRoute) },
                onEditAccount = { nav.navigate(OnboardingRoute(editing = true)) },
            )
        }
        composable<HomeRoute> {
            // Home, Live, Movies, Series, Search and Settings, behind the side rail.
            AppShell(
                onPlay = { route -> nav.navigate(route) },
                onOpenMovie = { movie -> nav.navigate(MovieDetailRoute(movie.id)) },
                onOpenSeries = { seriesId -> nav.navigate(SeriesDetailRoute(seriesId)) },
                onChangeAccount = { nav.navigate(OnboardingRoute(editing = true)) },
                onResync = { nav.resetTo(SyncRoute) },
                onManageCategories = { type -> nav.navigate(CategoryManagerRoute(type.name)) },
                onSignedOut = { nav.resetTo(OnboardingRoute()) },
                onSearch = { type -> nav.navigate(SearchRoute(type.name)) },
                onSearchSport = { nav.navigate(SearchRoute(SearchRoute.SPORT)) },
            )
        }
        composable<SearchRoute> { entry ->
            val focus = rememberEntryFocus()
            SearchScreen(
                entry = focus,
                // The box on opening; the result opened last on coming back from it.
                focusBoxOnOpen = true,
                scope = entry.toRoute<SearchRoute>().type.takeIf { it != SearchRoute.SPORT }?.let { ContentType.valueOf(it) },
                sport = entry.toRoute<SearchRoute>().type == SearchRoute.SPORT,
                onPlayChannel = { channel -> nav.navigate(PlayerRoute(PlayerKind.LIVE, channel.id, channel.categoryId, channel.name)) },
                onOpenMovie = { movie -> nav.navigate(MovieDetailRoute(movie.id)) },
                onOpenSeries = { series -> nav.navigate(SeriesDetailRoute(series.id)) },
                onBack = { nav.popFrom(entry) },
            )
        }
        composable<MovieDetailRoute> { entry ->
            MovieDetailScreen(
                streamId = entry.toRoute<MovieDetailRoute>().streamId,
                onPlay = { movie, startPositionMs ->
                    nav.navigate(
                        PlayerRoute(PlayerKind.MOVIE, movie.id, movie.categoryId, movie.name, movie.containerExtension, startPositionMs),
                    )
                },
                onBack = { nav.popFrom(entry) },
                onOpenVersion = { id -> nav.navigate(MovieDetailRoute(id)) { popUpTo<MovieDetailRoute> { inclusive = true } } },
                onOpenMovie = { id -> nav.navigate(MovieDetailRoute(id)) },
            )
        }
        composable<SeriesDetailRoute> { entry ->
            SeriesDetailScreen(
                seriesId = entry.toRoute<SeriesDetailRoute>().seriesId,
                onPlay = { episode, startPositionMs, series ->
                    nav.navigate(
                        PlayerRoute(
                            kind = PlayerKind.EPISODE,
                            streamId = episode.id,
                            title = episode.title,
                            containerExtension = episode.containerExtension,
                            startPositionMs = startPositionMs,
                            seriesId = series.id,
                            season = episode.season,
                            episodeNumber = episode.number ?: -1,
                            seriesName = series.name,
                        ),
                    )
                },
                onBack = { nav.popFrom(entry) },
                onOpenVersion = { id -> nav.navigate(SeriesDetailRoute(id)) { popUpTo<SeriesDetailRoute> { inclusive = true } } },
                onOpenSeries = { id -> nav.navigate(SeriesDetailRoute(id)) },
            )
        }
        composable<CategoryManagerRoute> { entry ->
            CategoryManagerScreen(
                type = ContentType.valueOf(entry.toRoute<CategoryManagerRoute>().type),
                onBack = { nav.popFrom(entry) },
            )
        }
        composable<PlayerRoute> { entry ->
            val route = entry.toRoute<PlayerRoute>()
            // The film's details or the show's page. Back from there goes where the player was
            // opened from; when that was the same page, it just goes back to it.
            val details: Any? = when {
                route.kind == PlayerKind.MOVIE -> MovieDetailRoute(route.streamId)
                route.kind == PlayerKind.EPISODE && route.seriesId > 0 -> SeriesDetailRoute(route.seriesId)
                else -> null
            }
            PlayerScreen(
                route = route,
                onExit = { nav.popFrom(entry) },
                onLiveChannel = { id -> zapped = entry.id to id },
                onOpenDetails = details?.let { target ->
                    {
                        // Only from the player on top: a quick second press mustn't pop the page below too.
                        if (nav.currentBackStackEntry?.id == entry.id) {
                            val previous = nav.previousBackStackEntry?.destination
                            val cameFromIt = when (target) {
                                is MovieDetailRoute -> previous?.hasRoute<MovieDetailRoute>() == true
                                is SeriesDetailRoute -> previous?.hasRoute<SeriesDetailRoute>() == true
                                else -> false
                            }
                            if (cameFromIt) nav.popBackStack()
                            else nav.navigate(target) { popUpTo<PlayerRoute> { inclusive = true } }
                        }
                    }
                },
            )
        }
    }
    // Programmes starting that you asked about, or that match what you follow.
    // A lambda: [zapped] is read when the reminders check, so a zap doesn't recompose this graph.
    val watching = { if (inPlayer) entry?.let { e -> liveChannelOnScreen(e.toRoute<PlayerRoute>(), e.id, zapped) } else null }
    val held = entry?.destination?.let { it.hasRoute<SyncRoute>() || it.hasRoute<OnboardingRoute>() } ?: true
    ReminderHost(container, watching, playing = inPlayer, held = held) { r ->
        val route = PlayerRoute(PlayerKind.LIVE, r.streamId, r.categoryId, r.channelName)
        if (inPlayer) nav.navigate(route) { popUpTo<PlayerRoute> { inclusive = true } } else nav.navigate(route)
    }
}

/** Screen-to-screen fade: quick enough to stay smooth on a Fire TV Stick. */
private const val SCREEN_FADE_MS = 180

/** Navigate and clear the whole back stack (e.g. after onboarding, Back should exit, not return). */
private fun NavHostController.resetTo(route: Any) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/**
 * Back from [entry]'s screen: pops only while that screen is the top one. A second quick Back (or
 * a button pressed twice) while it fades out must not also pop the screen under it, nor empty the
 * stack from Home.
 */
private fun NavHostController.popFrom(entry: androidx.navigation.NavBackStackEntry) {
    if (currentBackStackEntry?.id == entry.id) popBackStack()
}

/**
 * The live channel the player [entryId] is showing: the one it was opened on, until Up/Down, the
 * channel list or the previous channel ([zapped], with the entry it happened in) changed it.
 * Null for films and episodes.
 */
internal fun liveChannelOnScreen(route: PlayerRoute, entryId: String, zapped: Pair<String, Long>?): Long? {
    if (route.kind != PlayerKind.LIVE) return null
    return zapped?.takeIf { it.first == entryId }?.second ?: route.streamId
}
