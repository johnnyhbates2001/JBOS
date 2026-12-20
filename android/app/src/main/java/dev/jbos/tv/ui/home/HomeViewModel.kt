package dev.jbos.tv.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.AccountRepository
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.domain.AccountStatus
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContinueItem
import dev.jbos.domain.Movie
import dev.jbos.domain.NowNext
import dev.jbos.domain.Series
import dev.jbos.tv.ui.common.Format
import dev.jbos.tv.ui.nav.PlayerKind
import dev.jbos.tv.ui.nav.PlayerRoute
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** What selecting a home page item does. */
sealed interface HomeTarget {
    data class Play(val route: PlayerRoute) : HomeTarget
    /** A series whose next episode couldn't be worked out here: open its page. */
    data class OpenSeries(val seriesId: Long) : HomeTarget
}

/**
 * The home page: Continue watching, what's on now on favourite channels, recently added movies
 * and series, and a warning when the subscription is about to end.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
    epg: EpgRepository,
    private val accounts: AccountRepository,
    /** Whether there is an internet connection; the account check waits for it. */
    private val online: Flow<Boolean> = flowOf(true),
) : ViewModel() {

    /** null while loading. */
    val continueWatching: StateFlow<List<ContinueItem>?> = repo.continueWatching(CONTINUE_LIMIT)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val favouriteChannels: StateFlow<List<Channel>> = repo.channels(Category.FAVORITES_ID)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Channels watched recently, after the one on Continue watching. */
    val recentChannels: StateFlow<List<Channel>> = repo.recentChannels()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Now/next for the favourite, recent and Continue watching channels, by guide id. */
    val nowNext: StateFlow<Map<String, NowNext>> = combine(favouriteChannels, continueWatching, recentChannels) { favs, items, recent ->
        (favs + recent + items.orEmpty().filterIsInstance<ContinueItem.LiveChannel>().map { it.channel })
            .mapNotNull { it.epgChannelId?.takeIf { id -> id.isNotBlank() } }.distinct()
    }
        .distinctUntilChanged()
        .flatMapLatest { ids -> epg.nowNext(ids) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val recentMovies: StateFlow<List<Movie>> = repo.recentMovies().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recentSeries: StateFlow<List<Series>> = repo.recentSeries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _accountWarning = MutableStateFlow<String?>(null)
    /** Channels that failed to play recently: faded in On now. */
    val failedChannelIds: StateFlow<Set<Long>> = library.failedChannelIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** "Your subscription ends in 3 days…", or null when all is well (or unknown). */
    val accountWarning: StateFlow<String?> = _accountWarning.asStateFlow()

    init {
        viewModelScope.launch {
            online.first { it }
            try {
                _accountWarning.value = accountWarning(accounts.refreshStatus(), System.currentTimeMillis() / 1000)
            } catch (e: Exception) {
                // Offline or provider down: no warning rather than a wrong one.
                JbosLog.w(TAG, "Couldn't check the account status", e)
            }
        }
    }

    /** Takes [item] off Continue watching. */
    fun remove(item: ContinueItem) {
        viewModelScope.launch {
            when (item) {
                is ContinueItem.LiveChannel -> repo.forgetLastChannel()
                is ContinueItem.MovieItem -> library.clearPosition(item.movie.id)
                is ContinueItem.SeriesItem -> library.clearSeriesProgress(item.series.id)
            }
        }
    }

    /**
     * Where selecting [item] goes: straight into playback, resuming where it stopped. A series
     * whose last episode was finished plays the next one (this needs its episode list from the
     * provider); if that fails, its page opens instead.
     */
    suspend fun target(item: ContinueItem): HomeTarget = when (item) {
        is ContinueItem.LiveChannel -> HomeTarget.Play(liveRoute(item.channel, item.channel.categoryId))
        is ContinueItem.MovieItem -> HomeTarget.Play(
            PlayerRoute(PlayerKind.MOVIE, item.movie.id, item.movie.categoryId, item.movie.name, item.movie.containerExtension, item.resume.positionMs),
        )
        is ContinueItem.SeriesItem -> seriesTarget(item)
    }

    private suspend fun seriesTarget(item: ContinueItem.SeriesItem): HomeTarget {
        val p = item.progress
        if (p.resumePoint.fraction < FINISHED_FRACTION) {
            return HomeTarget.Play(
                PlayerRoute(
                    kind = PlayerKind.EPISODE,
                    streamId = p.episodeId,
                    title = p.episodeTitle,
                    containerExtension = p.containerExtension,
                    startPositionMs = p.positionMs,
                    seriesId = item.series.id,
                    season = p.season,
                    episodeNumber = p.episodeNumber ?: -1,
                    seriesName = item.series.name,
                ),
            )
        }
        val next = runCatching {
            val details = repo.seriesDetails(item.series.id)
            details.episodes.firstOrNull { it.id == p.episodeId }?.let(details::nextAfter)
        }.onFailure { JbosLog.w(TAG, "Couldn't load series ${item.series.id} for its next episode", it) }.getOrNull()
            ?: return HomeTarget.OpenSeries(item.series.id)
        return HomeTarget.Play(
            PlayerRoute(
                kind = PlayerKind.EPISODE,
                streamId = next.id,
                title = next.title,
                containerExtension = next.containerExtension,
                seriesId = item.series.id,
                season = next.season,
                episodeNumber = next.number ?: -1,
                seriesName = item.series.name,
            ),
        )
    }

    /** On now: zaps through the favourites in the player. */
    fun favouriteRoute(channel: Channel): PlayerRoute = liveRoute(channel, Category.FAVORITES_ID)

    /** A recent channel plays within its own category. */
    fun recentRoute(channel: Channel): PlayerRoute = liveRoute(channel, channel.categoryId)

    fun removeRecent(channel: Channel) {
        viewModelScope.launch { repo.removeRecentChannel(channel.id) }
    }

    private fun liveRoute(channel: Channel, categoryId: String?) = PlayerRoute(PlayerKind.LIVE, channel.id, categoryId, channel.name)

    companion object {
        private const val TAG = "Home"
        const val CONTINUE_LIMIT = 20
        /** Past this, an episode counts as finished and the next one is offered. */
        const val FINISHED_FRACTION = 0.95f
        const val WARN_DAYS = 7

        /** A warning for the home page, or null when the account is fine. [nowSec] is epoch seconds. */
        fun accountWarning(status: AccountStatus, nowSec: Long, zone: ZoneId = ZoneId.systemDefault()): String? {
            if (!status.isActive) {
                return "Your subscription isn't active" + (status.status?.let { " ($it)" } ?: "") + ". Check with your provider."
            }
            val expires = status.expiresAtEpochSec ?: return null
            if (expires <= nowSec) return "Your subscription has expired. Check with your provider."
            val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
            val endDay = Instant.ofEpochSecond(expires).atZone(zone).toLocalDate()
            val days = java.time.temporal.ChronoUnit.DAYS.between(today, endDay)
            if (days >= WARN_DAYS) return null
            val whenText = when (days) {
                0L -> "today"
                1L -> "tomorrow"
                else -> "in $days days, on ${Format.date(expires)}"
            }
            return "Your subscription ends $whenText."
        }
    }
}
