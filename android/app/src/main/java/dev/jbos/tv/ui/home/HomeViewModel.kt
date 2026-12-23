package dev.jbos.tv.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.AccountRepository
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.ComingUp
import dev.jbos.data.repo.ProgrammeHit
import dev.jbos.data.repo.TraktPlaybackImport
import dev.jbos.data.repo.TraktRepository
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.AccountStatus
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContinueItem
import dev.jbos.domain.Movie
import dev.jbos.domain.NowNext
import dev.jbos.domain.Series
import dev.jbos.domain.PosterItem
import dev.jbos.domain.rules.HomeLayout
import dev.jbos.domain.rules.HomeSlot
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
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

/** A category pinned to Home: its name and first posters, in the category's sort order. */
data class PinnedRow(val slot: HomeSlot.Pinned, val title: String, val items: List<PosterItem>)

/** One title in Home's rotating banner, with why it's there ("New film", "For you"). */
data class HeroSlide(val item: PosterItem, val kicker: String) {
    val key: String get() = (if (item is Series) "series:" else "movie:") + item.id
}

/** A banner title's art and words, fetched when it is (about to be) shown. */
data class HeroArt(
    val backdropUrl: String? = null,
    val logoUrl: String? = null,
    val plot: String? = null,
    val genre: String? = null,
    val durationSecs: Int? = null,
    val year: Int? = null,
)

