package dev.jbos.tv.di

import kotlinx.coroutines.launch
import android.app.Application
import dev.jbos.data.log.JbosLog
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.repo.AccountRepository
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.EpgRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.store.CredentialStore
import dev.jbos.data.store.SettingsStore
import dev.jbos.data.store.StringCipher
import dev.jbos.data.sync.SyncManager
import dev.jbos.tv.net.NetworkMonitor
import dev.jbos.tv.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Manual dependency injection: one object that builds and holds the app's singletons.
 *
 * Why not Hilt? There are only a handful of dependencies, and plain constructors are easier to
 * follow while learning Android (no annotation processing, no generated code, faster builds).
 * If the graph grows, every class here already takes its dependencies through its constructor,
 * so moving to Hilt is mechanical.
 */
class AppContainer(
    val app: Application,
    /** Tests pass a fake; production uses the Android Keystore. */
    private val credentialCipher: StringCipher? = null,
    /** Tests: settings in a file of this run's own, not the process-wide one (see SettingsStore). */
    private val ownSettingsFile: Boolean = false,
) {

    /** Lives as long as the process; used for work that must outlive a screen (sync). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Removals waiting out their undo window (see PendingRemovals). */
    val pendingRemovals = dev.jbos.tv.ui.common.PendingRemovals(appScope)

    /** Tests only: answers requests instead of the network (UiTourTest serves made-up replies). */
    @androidx.annotation.VisibleForTesting
    var fakeNetwork: okhttp3.Interceptor? = null

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain -> fakeNetwork?.intercept(chain) ?: chain.proceed(chain.request()) }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(userAgentInterceptor)
            .apply { if (BuildConfig.DEBUG) addInterceptor(redactingLogInterceptor) }
            .build()
    }

    /** Player gets the same connection pool but a tighter read timeout to detect stalled streams. */
    val playerHttpClient: OkHttpClient by lazy {
        okHttpClient.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()
    }

    val database: JbosDatabase by lazy { JbosDatabase.create(app) }
    val credentialStore: CredentialStore by lazy {
        credentialCipher?.let { CredentialStore(app, it) } ?: CredentialStore(app)
    }
    val settingsStore: SettingsStore by lazy {
        if (ownSettingsFile) SettingsStore.ofOwnFile(java.io.File(app.filesDir, "datastore/settings-run.preferences_pb"))
        else SettingsStore(app)
    }
    val accountRepository: AccountRepository by lazy { AccountRepository(credentialStore, okHttpClient) }
    val profileRepository: dev.jbos.data.repo.ProfileRepository by lazy {
        dev.jbos.data.repo.ProfileRepository(database, accountRepository, settingsStore, onDeleted = { traktStore.clear(it) })
    }
    /** Trakt sign-ins (encrypted) and title matches (TODO 26). */
    val traktStore: dev.jbos.data.store.TraktStore by lazy {
        credentialCipher?.let { dev.jbos.data.store.TraktStore(app, it) } ?: dev.jbos.data.store.TraktStore(app)
    }
    /** The Trakt API; null without a client id for this build. Tests replace it. */
    var traktClient: dev.jbos.xtream.trakt.TraktClient? = BuildConfig.TRAKT_CLIENT_ID.takeIf { it.isNotBlank() }?.let {
        dev.jbos.xtream.trakt.TraktClient(okHttpClient, it, userAgent = "JBOS/" + BuildConfig.VERSION_NAME)
    }
    val traktRepository: dev.jbos.data.repo.TraktRepository by lazy {
        dev.jbos.data.repo.TraktRepository(profileRepository, traktStore, traktClient, appScope)
    }
    /** Trakt's recommendations the provider has, per profile; "For both of you" on Household. */
    val traktRecommendations: dev.jbos.data.repo.TraktRecommendations by lazy {
        dev.jbos.data.repo.TraktRecommendations(traktRepository, catalogRepository, profileRepository, settingsStore)
    }
    /** Brings what's paused on Trakt into Continue watching. */
    val traktImport: dev.jbos.data.repo.TraktPlaybackImport by lazy {
        dev.jbos.data.repo.TraktPlaybackImport(traktRepository, catalogRepository, libraryRepository, profileRepository)
    }
    val catalogRepository: CatalogRepository by lazy {
        CatalogRepository(database, accountRepository, settingsStore, profileRepository, cacheDir = app.cacheDir).also { repo ->
            repo.fixtures = { team -> fixturesLookup?.invoke(team).orEmpty() }
        }
    }
    /** Upcoming matches of a followed team, for kick-off times (TheSportsDB). Tests set it to null. */
    var fixturesLookup: (suspend (String) -> List<dev.jbos.domain.rules.Fixture>)? = { team -> fixturesRepository.fixtures(team) }
    private val fixturesRepository: dev.jbos.data.repo.FixturesRepository by lazy {
        val client = dev.jbos.xtream.sportsdb.SportsDbClient(okHttpClient)
        dev.jbos.data.repo.FixturesRepository(client::searchTeams, client::nextEvents)
    }
    /**
     * Fetches a show's episode list from TVmaze (title and year only). Tests replace it, so they
     * never reach the internet.
     */
    var episodeLookup: suspend (String, Int?) -> List<dev.jbos.domain.rules.ListedEpisode>? = { title, year ->
        val tvmaze = dev.jbos.xtream.tvmaze.TvmazeClient(okHttpClient)
        tvmaze.findShow(title, year)?.let { show ->
            tvmaze.episodes(show.id).map { dev.jbos.domain.rules.ListedEpisode(it.season, it.number, it.name, it.airdate) }
        }
    }
    /**
     * An episode's real intro, recap and credits times from IntroDB, by (series name, year, season,
     * episode). Only the show's title and year go to TVmaze (for its IMDb id), and only that id
     * and the numbers to IntroDB. Tests set it to null, so they never reach the internet.
     */
    var skipTimesLookup: (suspend (String, Int?, Int, Int) -> dev.jbos.domain.rules.EpisodeTimes?)? = { name, year, season, episode ->
        skipTimes.times(name, year, season, episode)
    }
    private val skipTimes: dev.jbos.data.repo.SkipTimesRepository by lazy {
        val tvmaze = dev.jbos.xtream.tvmaze.TvmazeClient(okHttpClient)
        val introDb = dev.jbos.xtream.introdb.IntroDbClient(okHttpClient)
        dev.jbos.data.repo.SkipTimesRepository(
            findImdbId = { title, year -> tvmaze.findShow(title, year)?.imdb },
            segments = { imdb, season, episode ->
                introDb.segments(imdb, season, episode)?.let { s ->
                    dev.jbos.domain.rules.EpisodeTimes(
                        introStartMs = s.intro?.startMs, introEndMs = s.intro?.endMs,
                        recapStartMs = s.recap?.startMs, recapEndMs = s.recap?.endMs,
                        creditsStartMs = s.credits?.startMs,
                        noIntro = s.noIntro, noRecap = s.noRecap,
                    )
                }
            },
        )
    }
    /** OpenSubtitles, with the owner's key; null without one. Tests set it to null, so they never reach it. */
    var openSubtitlesClient: dev.jbos.xtream.opensubtitles.OpenSubtitlesClient? =
        BuildConfig.OPENSUBTITLES_API_KEY.takeIf { it.isNotBlank() }?.let {
            dev.jbos.xtream.opensubtitles.OpenSubtitlesClient(okHttpClient, it, userAgent = "JBOS v" + BuildConfig.VERSION_NAME)
        }
    /** The household's OpenSubtitles sign-in (encrypted). */
    val openSubtitlesStore: dev.jbos.data.store.OpenSubtitlesStore by lazy {
        credentialCipher?.let { dev.jbos.data.store.OpenSubtitlesStore(app, it) } ?: dev.jbos.data.store.OpenSubtitlesStore(app)
    }
    /** Subtitles for films and episodes whose streams have none (kept on the device once downloaded). */
    val subtitles: dev.jbos.data.repo.SubtitleRepository by lazy {
        val tvmaze = dev.jbos.xtream.tvmaze.TvmazeClient(okHttpClient)
        dev.jbos.data.repo.SubtitleRepository(
            dir = java.io.File(app.filesDir, "subtitles"),
            client = openSubtitlesClient,
            store = openSubtitlesStore,
            tmdbIdOf = { t -> if (t.episode) catalogRepository.seriesTmdbId(t.seriesId) else catalogRepository.tmdbId(t.id) },
            showImdbIdOf = { title, year -> tvmaze.findShow(title, year)?.imdb },
        )
    }
    val episodeGuide: dev.jbos.data.repo.EpisodeGuideRepository by lazy {
        dev.jbos.data.repo.EpisodeGuideRepository({ title, year -> episodeLookup(title, year) })
    }
    /** TMDB's films for a title and year (only those are sent); null without the owner's key. Tests replace it. */
    var movieGenreLookup: (suspend (String, Int?) -> List<dev.jbos.xtream.tmdb.TmdbMovie>)? =
        tmdbClient?.let { tmdb -> { title, year -> tmdb.searchMovies(title, year) } }
    /** TMDB's client, with the owner's key; null without one. */
    private val tmdbClient: dev.jbos.xtream.tmdb.TmdbClient?
        get() = BuildConfig.TMDB_API_KEY.takeIf { it.isNotBlank() }?.let { dev.jbos.xtream.tmdb.TmdbClient(okHttpClient, it) }
    /** Cast, logos, backdrops and "More like this" from TMDB, for detail pages and Home. Tests replace the lookups. */
    var titleExtrasLookup: (suspend (String, Long) -> dev.jbos.xtream.tmdb.TmdbExtras?)? =
        tmdbClient?.let { tmdb -> { type, id -> tmdb.extras(type, id) } }
    val titleExtras: dev.jbos.data.repo.TitleExtrasRepository by lazy {
        val tmdb = tmdbClient
        dev.jbos.data.repo.TitleExtrasRepository(
            catalogRepository, titleExtrasLookup,
            search = tmdb?.let { t -> { kind, title, year -> if (kind == "tv") t.searchShows(title, year) else t.searchMovies(title, year) } },
        )
    }
    val movieGenres: dev.jbos.data.repo.MovieGenreRepository by lazy {
        val tmdb = tmdbClient.takeIf { movieGenreLookup != null }
        dev.jbos.data.repo.MovieGenreRepository(
            database, accountRepository, catalogRepository, movieGenreLookup,
            showLookup = tmdb?.let { t -> { title, year -> t.searchShows(title, year) } },
            trendingLookup = tmdb?.let { t -> { type -> t.trending(if (type == dev.jbos.domain.ContentType.SERIES) "tv" else "movie") } },
            settings = settingsStore,
            popularityLookup = tmdb?.let { t -> { type, id -> t.popularity(if (type == dev.jbos.domain.ContentType.SERIES) "tv" else "movie", id) } },
        )
    }
    val libraryRepository: LibraryRepository by lazy { LibraryRepository(database, accountRepository, profileRepository) }
    /** A guide preview on its way to the full-screen player (TODO 38). */
    val previewHandoff = dev.jbos.tv.ui.player.PreviewHandoff()
    /** The sleep timer: one for the app, so it carries on from one player screen to the next. */
    val sleepTimer = dev.jbos.tv.ui.player.SleepTimer(appScope)
    /** When a remote key was last pressed anywhere in the app. */
    @Volatile var lastKeyAtMs: Long = 0L
    val syncManager: SyncManager by lazy {
        SyncManager(database, accountRepository, settingsStore, appScope, onFinished = {
            epgRepository.refresh()
            appScope.launch { runCatching { catalogRepository.checkNewEpisodes() } } // the "New episodes" badge
            appScope.launch { movieGenres.fetch() } // films' genres from TMDB, for new films
        })
    }
    /** Whether there is an internet connection: drives the offline banner, and holds back network work. */
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(app) }
    val epgRepository: EpgRepository by lazy { EpgRepository(database, accountRepository, settingsStore, catalogRepository, appScope) }

    companion object {
        val USER_AGENT = "JBOS/${BuildConfig.VERSION_NAME} (Android TV)"

        private val userAgentInterceptor = Interceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }

        /**
         * Debug-only logging that never prints query strings or paths (they contain credentials).
         * Only player_api calls are logged, by their `action`: stream and image requests would flood it.
         */
        private val redactingLogInterceptor = Interceptor { chain ->
            val req = chain.request()
            val start = System.nanoTime()
            val res = try {
                chain.proceed(req)
            } catch (e: IOException) {
                JbosLog.w("HTTP", "${req.method} ${req.url.host} ${apiAction(req.url)} failed after ${JbosLog.msSince(start)} ms", e)
                throw e
            }
            if (req.url.encodedPath.endsWith(".php")) {
                JbosLog.i("HTTP", "${req.method} ${req.url.host} ${apiAction(req.url)} -> ${res.code} (${JbosLog.msSince(start)} ms to headers)")
            }
            res
        }

        private fun apiAction(url: HttpUrl): String = url.queryParameter("action") ?: url.encodedPath.substringAfterLast('/')
    }
}
