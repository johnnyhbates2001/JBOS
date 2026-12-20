package dev.jbos.tv.ui.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.jbos.tv.ui.common.OfflineBanner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.jbos.domain.ContentType
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.LoadingState
import dev.jbos.tv.ui.home.BrowseScreen
import dev.jbos.tv.ui.home.BrowseTab
import dev.jbos.tv.ui.home.HomeScreen
import dev.jbos.tv.ui.settings.SettingsScreen
import dev.jbos.tv.ui.movies.MovieDetailScreen
import dev.jbos.tv.ui.onboarding.OnboardingScreen
import dev.jbos.tv.ui.categories.CategoryManagerScreen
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
/** [tab] is a [BrowseTab] name: the section opened from the home page. */
@Serializable data class BrowseRoute(val tab: String)
@Serializable data object SettingsRoute
@Serializable data class MovieDetailRoute(val streamId: Long)
@Serializable data class SeriesDetailRoute(val seriesId: Long)

/** [type] is a [ContentType] name: LIVE, MOVIE or SERIES. */
@Serializable data class CategoryManagerRoute(val type: String)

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
)

@Serializable enum class PlayerKind { LIVE, MOVIE, EPISODE }

@Composable
fun JbosNavHost(container: AppContainer) {
    val online by container.networkMonitor.online.collectAsState()
    Box(Modifier.fillMaxSize()) {
        JbosNavGraph(container)
        OfflineBanner(offline = !online, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun JbosNavGraph(container: AppContainer) {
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

    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = startDestination) {
        composable<OnboardingRoute> { entry ->
            val route = entry.toRoute<OnboardingRoute>()
            OnboardingScreen(
                editing = route.editing,
                onSaved = { nav.resetTo(SyncRoute) },
                onCancel = if (route.editing) ({ nav.popBackStack() }) else null,
            )
        }
        composable<SyncRoute> {
            SyncScreen(
                onFinished = { nav.resetTo(HomeRoute) },
                onEditAccount = { nav.navigate(OnboardingRoute(editing = true)) },
            )
        }
        composable<HomeRoute> {
            HomeScreen(
                onOpenSection = { tab -> nav.navigate(BrowseRoute(tab.name)) },
                onOpenSettings = { nav.navigate(SettingsRoute) },
                onPlay = { route -> nav.navigate(route) },
                onOpenMovie = { movie -> nav.navigate(MovieDetailRoute(movie.id)) },
                onOpenSeries = { seriesId -> nav.navigate(SeriesDetailRoute(seriesId)) },
            )
        }
        composable<BrowseRoute> { entry ->
            BrowseScreen(
                initialTab = BrowseTab.valueOf(entry.toRoute<BrowseRoute>().tab),
                onPlayChannel = { channel, categoryId ->
                    // Search has no category to zap through: "" means none.
                    nav.navigate(PlayerRoute(PlayerKind.LIVE, channel.id, categoryId.ifEmpty { null }, channel.name))
                },
                onOpenMovie = { movie -> nav.navigate(MovieDetailRoute(movie.id)) },
                onOpenSeries = { series -> nav.navigate(SeriesDetailRoute(series.id)) },
                onBack = { nav.popBackStack() },
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                onBack = { nav.popBackStack() },
                onChangeAccount = { nav.navigate(OnboardingRoute(editing = true)) },
                onResync = { nav.resetTo(SyncRoute) },
                onManageCategories = { type -> nav.navigate(CategoryManagerRoute(type.name)) },
                onSignedOut = { nav.resetTo(OnboardingRoute()) },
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
                onBack = { nav.popBackStack() },
                onOpenVersion = { id -> nav.navigate(MovieDetailRoute(id)) { popUpTo<MovieDetailRoute> { inclusive = true } } },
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
                onBack = { nav.popBackStack() },
            )
        }
        composable<CategoryManagerRoute> { entry ->
            CategoryManagerScreen(
                type = ContentType.valueOf(entry.toRoute<CategoryManagerRoute>().type),
                onBack = { nav.popBackStack() },
            )
        }
        composable<PlayerRoute> { entry ->
            PlayerScreen(route = entry.toRoute<PlayerRoute>(), onExit = { nav.popBackStack() })
        }
    }
}

/** Navigate and clear the whole back stack (e.g. after onboarding, Back should exit, not return). */
private fun NavHostController.resetTo(route: Any) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