/**
 * Home: a rotating banner, Continue watching, Live now (the last channel with a small preview, then
 * favourite channels), recent channels, recently added movies and series, other apps, and a
 * warning when the subscription is about to end.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
    epg: EpgRepository,
    private val accounts: AccountRepository,
    /** Whether there is an internet connection; the account check waits for it. */
    private val online: Flow<Boolean> = flowOf(true),
    settings: SettingsStore? = null,
    private val apps: InstalledApps? = null,
    /** Removing a film or show also takes it off the profile's Trakt paused list. */
    private val trakt: TraktRepository? = null,
    /** Brings what's paused on Trakt (in other apps too) into Continue watching. */
    private val traktImport: TraktPlaybackImport? = null,
    /** Works out the profile's Trakt recommendations, in the background, twice a day. */
    private val traktRecs: dev.jbos.data.repo.TraktRecommendations? = null,
    /** TMDB art for the banner: logos and backdrops. */
    private val titleExtras: dev.jbos.data.repo.TitleExtrasRepository? = null,
    /** Removals wait here a moment so they can be undone. */
    private val pendingRemovals: dev.jbos.tv.ui.common.PendingRemovals? = null,
) : ViewModel() {
    private val pending: Flow<Set<String>> = pendingRemovals?.pending ?: flowOf(emptySet())

    /** Trakt's recommendations the provider has: "Films for you", "TV shows for you" (TODO 26). */
    val forYouMovies: StateFlow<dev.jbos.data.repo.ForYouRow> = repo.forYou(dev.jbos.domain.ContentType.MOVIE)
        .stateIn(viewModelScope, SharingStarted.Eagerly, dev.jbos.data.repo.ForYouRow.EMPTY)
    val forYouSeries: StateFlow<dev.jbos.data.repo.ForYouRow> = repo.forYou(dev.jbos.domain.ContentType.SERIES)
        .stateIn(viewModelScope, SharingStarted.Eagerly, dev.jbos.data.repo.ForYouRow.EMPTY)

    /** null while loading. */
    val continueWatching: StateFlow<List<ContinueItem>?> = combine(repo.continueWatching(CONTINUE_LIMIT), pending) { items, gone -> items?.filterNot { "continue:${it.key}" in gone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val favouriteChannels: StateFlow<List<Channel>> = repo.channels(Category.FAVORITES_ID)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Channels watched recently, after the one on Continue watching. */
    val recentChannels: StateFlow<List<Channel>> = combine(repo.recentChannels(), pending) { channels, gone -> channels.filterNot { "recent:${it.id}" in gone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Now/next for the favourite, recent and Continue watching channels, by guide id. */
    val nowNext: StateFlow<Map<String, NowNext>> = combine(favouriteChannels, continueWatching, recentChannels) { favs, items, recent ->
        (favs + recent + items.orEmpty().filterIsInstance<ContinueItem.LiveChannel>().map { it.channel })
            .mapNotNull { it.epgChannelId?.takeIf { id -> id.isNotBlank() } }.distinct()
    }
        .distinctUntilChanged()
        .flatMapLatest { ids -> epg.nowNext(ids) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The last search's hits, with the profile they were found for. */
    private var lastComingUp: Pair<String?, List<ProgrammeHit>>? = null
    private val comingUpFound: StateFlow<Pair<String?, List<ProgrammeHit>>?> =
        combine(repo.libraryKey(), repo.follows(), repo.followedSportTeams(), ticker(COMING_UP_REFRESH_MS), epg.updatedAt()) { lib, keywords, teams, _, _ ->
            Triple(lib, keywords, teams)
        }
            // A newer list of keywords cancels the lookup under way: that must not count as "nothing found",
            // or the row would blink out (taking focus with it) whenever a setting is saved.
            .mapLatest { (lib, keywords, teams) ->
                // Teams by their fixtures only: following England finds its matches, not every "England".
                val hits = try { repo.comingUp(keywords, teams = teams.isNotEmpty()) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { JbosLog.w(TAG, "Coming up: the guide search failed", e); null }
                // A search that failed keeps the list there was, rather than emptying the row.
                lib to (hits ?: lastComingUp?.takeIf { it.first == lib }?.second.orEmpty())
            }
            .onEach { lastComingUp = it }
            // Only while Home is on screen: not searching the guide every few minutes under the player.
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * "Coming up for you": programmes in the next day matching the keywords the user follows and
     * the matches (by their fixtures) of the teams they follow in Sport, checked again every few minutes and whenever the guide is
     * re-imported.
     */
    // What the last search found, for this profile only, without what has ended since and with
    // what has started since put first: coming back to Home never shows a stale list while a new
    // search runs.
    val comingUp: StateFlow<List<ProgrammeHit>> = combine(comingUpFound, repo.libraryKey(), ticker(CLOCK_MS)) { found, lib, _ ->
        if (found == null || found.first != lib) emptyList() else ComingUp.order(found.second, System.currentTimeMillis())
    }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** null while loading. */
    private val recentMoviesOrNull: StateFlow<List<Movie>?> = repo.recentMovies().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val recentMovies: StateFlow<List<Movie>> = recentMoviesOrNull.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())


    /** Muted live previews on Home (off for providers that allow one connection). */
    val livePreviews: StateFlow<Boolean> = (settings?.livePreviews ?: flowOf(false))
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _apps = MutableStateFlow<List<InstalledApp>>(emptyList())
    /** The other TV apps on the device, for the apps row. */
    val installedApps: StateFlow<List<InstalledApp>> = _apps

    /** Key of the last focused item ("continue:movie:12", "feature:play"…): restored after the player. */
    var lastFocusedKey by mutableStateOf<String?>(null)

    fun launchApp(packageName: String) { apps?.launch(packageName) }

    suspend fun streamUrl(channel: Channel): String = repo.liveStreamUrl(channel.id)
    /** Which rows Home shows, in what order (Settings → Home page). */
    val layout: StateFlow<HomeLayout> = repo.homeLayout().stateIn(viewModelScope, SharingStarted.Eagerly, HomeLayout.DEFAULT)

    /** Movies and TV Shows categories pinned to Home, by row key. A deleted category has no row. */
    val pinnedRows: StateFlow<Map<String, PinnedRow>> = layout
        .map { l -> l.visible.filterIsInstance<HomeSlot.Pinned>() }
        .distinctUntilChanged()
        .flatMapLatest { slots ->
            if (slots.isEmpty()) return@flatMapLatest flowOf(emptyMap())
            combine(
                slots.map { slot ->
                    combine(repo.namedCategories(slot.type), repo.posters(slot.type, slot.categoryId)) { cats, items ->
                        cats.firstOrNull { it.id == slot.categoryId }?.let { PinnedRow(slot, it.name, items.take(PINNED_LIMIT)) }
                    }
                },
            ) { rows -> rows.filterNotNull().associateBy { it.slot.key } }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Series being watched (or favourites) with episodes the user hasn't seen listed. */
    val newEpisodes: StateFlow<List<Series>> = repo.seriesWithNewEpisodes().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recentSeries: StateFlow<List<Series>> = repo.recentSeries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The Recently added rows end in See all, which opens that category: only when it is listed. */
    val recentSeeAll: StateFlow<Boolean> = repo.hasRecentlyAdded().stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * Home's rotating banner: the newest film first (it's there as soon as the page is), then
     * a film and a show from For you, the newest show, and the next newest films. Each title once.
     */
    val heroSlides: StateFlow<List<HeroSlide>> = combine(recentMovies, recentSeries, forYouMovies, forYouSeries) { films, shows, forFilms, forShows ->
        val withArt = films.filter { it.posterUrl != null }.ifEmpty { films }
        buildList {
            withArt.firstOrNull()?.let { add(HeroSlide(it, "New film")) }
            forFilms.items.firstOrNull { it.posterUrl != null }?.let { add(HeroSlide(it, "For you")) }
            forShows.items.firstOrNull { it.posterUrl != null }?.let { add(HeroSlide(it, "For you")) }
            shows.firstOrNull { it.posterUrl != null }?.let { add(HeroSlide(it, "New show")) }
            withArt.drop(1).forEach { add(HeroSlide(it, "New film")) }
        }.distinctBy { it.key }.take(HERO_SLIDES)
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Which banner slide is showing; kept here so it's the same one after the player. */
    var heroIndex by mutableStateOf(0)

    private val _heroArt = MutableStateFlow<Map<String, HeroArt>>(emptyMap())
    /** Art and words for the banner's slides, by [HeroSlide.key], as they arrive. */
    val heroArt: StateFlow<Map<String, HeroArt>> = _heroArt.asStateFlow()
    private val heroAsked = HashSet<String>()

    /** Fetches [slide]'s backdrop, logo and plot, once: the provider's details, then TMDB's art. */
    fun loadHeroArt(slide: HeroSlide) {
        if (!heroAsked.add(slide.key)) return
        viewModelScope.launch {
            val art = when (val item = slide.item) {
                is Movie -> {
                    val details = runCatching { repo.movieDetails(item.id) }.getOrNull()
                    val extras = titleExtras?.let { runCatching { it.movie(item) }.getOrNull() }
                    HeroArt(
                        backdropUrl = details?.backdropUrl ?: extras?.backdropUrl,
                        logoUrl = extras?.logoUrl,
                        plot = details?.plot,
                        genre = details?.genre,
                        durationSecs = details?.durationSecs,
                        year = details?.year ?: item.year,
                    )
                }
                is Series -> {
                    val extras = titleExtras?.let { runCatching { it.series(item) }.getOrNull() }
                    HeroArt(backdropUrl = extras?.backdropUrl, logoUrl = extras?.logoUrl, plot = item.plot, genre = item.genre, year = item.year)
                }
                else -> HeroArt()
            }
            _heroArt.value = _heroArt.value + (slide.key to art)
        }
    }

    /**
     * True once Continue watching and the banner are known: the page waits for both, so
     * initial focus doesn't land on a lower row before the banner appears above it.
     */
    val ready: StateFlow<Boolean> = combine(continueWatching, recentMoviesOrNull, heroSlides) { items, movies, slides ->
        items != null && movies != null && (movies.isEmpty() || slides.isNotEmpty())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _accountWarning = MutableStateFlow<String?>(null)
    /** Channels that failed to play recently: faded in On now. */
    val failedChannelIds: StateFlow<Set<Long>> = library.failedChannelIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** "Your subscription ends in 3 days…", or null when all is well (or unknown). */
    val accountWarning: StateFlow<String?> = _accountWarning.asStateFlow()

    init {
        // Startup timings (TODO 19): how long after the process started each part was ready.
        val since = { android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() }
        viewModelScope.launch { continueWatching.first { it != null }; JbosLog.i(TAG, "Continue watching ready at ${since()} ms") }
        viewModelScope.launch { recentMoviesOrNull.first { it != null }; JbosLog.i(TAG, "Recent films ready at ${since()} ms") }
        viewModelScope.launch { ready.first { it }; JbosLog.i(TAG, "Home ready at ${since()} ms after the app started") }
        apps?.let { a -> viewModelScope.launch { _apps.value = a.list() } }
        // Background work, once Home has been up a moment, one job at a time: on the Stick's four
        // slow cores, several at once would take the CPU from the first moves around the page.
        viewModelScope.launch {
            ready.first { it }
            delay(GENRE_WARM_UP_DELAY_MS)
            // The genre lists, so Live, Movies and TV Shows open quickly.
            runCatching { repo.warmGenres() }
            // Titles saved before they had keys get them, once (database version 13).
            runCatching { repo.keyTitles() }
            // Last, as it waits for a connection: what's paused on Trakt (in other apps too),
            // and the profile's recommendations.
            traktImport?.let { import -> online.first { it }; runCatching { import.run() }; runCatching { traktRecs?.refresh() } }
        }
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

    /** Takes [item] off Continue watching. Returns the undo, while there is time for it. */
    fun remove(item: ContinueItem): (() -> Unit)? {
        val pending = pendingRemovals ?: run { viewModelScope.launch { forget(item) }; return null }
        val undo = pending.remove("continue:${item.key}") { forget(item) }
        return { undo() }
    }

    // ---- Hold OK on Home: the Watchlist, watched, and taking a pinned row off ----

    private val movieWatchlist: StateFlow<Set<Long>> = library.favoriteIds(dev.jbos.domain.ContentType.MOVIE).stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    private val seriesWatchlist: StateFlow<Set<Long>> = library.favoriteIds(dev.jbos.domain.ContentType.SERIES).stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    private val movieToggles = dev.jbos.tv.ui.common.FavouriteToggles(viewModelScope, dev.jbos.domain.ContentType.MOVIE, library, movieWatchlist)
    private val seriesToggles = dev.jbos.tv.ui.common.FavouriteToggles(viewModelScope, dev.jbos.domain.ContentType.SERIES, library, seriesWatchlist)

    /** Whether [item] is on the Watchlist (as saved). */
    fun onWatchlist(item: PosterItem): Boolean = item.id in (if (item is Series) seriesWatchlist else movieWatchlist).value

    /** Adds [item] to the Watchlist or takes it off; returns whether it is on it now. */
    fun toggleWatchlist(item: PosterItem): Boolean = (if (item is Series) seriesToggles else movieToggles).toggle(item.id)

    /** A film in Continue watching marked watched: it leaves the row (and the Watchlist), with a tick on its poster. */
    fun markWatched(item: ContinueItem.MovieItem) {
        viewModelScope.launch {
            try {
                dev.jbos.tv.ui.common.FilmWatched(repo, library, trakt).set(item.movie.id, true)
                item.olderCopies.forEach { library.clearPosition(it) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't mark the film watched", e)
            }
        }
    }

    /** Takes [channel] out of Favourites (its menu in Live now). */
    fun removeFavouriteChannel(channel: Channel) {
        viewModelScope.launch {
            try {
                library.setFavorite(dev.jbos.domain.ContentType.LIVE, channel.id, false)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't remove the favourite", e)
            }
        }
    }

    /** Takes a pinned category's row off Home. */
    fun unpin(slot: HomeSlot.Pinned) {
        viewModelScope.launch {
            try {
                repo.updateHomeLayout { it.unpin(slot.type, slot.categoryId) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't take the row off Home", e)
            }
        }
    }

    private suspend fun forget(item: ContinueItem) {
        when (item) {
            is ContinueItem.LiveChannel -> repo.forgetLastChannel()
            is ContinueItem.MovieItem -> {
                library.clearPosition(item.movie.id)
                // Copies folded into this card would come back from behind it.
                item.olderCopies.forEach { library.clearPosition(it) }
                trakt?.forgetProgress("movie", item.movie.name, item.movie.year, repo.tmdbId(item.movie.id))
            }
            is ContinueItem.SeriesItem -> {
                library.clearSeriesProgress(item.series.id)
                item.olderCopies.forEach { library.clearSeriesProgress(it) }
                trakt?.forgetProgress("show", item.series.name, item.series.year, repo.showTmdbId(item.series.id))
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

    /** A banner film, from the start. */
    fun movieRoute(movie: Movie): PlayerRoute =
        PlayerRoute(PlayerKind.MOVIE, movie.id, movie.categoryId, movie.name, movie.containerExtension)

    /** On now: zaps through the favourites in the player. */
    fun favouriteRoute(channel: Channel): PlayerRoute = liveRoute(channel, Category.FAVORITES_ID)

    /** A recent channel plays within its own category. */
    fun recentRoute(channel: Channel): PlayerRoute = liveRoute(channel, channel.categoryId)

    /** Takes [channel] off Recent channels. Returns the undo, while there is time for it. */
    fun removeRecent(channel: Channel): (() -> Unit)? {
        val pending = pendingRemovals ?: run { viewModelScope.launch { repo.removeRecentChannel(channel.id) }; return null }
        val undo = pending.remove("recent:${channel.id}") { repo.removeRecentChannel(channel.id) }
        return { undo() }
    }

    /** A followed programme on now plays its channel within the channel's category. */
    fun programmeRoute(hit: ProgrammeHit): PlayerRoute = liveRoute(hit.channel, hit.channel.categoryId)

    private fun liveRoute(channel: Channel, categoryId: String?) = PlayerRoute(PlayerKind.LIVE, channel.id, categoryId, channel.name)

    companion object {
        /** After Home's own loading, before the user is likely to open a section. */
        const val GENRE_WARM_UP_DELAY_MS = 3_000L
        private const val TAG = "Home"
        const val CONTINUE_LIMIT = 20
        /** Past this, an episode counts as finished and the next one is offered. */
        const val FINISHED_FRACTION = 0.95f
        const val WARN_DAYS = 7
        /** Posters in a pinned category row. */
        const val PINNED_LIMIT = 30
        /** Titles in the rotating banner. */
        const val HERO_SLIDES = 6
        const val COMING_UP_REFRESH_MS = 5 * 60 * 1000L
        /** How often Coming up drops what has ended. */
        const val CLOCK_MS = 60_000L

        private fun ticker(periodMs: Long): Flow<Unit> = flow {
            while (true) { emit(Unit); delay(periodMs) }
        }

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
