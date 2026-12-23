package dev.jbos.data.repo

import androidx.room.withTransaction
import dev.jbos.data.db.IdAndName
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.SeriesEpisodeCountEntity
import dev.jbos.data.db.SeriesToCheck
import dev.jbos.data.db.VodStreamEntity
import dev.jbos.data.db.toDomain
import dev.jbos.data.log.JbosLog
import dev.jbos.data.store.PictureMode
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.ContinueItem
import dev.jbos.domain.EpgProgramme
import dev.jbos.domain.ResumePoint
import dev.jbos.domain.Movie
import dev.jbos.domain.MovieDetails
import dev.jbos.domain.PosterItem
import dev.jbos.domain.Series
import dev.jbos.domain.SeriesDetails
import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.EpisodeCount
import dev.jbos.domain.rules.HomeLayout
import dev.jbos.domain.rules.NewEpisodes
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.domain.rules.ContinueDedupe
import dev.jbos.domain.rules.CopyPicker
import dev.jbos.domain.rules.Genre
import dev.jbos.domain.rules.QualityDedupe
import dev.jbos.domain.rules.SeparatorRows
import dev.jbos.domain.rules.SortOrder
import dev.jbos.domain.rules.Sport
import dev.jbos.domain.rules.Fixture
import dev.jbos.domain.rules.Matches
import dev.jbos.domain.rules.AdultContent
import dev.jbos.domain.rules.Sorting
import dev.jbos.domain.rules.NameCleaner
import dev.jbos.domain.rules.ShowMarkers
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.applyItemRules
import dev.jbos.domain.rules.showingOnly
import dev.jbos.domain.rules.isGroupHidden
import dev.jbos.domain.rules.withGroupToggled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Read side of the catalog: Room-backed Flows for the UI, plus on-demand network calls for
 * details and stream URLs. The user's catalog rules (hidden categories, name clean-up) are
 * applied here, so every screen shows the same cleaned-up view.
 *
 * Besides the provider's categories, the lists include JBOS's own virtual categories
 * ([Category.FAVORITES_ID], [Category.CONTINUE_WATCHING_ID]), so the existing category/item
 * screens show them without special cases.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val settings: SettingsStore,
    /** Whose favourites and Continue watching to show (TODO 10); without it, the household's. */
    private val profiles: ProfileRepository? = null,
    /** Where the film genre index is kept between launches; without it, built anew each launch. */
    private val cacheDir: java.io.File? = null,
    /** A film genre index that took this long to build is kept (tests keep every one). */
    private val filmIndexKeepMs: Long = 300L,
) {
    /** Emits the current account id, or nothing useful until one is configured. */
    private val accountId: Flow<String?> = accounts.credentials.map { it?.accountId }

    private fun <T> perAccount(empty: T, block: (String) -> Flow<T>): Flow<T> =
        accountId.flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    private val library: Flow<Library?> = profiles?.library ?: accountId.map { id -> id?.let { Library(it, it) } }

    /** The current profile's library id ([Library.id]); null with no account. */
    fun libraryKey(): Flow<String?> = library.map { it?.id }.distinctUntilChanged()

    /** Like [perAccount], also giving the current profile's library id ([Library.id]) for its own rows. */
    private fun <T> perLibrary(empty: T, block: (String, String) -> Flow<T>): Flow<T> =
        library.distinctUntilChanged().flatMapLatest { l -> if (l == null) flowOf(empty) else block(l.accountId, l.id) }

    private suspend fun libraryId(): String = profiles?.currentLibrary()?.id ?: accounts.currentCredentials().accountId

    private fun rules(accountId: String, type: ContentType): Flow<CatalogRules> = settings.catalogRules(accountId, type)

    /** Favourites keep the order they were added in (or moved to), unless the user picked another sort. */
    private fun <T : dev.jbos.domain.CatalogItem> List<T>.sortedForFavourites(rules: CatalogRules): List<T> =
        if (rules.sortOrder == SortOrder.PROVIDER || rules.sortOrder == SortOrder.POPULAR) this else Sorting.sort(this, rules.sortOrder)

    /**
     * Visible categories, after the user's hide rules and renames, with the virtual ones first.
     * Live: Favourites. Movies and Series: For you (with the Watchlist above its picks).
     */
    fun categories(type: ContentType): Flow<List<Category>> = perLibrary(emptyList()) { id, lib ->
        // JBOS's genres (TODO 43), or the provider's own categories when the user prefers them.
        val provider = settings.providerCategories(id).flatMapLatest { useProvider ->
            if (useProvider) providerCategoriesOf(id, type) else genreCategories(id, type)
        }
        // Live: the user's own channel lists, under Favourites.
        val lists = if (type == ContentType.LIVE) db.channelListDao().observeLists(lib) else flowOf(emptyList())
        val forYou = if (type == ContentType.LIVE) flowOf(null) else settings.forYou(lib, type).map { it.takeIf { l -> l.picks.isNotEmpty() }?.title }.distinctUntilChanged()
        combine(provider, lists, hasTrending(id, type), forYou) { cats, own, trending, forYouTitle ->
            buildList {
                // Live: Favourites. Movies and Series: For you first, always, as it holds the
                // Watchlist above the picks (Continue watching is on Home).
                if (type == ContentType.LIVE) add(Category(Category.FAVORITES_ID, type, "★ Favourites"))
                else add(Category(Category.FOR_YOU_ID, type, forYouTitle ?: FOR_YOU_TITLE))
                if (trending) add(Category(Category.TRENDING_ID, type, "Trending"))
                own.forEach { add(Category(Category.channelListId(it.listId), type, it.name)) }
                addAll(cats)
            }
        }
    }

    /** Whether Movies and TV Shows list "Recently added": they do unless the user picked the provider's own categories. */
    fun hasRecentlyAdded(): Flow<Boolean> = perAccount(false) { id -> settings.providerCategories(id).map { !it } }

    /**
     * The provider's categories of [type] the user shows (hide rules and renames applied), whether
     * or not the lists show them: they decide what search, genres and Home may include.
     */
    fun providerCategories(type: ContentType): Flow<List<Category>> = perAccount(emptyList()) { providerCategoriesOf(it, type) }

    /** Lists and genres plus the provider's categories, for naming a category pinned to Home. */
    fun namedCategories(type: ContentType): Flow<List<Category>> =
        if (type == ContentType.MOVIE) combine(categories(type), providerCategories(type), sportCategories()) { shown, provider, sport -> shown + provider + sport + retiredLists(type) }
        else combine(categories(type), providerCategories(type)) { shown, provider -> shown + provider + retiredLists(type) }

    /** Lists the section no longer shows, still named for a Home row pinned before. */
    private fun retiredLists(type: ContentType): List<Category> =
        if (type == ContentType.LIVE) emptyList()
        else listOf(Category(Category.FAVORITES_ID, type, WATCHLIST_TITLE), Category(Category.CONTINUE_WATCHING_ID, type, "Continue watching"))

    /** The provider's categories the user shows; for films, without the sport ones (they have their own section, TODO 50). */
    private fun providerCategoriesOf(id: String, type: ContentType): Flow<List<Category>> =
        if (type != ContentType.MOVIE) shownCategoriesOf(id, type)
        else shownCategoriesOf(id, type).map { cats -> cats.filterNot { Sport.isSportCategory(it.rawName) } }.distinctUntilChanged()

    /** Every provider category of [type] the user shows (hide rules and renames applied), sport included. */
    private fun shownCategoriesOf(id: String, type: ContentType): Flow<List<Category>> =
        // Shared: Home's pinned rows, Settings and the sections all ask for these; worked out once
        // for them all, not again for each whenever the categories change.
        shownCategories.getOrPut(id to type) {
            db.categoryDao().observe(id, type.name)
                .toCatalog("${type.name.lowercase()} categories", rules(id, type), { it.toDomain() }) { cats, r ->
                    CategoryFilter.apply(cats, r)
                }
                .shareIn(sharedScope, SharingStarted.WhileSubscribed(SHARE_STOP_MS, replayExpirationMillis = 0), replay = 1)
        }

    private val shownCategories = java.util.concurrent.ConcurrentHashMap<Pair<String, ContentType>, Flow<List<Category>>>()
    private val sharedScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

    /** Every provider category of [type] with no hide rules applied (for the category manager), except adult ones: those stay hidden. */
    fun allCategories(type: ContentType): Flow<List<Category>> = perAccount(emptyList()) { id ->
        db.categoryDao().observe(id, type.name).map { rows -> rows.map { it.toDomain() }.filterNot { AdultContent.isAdultCategory(it.rawName) } }.flowOn(Dispatchers.Default)
    }

    fun channels(categoryId: String): Flow<List<Channel>> = perLibrary(emptyList()) { id, lib ->
        val r = rules(id, ContentType.LIVE)
        val listId = Category.channelListOf(categoryId)
        if (Genre.isGenreId(categoryId)) {
            genreChannels(id, categoryId)
        } else if (categoryId == Category.FAVORITES_ID) {
            db.favoriteDao().observeChannels(id, lib).toCatalog("favourite channels", r, { it.toDomain() }) { items, rules ->
                items.map { it.renamed(rules) }
            }
        } else if (listId != null) {
            db.channelListDao().observeChannels(id, lib, listId).toCatalog("list channels", r, { it.toDomain() }) { items, rules ->
                items.map { it.renamed(rules) }
            }
        } else {
            db.liveStreamDao().observeByCategory(id, categoryId).toCatalog("channels", r, { it.toDomain() }) { items, rules ->
                applyItemRules(items, rules).map { it.renamed(rules) }
            }
        }
    }

    fun movies(categoryId: String): Flow<List<Movie>> = perLibrary(emptyList()) { id, lib ->
        val r = rules(id, ContentType.MOVIE)
        if (Genre.isGenreId(categoryId)) return@perLibrary genreMovies(id, categoryId)
        if (categoryId == Category.TRENDING_ID) return@perLibrary trendingMovies(id)
        if (categoryId == Category.FOR_YOU_ID) return@perLibrary forYouMovies(id, lib)
        if (Sport.isSportId(categoryId)) return@perLibrary sportMovies(id, categoryId)
        when (categoryId) {
            Category.FAVORITES_ID ->
                // A film favourited in two copies shows once: the first one favourited.
                db.favoriteDao().observeMovies(id, lib).toCatalog("favourite movies", r, { it.toDomain() }) { items, rules ->
                    TitleDedupe.distinct(items.asSequence()).toList().sortedForFavourites(rules).map { it.renamed(rules) }
                }
            Category.CONTINUE_WATCHING_ID ->
                db.playbackPositionDao().observeMovies(id, lib, CONTINUE_WATCHING_LIMIT)
                    .toCatalog("movies to continue", r, { it.vod.toDomain() }) { items, rules ->
                        TitleDedupe.distinct(items.asSequence()).map { it.renamed(rules) }.toList()
                    }
            // One poster per title (TODO 48): the copy picked on its detail page, else the best one.
            // Grouped before renaming, as the language tags decide the pick.
            else -> combine(db.vodStreamDao().observeByCategory(id, categoryId), r, settings.movieVersionPicks(id)) { rows, rules, picks ->
                val start = System.nanoTime()
                val items = applyItemRules(rows.map { it.toDomain() }, rules, popularityFor(id, ContentType.MOVIE, rules))
                CopyPicker.onePerTitle(items, rules, picks, storedKeys(rows.associate { it.streamId to it.titleKey })) { it.posterUrl != null }.map { it.renamed(rules) }
                    .also { JbosLog.i(TAG, "Loaded ${it.size} movies (${items.size} with copies) in ${JbosLog.msSince(start)} ms") }
            }.flowOn(Dispatchers.Default)
        }
    }

    fun series(categoryId: String): Flow<List<Series>> = perLibrary(emptyList()) { id, lib ->
        val r = rules(id, ContentType.SERIES)
        val dao = db.seriesDao()
        if (Genre.isGenreId(categoryId)) return@perLibrary genreSeries(id, categoryId)
        if (categoryId == Category.TRENDING_ID) return@perLibrary trendingSeries(id)
        if (categoryId == Category.FOR_YOU_ID) return@perLibrary forYouSeries(id, lib)
        when (categoryId) {
            Category.FAVORITES_ID ->
                dao.observeFavorites(id, lib).toCatalog("favourite series", r, { it.toDomain() }) { items, rules ->
                    TitleDedupe.distinct(items.asSequence()).toList().sortedForFavourites(rules).map { it.renamed(rules) }
                }
            Category.CONTINUE_WATCHING_ID ->
                dao.observeInProgress(id, lib, CONTINUE_WATCHING_LIMIT)
                    .toCatalog("series to continue", r, { it.toDomain() }) { items, rules ->
                        TitleDedupe.distinct(items.asSequence()).map { it.renamed(rules) }.toList()
                    }
            // One poster per show (TODO 48), the best copy standing for it.
            else -> combine(dao.observeByCategory(id, categoryId), r) { rows, rules ->
                val start = System.nanoTime()
                val items = applyItemRules(rows.map { it.toDomain() }, rules, popularityFor(id, ContentType.SERIES, rules))
                CopyPicker.onePerTitle(items, rules, keyOf = storedKeys(rows.associate { it.seriesId to it.titleKey })) { it.posterUrl != null }.map { it.renamed(rules) }
                    .also { JbosLog.i(TAG, "Loaded ${it.size} series in ${JbosLog.msSince(start)} ms") }
            }.flowOn(Dispatchers.Default)
        }
    }

    /** Movies or series of a category, for the shared poster grid. */
    fun posters(type: ContentType, categoryId: String): Flow<List<PosterItem>> = when (type) {
        ContentType.MOVIE -> movies(categoryId)
        ContentType.SERIES -> series(categoryId)
        ContentType.LIVE -> flowOf(emptyList())
    }

    suspend fun seriesItem(seriesId: Long): Series? {
        val id = accounts.currentCredentials().accountId
        return db.seriesDao().get(id, seriesId)?.toDomain()?.renamed(rules(id, ContentType.SERIES).first())
    }

    /** Fetches get_series_info: seasons and episodes. */
    suspend fun seriesDetails(seriesId: Long): SeriesDetails {
        val info = accounts.client().seriesInfo(seriesId)
        val r = rules(accounts.currentCredentials().accountId, ContentType.SERIES).first()
        val series = seriesItem(seriesId) ?: Series(
            id = seriesId,
            name = clean(info.name ?: "Series $seriesId", r),
            posterUrl = info.coverUrl,
            categoryId = null,
            rating = info.rating,
            addedEpochSec = null,
            year = TitleNormalizer.extractYear(info.releaseDate ?: ""),
            plot = info.plot,
            genre = info.genre,
            providerOrder = 0,
        )
        return withContext(Dispatchers.Default) { info.toDomain(series) }
    }

    suspend fun episodeStreamUrl(episodeId: Long, containerExtension: String?): String =
        accounts.client().urls.episode(episodeId, containerExtension)

    // ---- Search ----

    /**
     * Searches channels, movies and series by name, ignoring case, accents and punctuation.
     * Results in categories the user has hidden are left out, so search matches what they browse.
     */
    suspend fun search(query: String, limitPerType: Int = SEARCH_LIMIT): SearchResults {
        val q = TitleNormalizer.normalize(query)
        if (q.length < 2) return SearchResults.EMPTY
        val id = accounts.currentCredentials().accountId
        val started = System.nanoTime()
        val pattern = "%$q%"
        val prefix = "$q%"
        val wordStart = "% $q%"
        // Fetch extra rows: some fall in hidden categories and are dropped below.
        val fetch = limitPerType * 4
        val visibleLive = visibleCategoryIds(ContentType.LIVE)
        val visibleMovies = visibleCategoryIds(ContentType.MOVIE)
        val visibleSeries = visibleCategoryIds(ContentType.SERIES)
        val liveRules = rules(id, ContentType.LIVE).first()
        val movieRules = rules(id, ContentType.MOVIE).first()
        val seriesRules = rules(id, ContentType.SERIES).first()
        val picks = settings.movieVersionPicks(id).first()
        val prepared = System.nanoTime()
        val channels = db.searchDao().channels(id, pattern, prefix, wordStart, fetch)
        val movies = db.searchDao().movies(id, pattern, prefix, wordStart, fetch)
        val series = db.seriesDao().search(id, pattern, prefix, wordStart, fetch)
        val queried = System.nanoTime()
        return withContext(Dispatchers.Default) {
            fun visible(categoryId: String?, ids: Set<String>) = categoryId == null || categoryId in ids
            SearchResults(
                query = query,
                channels = channels.asSequence().filter { visible(it.categoryId, visibleLive) }.map { it.toDomain() }
                    .filterNot { liveRules.hideSeparators && SeparatorRows.isSeparator(it.name) }
                    .map { it.renamed(liveRules) }.take(limitPerType).toList(),
                // One hit per film and per show (TODO 48), the best copy standing for it.
                movies = CopyPicker.onePerTitle(movies.filter { visible(it.categoryId, visibleMovies) }.map { it.toDomain() }, movieRules, picks) { it.posterUrl != null }
                    .map { it.renamed(movieRules) }.take(limitPerType),
                series = CopyPicker.onePerTitle(series.filter { visible(it.categoryId, visibleSeries) }.map { it.toDomain() }, seriesRules) { it.posterUrl != null }
                    .map { it.renamed(seriesRules) }.take(limitPerType),
                programmes = searchProgrammes(query, limitPerType / 2),
            ).also {
                JbosLog.i(TAG, "Search found ${it.channels.size} channels, ${it.movies.size} movies, ${it.series.size} series, ${it.programmes.size} programmes in ${JbosLog.msSince(started)} ms " +
                    "(setup ${(prepared - started) / 1_000_000}, names ${(queried - prepared) / 1_000_000})")
            }
        }
    }

    /**
     * Films whose title contains [query], one per title, in the categories the user shows: what
     * [search] finds among films, without searching channels, shows and the guide too. For
     * matching titles from elsewhere (Trakt), which runs in the background.
     */
    suspend fun searchMovies(query: String, limit: Int = SEARCH_LIMIT): List<Movie> {
        val q = TitleNormalizer.normalize(query)
        if (q.length < 2) return emptyList()
        val id = accounts.currentCredentials().accountId
        val visible = visibleCategoryIds(ContentType.MOVIE)
        val r = rules(id, ContentType.MOVIE).first()
        val picks = settings.movieVersionPicks(id).first()
        val rows = db.searchDao().movies(id, "%$q%", "$q%", "% $q%", limit * 4)
        return withContext(Dispatchers.Default) {
            CopyPicker.onePerTitle(rows.filter { it.categoryId == null || it.categoryId in visible }.map { it.toDomain() }, r, picks) { it.posterUrl != null }
                .map { it.renamed(r) }.take(limit)
        }
    }

    /** Shows whose title contains [query], one per title: [searchMovies] for shows. */
    suspend fun searchSeries(query: String, limit: Int = SEARCH_LIMIT): List<Series> {
        val q = TitleNormalizer.normalize(query)
        if (q.length < 2) return emptyList()
        val id = accounts.currentCredentials().accountId
        val visible = visibleCategoryIds(ContentType.SERIES)
        val r = rules(id, ContentType.SERIES).first()
        val rows = db.seriesDao().search(id, "%$q%", "$q%", "% $q%", limit * 4)
        return withContext(Dispatchers.Default) {
            CopyPicker.onePerTitle(rows.filter { it.categoryId == null || it.categoryId in visible }.map { it.toDomain() }, r) { it.posterUrl != null }
                .map { it.renamed(r) }.take(limit)
        }
    }

    /**
     * Guide programmes on now or coming up (within [withinMs]) whose title contains [query], soonest
     * first, each with a channel that shows it: a favourite if there is one, else the first in a
     * category the user shows. One entry per airing, however many copies of the channel exist.
     */
    suspend fun searchProgrammes(query: String, limit: Int = 20, withinMs: Long = PROGRAMME_SEARCH_MS, now: Long = System.currentTimeMillis()): List<ProgrammeHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val id = accounts.currentCredentials().accountId
        val rows = db.epgDao().searchTitles(id, "%$q%", now, now + withinMs, limit * 4)
        if (rows.isEmpty()) return emptyList()
        val visible = visibleCategoryIds(ContentType.LIVE)
        val favourites = db.favoriteDao().observeIds(libraryId(), ContentType.LIVE.name).first().toSet()
        val r = rules(id, ContentType.LIVE).first()
        val channelFor = db.epgDao().channelsForGuideIds(id, rows.map { it.channelId }.distinct())
            .filter { it.streamId in favourites || it.categoryId == null || it.categoryId in visible }
            .groupBy { it.epgChannelId }
            .mapValues { (_, list) -> (list.firstOrNull { it.streamId in favourites } ?: list.first()).toDomain().renamed(r) }
        return rows.asSequence()
            .mapNotNull { p -> channelFor[p.channelId]?.let { ProgrammeHit(p.toDomain(), it) } }
            .distinctBy { it.programme.channelId to it.programme.startMs }
            .take(limit).toList()
    }

    // ---------- Reminders ----------

    /** Upcoming matches of a followed team (by its key), for kick-off times; null: none looked up (tests). */
    var fixtures: (suspend (String) -> List<Fixture>)? = null

    /** The programmes the user asked to be reminded of, soonest first; ones already over are left out. */
    fun reminders(now: () -> Long = System::currentTimeMillis): Flow<List<Reminder>> = perAccount(emptyList()) { id ->
        settings.reminderLines(id).map { lines -> lines.mapNotNull(Reminder::decode).filter { it.stopMs > now() }.sortedBy { it.startMs } }
    }

    /** Sets, or clears, a reminder for [hit]. Reminders already over are tidied away at the same time. */
    suspend fun setReminder(hit: ProgrammeHit, on: Boolean) {
        val id = accounts.currentCredentials().accountId
        val reminder = Reminder.of(if (hit.kickoffMs != null) hit else withKickoffs(listOf(hit)).first())
        val now = System.currentTimeMillis()
        settings.updateReminderLines(id) { lines ->
            val kept = lines.mapNotNull(Reminder::decode).filter { it.stopMs > now && it.key != reminder.key }
            (if (on) kept + reminder else kept).map(Reminder::encode)
        }
    }

    /** Drops the reminders [keys] (once they have popped up). */
    suspend fun clearReminders(keys: Collection<String>) {
        val id = accounts.currentCredentials().accountId
        settings.updateReminderLines(id) { lines -> lines.filterNot { Reminder.decode(it)?.key in keys } }
    }

    /** What to look for in the guide for the teams followed in Sport ("arsenal", "man utd"…). */
    fun followedTeamNames(): Flow<List<String>> = followedSportTeams().map { keys -> keys.flatMap(Sport::searchNames) }.distinctUntilChanged()

    /**
     * [hits] with their kick-off times where known: from the fixtures of the teams followed in
     * Sport, else from the guide's own words ("Kick-off 4.30pm").
     */
    suspend fun withKickoffs(hits: List<ProgrammeHit>): List<ProgrammeHit> {
        if (hits.isEmpty()) return hits
        val teams = runCatching { followedSportTeams().first() }.getOrDefault(emptySet())
        val lookup = fixtures
        val byTeam = if (lookup == null) emptyMap() else teams.associateWith { runCatching { lookup(it) }.onFailure { fixtureFailures.incrementAndGet() }.getOrDefault(emptyList()) }
        return hits.map { hit ->
            val p = hit.programme
            val fromFixtures = byTeam.firstNotNullOfOrNull { (team, list) ->
                Sport.ofTeamKey(team)?.let { sport -> Matches.kickoffFromFixtures(p.title, p.startMs, p.stopMs, list, sport) }
            }
            val kickoff = fromFixtures
                ?: Matches.kickoffFromText(p.description, p.startMs, p.stopMs)
                ?: Matches.kickoffFromText(p.title, p.startMs, p.stopMs)
            if (kickoff == null) hit else hit.copy(kickoffMs = kickoff)
        }
    }

    /**
     * What should pop up at [now]: reminders set by hand, and (when Settings allows) programmes
     * matching followed keywords and teams. A match pops up [Reminder.MATCH_EARLY_MS] before kick-off when
     * that is known, anything else [Reminder.REMINDER_EARLY_MS] before it starts. The same event on several
     * channels is one alert, on the channel most likely wanted (a favourite, then one set by hand).
     */
    suspend fun dueReminders(now: Long = System.currentTimeMillis()): List<ReminderAlert> {
        val manual = reminders { now }.first()
        val followed = if (settings.remindFollows.first()) followedReminders(now) else emptyList()
        val all = (manual + followed).distinctBy { it.key }
        // The same event on every channel showing it; one listing knowing the kick-off tells the others.
        val groups = mutableListOf<MutableList<Reminder>>()
        for (r in all.sortedBy { it.startMs }) {
            groups.firstOrNull { g -> g.any { Matches.sameEvent(it.title, it.startMs, it.stopMs, r.title, r.startMs, r.stopMs) } }?.add(r) ?: groups.add(mutableListOf(r))
        }
        val due = groups
            .map { g -> g.firstNotNullOfOrNull { it.kickoffMs }?.let { k -> g.map { if (it.kickoffMs == null) it.copy(kickoffMs = k) else it } } ?: g }
            .filter { g -> g.any { it.isDueAt(now) } }
        if (due.isEmpty()) return emptyList()
        val favourites = runCatching { db.favoriteDao().observeIds(libraryId(), ContentType.LIVE.name).first().toSet() }.getOrDefault(emptySet())
        val manualKeys = manual.map { it.key }.toSet()
        return due.map { g ->
            val ordered = g.sortedWith(compareBy({ it.streamId !in favourites }, { it.key !in manualKeys }, { it.startMs }))
            val main = ordered.first()
            ReminderAlert(main, ordered.drop(1).distinctBy { it.streamId }, logoUrl = runCatching { channel(main.streamId)?.logoUrl }.getOrNull())
        }.sortedBy { it.main.alertAtMs }
    }

    // What's coming up for the keywords and teams followed, looked up every few minutes rather than
    // at every check (several times a minute, even while something plays): each lookup searches
    // every programme in the guide by title. It looks [FOLLOWED_REFRESH_MS] further ahead to cover
    // the checks until the next one; [Reminder.isDueAt] picks out what's due at each.
    private var followedCache: Triple<List<Any?>, Long, List<Reminder>>? = null
    private val fixtureFailures = java.util.concurrent.atomic.AtomicInteger()

    private suspend fun followedReminders(now: Long): List<Reminder> {
        val follows = follows().first()
        val teams = runCatching { followedSportTeams().first() }.getOrDefault(emptySet())
        val accountId = accounts.currentCredentials().accountId
        // A new guide, or another profile (whose favourites pick the channel), looks again.
        val guide = runCatching { settings.epgImportedAt(accountId).first() }.getOrNull()
        val key = listOf(accountId, libraryId(), guide, follows, teams)
        followedCache?.takeIf { it.first == key && now - it.second in 0 until FOLLOWED_REFRESH_MS }?.let { return it.third }
        val failuresBefore = fixtureFailures.get()
        // A wide limit: a keyword on lots of channels now mustn't crowd out what starts next.
        return comingUp(follows, now, withinMs = Reminder.MATCH_EARLY_MS + FOLLOWED_REFRESH_MS, limit = FOLLOWED_LIMIT, teams = true).map(Reminder::of)
            // Kept for the next checks, unless the fixtures couldn't be had: then try again next time.
            .also { if (fixtureFailures.get() == failuresBefore) followedCache = Triple(key, now, it) }
    }

    // ---------- Home page ----------

    /** The home page's rows (Settings → Home page). */
    fun homeLayout(): Flow<HomeLayout> = perAccount(HomeLayout.DEFAULT) { settings.homeLayout(it) }

    suspend fun updateHomeLayout(change: (HomeLayout) -> HomeLayout) =
        settings.updateHomeLayout(accounts.currentCredentials().accountId, change)

    /** The keywords the user follows. */
    fun follows(): Flow<List<String>> = perAccount(emptyList()) { settings.follows(it) }

    /** Adds [keyword] to the followed ones (ignoring case), or removes it. */
    suspend fun setFollowing(keyword: String, follow: Boolean) {
        val id = accounts.currentCredentials().accountId
        val current = settings.follows(id).first()
        settings.setFollows(id, if (follow) current + keyword else current.filterNot { it.equals(keyword.trim(), ignoreCase = true) })
    }

    /**
     * "Coming up for you": programmes in the next [withinMs] whose title matches a followed
     * keyword, on now first, then soonest first (see [ComingUp.order]).
     */
    suspend fun comingUp(
        keywords: List<String>,
        now: Long = System.currentTimeMillis(),
        withinMs: Long = COMING_UP_MS,
        limit: Int = 20,
        /** Also the matches of the teams followed in Sport ([followedMatches]). */
        teams: Boolean = false,
    ): List<ProgrammeHit> {
        val byKeyword = keywords.flatMap { searchProgrammes(it, limit = limit, withinMs = withinMs, now = now) }
        val matches = if (teams) followedMatches(now, withinMs, limit) else emptyList()
        if (byKeyword.isEmpty() && matches.isEmpty()) return emptyList()
        // A match found both ways keeps its kick-off from the fixtures.
        val hits = (matches + byKeyword).distinctBy { it.channel.id to it.programme.startMs }
        return withKickoffs(ComingUp.order(hits, now).take(limit))
    }

    /**
     * The teams followed in Sport playing in the next [withinMs]: only programmes that are one of
     * their fixtures (both sides named, kicking off in it), not anything with the name in it, so
     * following England finds England's football matches, not cricket or a travel show. Nothing
     * when the fixtures can't be had.
     */
    suspend fun followedMatches(now: Long = System.currentTimeMillis(), withinMs: Long = COMING_UP_MS, limit: Int = 20): List<ProgrammeHit> {
        val lookup = fixtures ?: return emptyList()
        val teams = runCatching { followedSportTeams().first() }.getOrDefault(emptySet())
        return teams.flatMap { team ->
            val sport = Sport.ofTeamKey(team) ?: return@flatMap emptyList()
            val list = runCatching { lookup(team) }.onFailure { fixtureFailures.incrementAndGet() }.getOrDefault(emptyList())
            if (list.isEmpty()) return@flatMap emptyList()
            Sport.searchNames(team)
                .flatMap { searchProgrammes(it, limit = limit, withinMs = withinMs, now = now) }
                .mapNotNull { hit ->
                    val p = hit.programme
                    Matches.kickoffFromFixtures(p.title, p.startMs, p.stopMs, list, sport)?.let { hit.copy(kickoffMs = it) }
                }
        }.distinctBy { it.channel.id to it.programme.startMs }
    }

    /**
     * Continue watching for the home page, newest first: the last live channel, unfinished movies
     * and series in progress.
     */
    fun continueWatching(limit: Int = CONTINUE_WATCHING_LIMIT): Flow<List<ContinueItem>> = perLibrary(emptyList()) { id, lib ->
        val lastChannel = settings.lastChannel(lib).map { last ->
            last?.let { (channelId, at) -> db.liveStreamDao().get(id, channelId)?.let { ContinueItem.LiveChannel(it.toDomain(), at) } }
        }
        val movies = db.playbackPositionDao().observeMovies(id, lib, limit)
        val series = combine(db.seriesDao().observeInProgress(id, lib, limit), db.seriesProgressDao().observeAll(lib)) { list, progress ->
            val byId = progress.associateBy { it.seriesId }
            list.mapNotNull { s ->
                byId[s.seriesId]?.let { p -> ContinueItem.SeriesItem(s.toDomain(), p.toDomain(), p.updatedAtEpochMs) to s.titleKey.ifEmpty { TitleDedupe.key(s.name) } }
            }
        }
        combine(lastChannel, movies, series, rules(id, ContentType.LIVE), rules(id, ContentType.MOVIE)) { live, movieRows, seriesItems, liveRules, movieRules ->
            val titleKeys = HashMap<String, String>()
            buildList {
                live?.let { add(it.copy(channel = it.channel.renamed(liveRules))) }
                movieRows.forEach {
                    val item = ContinueItem.MovieItem(it.vod.toDomain().renamed(movieRules), ResumePoint(it.positionMs, it.durationMs), it.updatedAtEpochMs)
                    titleKeys[item.key] = it.vod.titleKey.ifEmpty { TitleDedupe.key(it.vod.name) }
                    add(item)
                }
                seriesItems.forEach { (item, titleKey) -> titleKeys[item.key] = titleKey; add(item) }
            }.sortedByDescending { it.updatedAtMs }
                // One card a title: progress is kept per provider copy (see ContinueDedupe).
                .let { items -> ContinueDedupe.oneEachTitle(items) { titleKeys[it.key] } }
                .take(limit)
        }.combine(rules(id, ContentType.SERIES)) { items, seriesRules ->
            items.map { if (it is ContinueItem.SeriesItem) it.copy(series = it.series.renamed(seriesRules)) else it }
        }.flowOn(Dispatchers.Default)
    }

    /**
     * The recently watched channels after the latest one (which Continue watching shows),
     * newest first.
     */
    fun recentChannels(): Flow<List<Channel>> = perLibrary(emptyList()) { id, lib ->
        combine(settings.recentChannels(lib), settings.lastChannel(lib), rules(id, ContentType.LIVE)) { recent, last, r ->
            // While the latest channel is on Continue watching, it isn't repeated here.
            recent.filter { it != last?.first }.mapNotNull { db.liveStreamDao().get(id, it)?.toDomain()?.renamed(r) }
        }.flowOn(Dispatchers.Default)
    }

    suspend fun removeRecentChannel(channelId: Long) = settings.removeRecentChannel(libraryId(), channelId)

    /** Remembers the live channel just tuned, for Continue watching. */
    suspend fun setLastChannel(channelId: Long) = settings.setLastChannel(libraryId(), channelId)

    /** What has been learned about a show's intro and credits. */
    suspend fun showMarkers(seriesId: Long): ShowMarkers = settings.showMarkers(accounts.currentCredentials().accountId, seriesId)

    suspend fun setShowMarkers(seriesId: Long, markers: ShowMarkers) =
        settings.setShowMarkers(accounts.currentCredentials().accountId, seriesId, markers)

    /** Picture size for a live channel ([channelId]) or, with null, for movies and episodes. */
    suspend fun pictureMode(channelId: Long?): PictureMode = settings.pictureMode(pictureScope(channelId))

    suspend fun setPictureMode(channelId: Long?, mode: PictureMode) = settings.setPictureMode(pictureScope(channelId), mode)

    private suspend fun pictureScope(channelId: Long?) =
        if (channelId == null) "vod" else "live:${accounts.currentCredentials().accountId}:$channelId"

    /** The live channel watched last, if any. */
    suspend fun lastChannelId(): Long? = settings.lastChannel(libraryId()).first()?.first

    /** Removes the last channel from Continue watching (and from the recent channels, so it doesn't just move there). */
    suspend fun forgetLastChannel() {
        val id = libraryId()
        settings.lastChannel(id).first()?.first?.let { settings.removeRecentChannel(id, it) }
        settings.setLastChannel(id, null)
    }

    /** Newest movies in visible categories, for the home page. */
    fun recentMovies(limit: Int = RECENT_LIMIT): Flow<List<Movie>> = perAccount(emptyList()) { id ->
        combine(db.vodStreamDao().observeRecent(id, limit * RECENT_OVERFETCH), providerCategoriesOf(id, ContentType.MOVIE), rules(id, ContentType.MOVIE)) { rows, cats, r ->
            val visible = cats.filterNot { it.isVirtual }.mapTo(HashSet()) { it.id }
            val keys = storedKeys(rows.associate { it.streamId to it.titleKey })
            rows.asSequence().filter { it.categoryId == null || it.categoryId in visible }.map { it.toDomain() }
                .filterNot { r.hideSeparators && SeparatorRows.isSeparator(it.name) }
                .toList()
                // One card per title, not per language or quality copy: the copy CopyPicker
                // would play (English first), not just the newest, whose words may be in Persian.
                .let { CopyPicker.onePerTitle(it, r, keyOf = keys) { item -> item.posterUrl != null } }
                .take(limit)
                // The newest rows may hold only some copies of a title (the English one can be older).
                .map { m -> bestCopy(m, keys(m), visible) { key -> db.vodStreamDao().findByTitleKey(id, key, COPY_LOOKUP_LIMIT).map { it.categoryId to it.toDomain() } }.let { all -> CopyPicker.best(all, r) { it.posterUrl != null } } }
                .map { it.renamed(r) }
        }.flowOn(Dispatchers.Default)
    }

    /** Most recently updated series in visible categories, for the home page. */
    // ---------- New episodes ----------

    /** Series with more episodes than when the user last opened them. */
    fun seriesWithNewEpisodes(): Flow<List<Series>> = perLibrary(emptyList()) { id, lib ->
        combine(db.seriesEpisodeCountDao().observeWithNew(id, lib), rules(id, ContentType.SERIES)) { rows, r ->
            rows.map { it.toDomain().renamed(r) }
        }.flowOn(Dispatchers.Default)
    }

    /** The user has seen [details]' episodes: clears its "New episodes" badge. */
    suspend fun markSeriesSeen(details: SeriesDetails) {
        val id = accounts.currentCredentials().accountId
        val lastModified = db.seriesDao().get(id, details.series.id)?.lastModifiedEpochSec
        val c = NewEpisodes.afterOpen(details.episodes.size, lastModified)
        db.seriesEpisodeCountDao().upsert(SeriesEpisodeCountEntity(id, details.series.id, c.seenCount, c.latestCount, c.checkedLastModified))
    }

    /**
     * Counts the episodes of watched and favourite series the provider says have changed, at most
     * [NewEpisodes.MAX_CHECKS] per run. Returns how many have new episodes. Run after a sync.
     */
    suspend fun checkNewEpisodes(
        /** Fetches a series' episode count; the provider's get_series_info by default. */
        countEpisodes: suspend (Long) -> Int = { seriesId -> accounts.client().seriesInfo(seriesId).episodes.size },
    ): Int = newEpisodesCheck.withLock {
        val id = accounts.currentCredentials().accountId
        val dao = db.seriesEpisodeCountDao()
        val due = dao.toCheck(id).filter { row ->
            NewEpisodes.needsCheck(row.known(), row.lastModifiedEpochSec)
        }.take(NewEpisodes.MAX_CHECKS)
        var withNew = 0
        for (row in due) {
            val count = try {
                countEpisodes(row.seriesId) // the same count markSeriesSeen sees
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't count the episodes of series ${row.seriesId}", e)
                continue
            }
            val c = NewEpisodes.afterCheck(row.known(), count, row.lastModifiedEpochSec)
            dao.upsert(SeriesEpisodeCountEntity(id, row.seriesId, c.seenCount, c.latestCount, c.checkedLastModified))
            if (c.hasNew) withNew++
        }
        JbosLog.i(TAG, "Checked ${due.size} series for new episodes; $withNew have some")
        withNew
    }

    /** One check at a time: the nightly job and the after-sync hook can both start one. */
    private val newEpisodesCheck = Mutex()

    private fun SeriesToCheck.known(): EpisodeCount? =
        if (seenCount == null || latestCount == null) null else EpisodeCount(seenCount, latestCount, checkedLastModified)

    fun recentSeries(limit: Int = RECENT_LIMIT): Flow<List<Series>> = perAccount(emptyList()) { id ->
        combine(db.seriesDao().observeRecent(id, limit * RECENT_OVERFETCH), providerCategoriesOf(id, ContentType.SERIES), rules(id, ContentType.SERIES)) { rows, cats, r ->
            val visible = cats.filterNot { it.isVirtual }.mapTo(HashSet()) { it.id }
            val keys = storedKeys(rows.associate { it.seriesId to it.titleKey })
            rows.asSequence().filter { it.categoryId == null || it.categoryId in visible }.map { it.toDomain() }
                .filterNot { r.hideSeparators && SeparatorRows.isSeparator(it.name) }
                .toList()
                // One card per title, not per language or quality copy: the copy CopyPicker
                // would play (English first), not just the newest, whose words may be in Persian.
                .let { CopyPicker.onePerTitle(it, r, keyOf = keys) { item -> item.posterUrl != null } }
                .take(limit)
                // The newest rows may hold only some copies of a title (the English one can be older).
                .map { s -> bestCopy(s, keys(s), visible) { key -> db.seriesDao().findByTitleKey(id, key, COPY_LOOKUP_LIMIT).map { it.categoryId to it.toDomain() } }.let { all -> CopyPicker.best(all, r) { it.posterUrl != null } } }
                .map { it.renamed(r) }
        }.flowOn(Dispatchers.Default)
    }

    fun recentSearches(): Flow<List<String>> = perLibrary(emptyList()) { _, lib -> settings.recentSearches(lib) }

    suspend fun addRecentSearch(query: String) = settings.addRecentSearch(libraryId(), query)

    suspend fun clearRecentSearches() = settings.clearRecentSearches(libraryId())

    // Sport included: search finds replays too.
    private suspend fun visibleCategoryIds(type: ContentType): Set<String> =
        shownCategoriesOf(accounts.currentCredentials().accountId, type).first().filterNot { it.isVirtual }.mapTo(HashSet()) { it.id }

    /** True once at least one live channel or movie is cached for the current account. */
    fun hasCatalog(): Flow<Boolean> = perAccount(false) { id ->
        db.liveStreamDao().observeCount(id).flatMapLatest { live ->
            if (live > 0) flowOf(true) else db.vodStreamDao().observeCount(id).map { it > 0 }
        }
    }

    /** Channels in a category in display order: used by the player for channel up/down. */
    suspend fun channelsInCategory(categoryId: String): List<Channel> {
        val id = accounts.currentCredentials().accountId
        val r = rules(id, ContentType.LIVE).first()
        val listId = Category.channelListOf(categoryId)
        if (Genre.isGenreId(categoryId)) return channels(categoryId).first()
        return if (categoryId == Category.FAVORITES_ID || listId != null) {
            val lib = libraryId()
            val rows = if (listId != null) db.channelListDao().getChannels(id, lib, listId) else db.favoriteDao().getChannels(id, lib)
            withContext(Dispatchers.Default) { rows.map { it.toDomain().renamed(r) } }
        } else {
            val rows = db.liveStreamDao().getByCategory(id, categoryId)
            withContext(Dispatchers.Default) { applyItemRules(rows.map { it.toDomain() }, r).map { it.renamed(r) } }
        }
    }

    suspend fun channel(streamId: Long): Channel? {
        val id = accounts.currentCredentials().accountId
        return db.liveStreamDao().get(id, streamId)?.toDomain()?.renamed(rules(id, ContentType.LIVE).first())
    }

    /** TMDB's id for a film, when the genre lookup matched it surely (TODO 26). */
    suspend fun tmdbId(streamId: Long): Long? =
        db.movieGenreDao().tmdbId(accounts.currentCredentials().accountId, streamId)

    /** The show's TMDB id, when it has been matched there. */
    suspend fun seriesTmdbId(seriesId: Long): Long? =
        db.seriesTmdbDao().tmdbId(accounts.currentCredentials().accountId, seriesId)

    /** The films (every copy) surely matched to TMDB's [tmdbId], in categories the user shows. */
    suspend fun moviesWithTmdbId(tmdbId: Long): List<Movie> {
        val visible = visibleCategoryIds(ContentType.MOVIE)
        return db.movieGenreDao().streamsWithTmdbId(accounts.currentCredentials().accountId, tmdbId)
            .mapNotNull { movie(it) }.filter { it.categoryId == null || it.categoryId in visible }
    }

    suspend fun movie(streamId: Long): Movie? {
        val id = accounts.currentCredentials().accountId
        return db.vodStreamDao().get(id, streamId)?.toDomain()?.renamed(rules(id, ContentType.MOVIE).first())
    }

    /**
     * Every copy of [streamId]'s title (per language, country or quality) in the categories the
     * user shows, itself included. A movie with no other copies gives a list of one.
     */
    suspend fun movieVersions(streamId: Long): List<MovieVersion> {
        val id = accounts.currentCredentials().accountId
        val self = db.vodStreamDao().get(id, streamId) ?: return emptyList()
        val key = TitleDedupe.key(self.name)
        val visibleCats = providerCategories(ContentType.MOVIE).first().filterNot { it.isVirtual }
        val cats = visibleCats.associateBy { it.id }
        val catOrder = visibleCats.withIndex().associate { (i, c) -> c.id to i }
        val r = rules(id, ContentType.MOVIE).first()
        // By the stored key when the row has one (and it is still what the key would be), else by name.
        val candidates = if (self.titleKey == key) db.vodStreamDao().findByTitleKey(id, key, VERSION_CANDIDATES)
        else db.vodStreamDao().findByNormalizedName(id, "%$key%", VERSION_CANDIDATES)
        val copies = candidates
            .filter { it.streamId == streamId || (TitleDedupe.key(it.name) == key && (it.categoryId == null || it.categoryId in cats)) }
            // Only copies in languages the user shows (TODO 48).
            .filter { it.streamId == streamId || !CopyPicker.isLanguageHidden(it.name, r) }
            .let { if (it.none { c -> c.streamId == streamId }) listOf(self) + it else it }
            // In the order the user sees the categories, then the provider's order within each.
            .sortedWith(compareBy<VodStreamEntity>({ catOrder[it.categoryId] ?: Int.MAX_VALUE }, { it.sortIndex }))
        return copies.map { row ->
            MovieVersion(
                movie = row.toDomain().renamed(r),
                label = TitleDedupe.versionLabel(row.name) ?: "Standard",
                categoryName = row.categoryId?.let { cats[it]?.name },
            )
        }
    }

    /**
     * Every copy of the show [seriesId] in the categories and languages the user shows, itself
     * included: the series page offers them as "Other versions".
     */
    suspend fun seriesVersions(seriesId: Long): List<SeriesVersion> {
        val id = accounts.currentCredentials().accountId
        val self = db.seriesDao().get(id, seriesId) ?: return emptyList()
        val key = TitleDedupe.key(self.name)
        val visibleCats = providerCategories(ContentType.SERIES).first().filterNot { it.isVirtual }
        val cats = visibleCats.associateBy { it.id }
        val catOrder = visibleCats.withIndex().associate { (i, c) -> c.id to i }
        val r = rules(id, ContentType.SERIES).first()
        val candidates = if (self.titleKey == key) db.seriesDao().findByTitleKey(id, key, VERSION_CANDIDATES)
        else db.seriesDao().findByNormalizedName(id, "%$key%", VERSION_CANDIDATES)
        val copies = candidates
            .filter { it.seriesId == seriesId || (TitleDedupe.key(it.name) == key && (it.categoryId == null || it.categoryId in cats)) }
            .filter { it.seriesId == seriesId || !CopyPicker.isLanguageHidden(it.name, r) }
            .let { if (it.none { c -> c.seriesId == seriesId }) listOf(self) + it else it }
            .sortedWith(compareBy({ catOrder[it.categoryId] ?: Int.MAX_VALUE }, { it.sortIndex }))
        return copies.map { row ->
            SeriesVersion(
                series = row.toDomain().renamed(r),
                label = TitleDedupe.versionLabel(row.name) ?: "Standard",
                categoryName = row.categoryId?.let { cats[it]?.name },
            )
        }
    }

    /**
     * Keys the films and shows saved before titles had keys (database version 13), a batch at a
     * time with a pause between, so the screens being browsed keep the database. Does nothing
     * once every row has its key; a sync keys the rows it writes.
     */
    suspend fun keyTitles() {
        val id = accounts.currentCredentials().accountId
        val started = System.nanoTime()
        var keyed = 0
        suspend fun keyAll(next: suspend () -> List<IdAndName>, save: suspend (Long, String) -> Unit) {
            while (true) {
                val batch = next().ifEmpty { return }
                val keys = withContext(dev.jbos.data.Background.dispatcher) { batch.map { it.id to TitleDedupe.key(it.name) } }
                db.withTransaction { keys.forEach { (rowId, key) -> save(rowId, key) } }
                keyed += batch.size
                delay(KEY_PAUSE_MS)
            }
        }
        keyAll({ db.vodStreamDao().unkeyed(id, KEY_BATCH) }) { rowId, key -> db.vodStreamDao().setTitleKey(id, rowId, key) }
        keyAll({ db.seriesDao().unkeyed(id, KEY_BATCH) }) { rowId, key -> db.seriesDao().setTitleKey(id, rowId, key) }
        if (keyed > 0) JbosLog.i(TAG, "Keyed $keyed titles in ${JbosLog.msSince(started)} ms")
    }

    /** The user picked [picked] among [versions]: the Movies grid shows that copy for the title from now on. */
    suspend fun pickMovieVersion(picked: Long, versions: List<MovieVersion>) =
        settings.pickMovieVersion(accounts.currentCredentials().accountId, picked, versions.map { it.movie.id }.filter { it != picked })

    /** Fetches get_vod_info on demand and merges it with what the catalog already knows. */
    suspend fun movieDetails(streamId: Long): MovieDetails {
        val cached = movie(streamId)
        val info = accounts.client().vodInfo(streamId)
        val r = rules(accounts.currentCredentials().accountId, ContentType.MOVIE).first()
        val movie = cached ?: Movie(
            id = streamId,
            name = clean(info.name ?: "Movie $streamId", r),
            posterUrl = info.posterUrl,
            categoryId = info.categoryId,
            rating = info.rating,
            addedEpochSec = null,
            year = TitleNormalizer.extractYear(info.releaseDate ?: ""),
            containerExtension = info.containerExtension,
            providerOrder = 0,
        )
        return MovieDetails(
            movie = movie,
            title = info.name?.let { clean(it, r) } ?: movie.name,
            posterUrl = info.posterUrl ?: movie.posterUrl,
            backdropUrl = info.backdropUrls.firstOrNull(),
            plot = info.plot,
            genre = info.genre,
            cast = info.cast,
            director = info.director,
            releaseDate = info.releaseDate,
            year = movie.year ?: TitleNormalizer.extractYear(info.releaseDate ?: ""),
            durationSecs = info.durationSecs,
            rating = info.rating ?: movie.rating,
            containerExtension = info.containerExtension ?: movie.containerExtension,
        )
    }

    suspend fun liveStreamUrl(streamId: Long): String =
        accounts.client().urls.live(streamId, settings.liveFormat.first())

    /**
     * A past programme on a catch-up channel, from [startMs] for [durationMs] (TODO 1). The
     * provider reads the start in its own time zone (checked on the owner's: Europe/Amsterdam).
     */
    suspend fun catchupUrl(streamId: Long, startMs: Long, durationMs: Long): String =
        accounts.client().urls.timeshift(streamId, startMs, durationMs, accounts.serverZone())

    suspend fun movieStreamUrl(streamId: Long, containerExtension: String?): String {
        val ext = containerExtension ?: db.vodStreamDao().get(accounts.currentCredentials().accountId, streamId)?.containerExtension
        return accounts.client().urls.movie(streamId, ext)
    }

    // ---- The user's catalog rules ----

    fun stripPrefixes(): Flow<Boolean> = perAccount(false) { settings.stripPrefixes(it) }

    fun catalogRules(type: ContentType): Flow<CatalogRules> = perAccount(CatalogRules.Default) { rules(it, type) }

    /** Whether the lists show the provider's categories rather than JBOS's genres. */
    fun useProviderCategories(): Flow<Boolean> = perAccount(false) { settings.providerCategories(it) }

    suspend fun setUseProviderCategories(on: Boolean) = settings.setProviderCategories(accounts.currentCredentials().accountId, on)

    fun hideDeadChannels(): Flow<Boolean> = perAccount(false) { settings.hideDeadChannels(it) }

    suspend fun setHideDeadChannels(hide: Boolean) = settings.setHideDeadChannels(accounts.currentCredentials().accountId, hide)

    /** Sorts every category of [type] (Movies or TV Shows) by [order]. */
    suspend fun setSortOrder(type: ContentType, order: SortOrder) =
        settings.setSortOrder(accounts.currentCredentials().accountId, type, order)

    suspend fun setStripPrefixes(enabled: Boolean) =
        settings.setStripPrefixes(accounts.currentCredentials().accountId, enabled)

    /** Movies: whether films already watched are left out of the grids. */
    fun hideWatchedFilms(): Flow<Boolean> = perAccount(false) { settings.hideWatchedFilms(it) }

    suspend fun setHideWatchedFilms(hide: Boolean) =
        settings.setHideWatchedFilms(accounts.currentCredentials().accountId, hide)

    suspend fun setCategoryHidden(type: ContentType, categoryId: String, hidden: Boolean) =
        setCategoriesHidden(type, listOf(categoryId), hidden)

    suspend fun setCategoriesHidden(type: ContentType, categoryIds: Collection<String>, hidden: Boolean) =
        settings.setCategoriesHidden(accounts.currentCredentials().accountId, type, categoryIds, hidden)

    /** Hides a shown group or shows a hidden one (see [CatalogRules.withGroupToggled]). */
    suspend fun toggleGroup(type: ContentType, group: String) =
        settings.updateGroups(accounts.currentCredentials().accountId, type) { it.withGroupToggled(group) }

    /** Hides [group], or shows it again; nothing changes if it already is. */
    suspend fun setGroupHidden(type: ContentType, group: String, hidden: Boolean) =
        settings.updateGroups(accounts.currentCredentials().accountId, type) { if (it.isGroupHidden(group) == hidden) it else it.withGroupToggled(group) }

    /** Shows only [group] among countries; themes and untagged categories stay. */
    suspend fun showOnlyGroup(type: ContentType, group: String) =
        settings.updateGroups(accounts.currentCredentials().accountId, type) { it.showingOnly(group) }

    fun hiddenFormats(): Flow<Set<CategoryFormat>> = perAccount(emptySet()) { settings.hiddenFormats(it) }

    suspend fun setFormatHidden(format: CategoryFormat, hidden: Boolean) =
        settings.setFormatHidden(accounts.currentCredentials().accountId, format, hidden)

    fun hideSeparators(): Flow<Boolean> = perAccount(true) { settings.hideSeparators(it) }

    suspend fun setHideSeparators(hide: Boolean) =
        settings.setHideSeparators(accounts.currentCredentials().accountId, hide)

    /** Moves a category to the top of its list (after earlier pins), or back to its usual place. */
    suspend fun setPinned(type: ContentType, categoryId: String, pinned: Boolean) =
        settings.setPinned(accounts.currentCredentials().accountId, type, categoryId, pinned)

    suspend fun showAllCategories(type: ContentType) =
        settings.showAllCategories(accounts.currentCredentials().accountId, type)

    // ---- Helpers ----

    /**
     * Title keys stored at sync ([TitleDedupe.key] of each row's name), by id, for
     * [CopyPicker.onePerTitle]; rows synced before keys were stored work theirs out.
     */
    private fun storedKeys(byId: Map<Long, String>): (dev.jbos.domain.CatalogItem) -> String =
        { item -> byId[item.id]?.takeIf { it.isNotEmpty() } ?: TitleDedupe.key(item.name) }

    /**
     * [item] and every other copy of its title ([key]) in a visible category, for CopyPicker to
     * choose from. [copiesOf] gives each copy with its category.
     */
    private suspend inline fun <T : dev.jbos.domain.CatalogItem> bestCopy(
        item: T,
        key: String,
        visible: Set<String>,
        copiesOf: (String) -> List<Pair<String?, T>>,
    ): List<T> {
        if (key.isBlank()) return listOf(item)
        val others = copiesOf(key).filter { (cat, copy) -> copy.id != item.id && (cat == null || cat in visible) }.map { it.second }
        return listOf(item) + others
    }

    private fun clean(name: String, rules: CatalogRules): String =
        if (rules.renameRules.isEmpty()) name else NameCleaner.clean(name, rules.renameRules)

    private fun Channel.renamed(rules: CatalogRules) = if (rules.renameRules.isEmpty()) this else copy(name = clean(name, rules))
    private fun Movie.renamed(rules: CatalogRules) = if (rules.renameRules.isEmpty()) this else copy(name = clean(name, rules))
    private fun Series.renamed(rules: CatalogRules) = if (rules.renameRules.isEmpty()) this else copy(name = clean(name, rules))

    /**
     * Turns database rows into the cleaned-up list the UI shows: converts each row, then applies
     * the catalog rules. Re-runs whenever the table or the rules change.
     *
     * Runs on [Dispatchers.Default], not on the collector's thread. ViewModels collect on the main
     * thread, and converting a large list there froze the UI: on a Fire TV Stick, loading 929
     * live categories took 177 ms right after a sync, before the code was JIT-compiled.
     */
    // ---------- Genres (TODO 43) ----------

    /** Which titles or channels are in each genre, from the categories the user shows. */
    private class GenreIndex(
        /** Movies: the provider categories whose names say the genre. */
        val categoryIds: Map<Genre, List<String>> = emptyMap(),
        /** TV Shows and Live: the items in each genre, in list order. */
        val itemIds: Map<Genre, List<Long>> = emptyMap(),
        /** Live channels in no genre. */
        val other: List<Long> = emptyList(),
    ) {
        fun has(g: Genre) = categoryIds[g].orEmpty().isNotEmpty() || itemIds[g].orEmpty().isNotEmpty()
    }

    private val genreIndexes = HashMap<String, Pair<List<String>, GenreIndex>>()
    private val genreIndexLock = Mutex()

    private fun genreIndex(id: String, type: ContentType): Flow<GenreIndex> =
        providerCategoriesOf(id, type).distinctUntilChanged().mapLatest { cats -> genreIndexFor(id, type, cats) }.flowOn(Dispatchers.Default)

    /** Built once per account, type and set of shown categories; rebuilt when those change (a sync, a hide). */
    private suspend fun genreIndexFor(id: String, type: ContentType, cats: List<Category>): GenreIndex = genreIndexLock.withLock {
        val key = cats.map { it.id + "=" + it.rawName }
        genreIndexes["$id:$type"]?.takeIf { it.first == key }?.let { return it.second }
        val start = System.nanoTime()
        val catGenres = cats.associate { it.id to Genre.of(type, it.rawName) }
        val index = when (type) {
            ContentType.MOVIE -> GenreIndex(
                categoryIds = Genre.forType(type).associateWith { g -> cats.filter { g in catGenres.getValue(it.id) }.map { it.id } },
            )
            ContentType.SERIES -> {
                val byGenreString = HashMap<String?, Set<Genre>>()
                val members = HashMap<Genre, MutableList<Long>>()
                // Only the categories the user shows; most recently updated first.
                val rows = cats.map { it.id }.chunked(SQL_CHUNK).flatMap { db.seriesDao().genreRows(id, it) }
                    .sortedByDescending { it.lastModifiedEpochSec ?: 0L }
                rows.forEach { row ->
                    val fromCat = catGenres[row.categoryId] ?: return@forEach // a category the user hides
                    val fromGenre = byGenreString.getOrPut(row.genre) { Genre.named(type, row.genre).toSet() }
                    (fromCat + fromGenre).forEach { members.getOrPut(it) { mutableListOf() }.add(row.seriesId) }
                }
                GenreIndex(itemIds = members)
            }
            ContentType.LIVE -> {
                val members = HashMap<Genre, MutableList<Pair<Long, Int?>>>()
                val other = mutableListOf<Pair<Long, Int?>>()
                // Only the categories the user shows, in the order they are listed.
                cats.map { it.id }.chunked(SQL_CHUNK).flatMap { db.liveStreamDao().nameRows(id, it) }.forEach { row ->
                    val fromCat = catGenres[row.categoryId] ?: return@forEach
                    // The channel's name decides when it names a genre, else its category.
                    val genres = Genre.named(type, row.name).ifEmpty { fromCat.toList() }
                    if (genres.isEmpty()) other += row.streamId to row.num
                    genres.forEach { members.getOrPut(it) { mutableListOf() }.add(row.streamId to row.num) }
                }
                // By channel number, like a Sky guide; unnumbered channels keep the provider's order after them.
                fun ordered(list: List<Pair<Long, Int?>>) = list.withIndex()
                    .sortedWith(compareBy({ it.value.second ?: Int.MAX_VALUE }, { it.index })).map { it.value.first }
                GenreIndex(itemIds = members.mapValues { ordered(it.value) }, other = ordered(other))
            }
        }
        JbosLog.i(TAG, "Built ${type.name.lowercase()} genres from ${cats.size} categories in ${JbosLog.msSince(start)} ms")
        genreIndexes["$id:$type"] = key to index
        index
    }

    /** Builds the genre lists ahead of time (when genres are on), so the sections open quickly. */
    suspend fun warmGenres() {
        val id = accounts.currentCredentials().accountId
        if (settings.providerCategories(id).first()) return
        listOf(ContentType.LIVE, ContentType.SERIES, ContentType.MOVIE).forEach { type ->
            withContext(dev.jbos.data.Background.dispatcher) {
                val cats = providerCategoriesOf(id, type).first()
                genreIndexFor(id, type, cats)
                if (type == ContentType.MOVIE) filmGenreIndex(id, cats)
            }
        }
    }

    // ---- The film genre index ----
    //
    // Which films are in each genre: by their TMDB genres when they have them, else by their
    // category's name (and Music and Stage by category too). Asking SQLite per genre walked the
    // whole catalog (190,000 films on the owner's provider), seconds on a Fire TV Stick for each
    // genre opened. Instead one pass over the catalog keeps each genre's newest and most popular
    // GENRE_LIMIT ids, and opening a genre loads those films by id.

    private class FilmGenreIndex(
        val key: List<String>,
        /** [filmTablesVersion] when the scan started. */
        val version: Long,
        val builtAtMs: Long,
        val tookMs: Long,
        val newest: Map<Genre, LongArray>,
        val popular: Map<Genre, LongArray>,
    )

    /** Changes whenever films or their TMDB genres do (a sync, a lookup, the popularity refresh). */
    private val filmTablesVersion = java.util.concurrent.atomic.AtomicLong()

    init {
        db.invalidationTracker.addObserver(object : androidx.room.InvalidationTracker.Observer(arrayOf("vod_streams", "movie_genres")) {
            override fun onInvalidated(tables: Set<String>) {
                filmTablesVersion.incrementAndGet()
            }
        })
    }

    private val filmIndexes = HashMap<String, FilmGenreIndex>()
    private val filmIndexLock = Mutex()
    private val filmIndexScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + dev.jbos.data.Background.dispatcher)
    @Volatile private var filmRebuild: kotlinx.coroutines.Job? = null
    /** Counts finished background rebuilds, so open genre lists load again from the new index. */
    private val filmIndexBuilds = kotlinx.coroutines.flow.MutableStateFlow(0)

    /**
     * The index for [cats], built now if there is none. If films or genres changed since it was
     * built: rebuilt now when that is quick (it took under [FILM_INDEX_INLINE_MS] last time),
     * otherwise this one is used while a new one builds in the background (at most once per
     * [FILM_INDEX_REFRESH_MS], so a burst of TMDB lookups can't keep the CPU busy).
     */
    private suspend fun filmGenreIndex(id: String, cats: List<Category>): FilmGenreIndex {
        val key = cats.map { it.id + "=" + it.rawName }
        val have = (filmIndexLock.withLock { filmIndexes[id] } ?: loadSavedFilmIndex(id))?.takeIf { it.key == key }
            ?: return buildFilmGenreIndex(id, cats, key)
        if (have.version == filmTablesVersion.get()) return have
        if (have.tookMs < FILM_INDEX_INLINE_MS) return buildFilmGenreIndex(id, cats, key)
        if (filmRebuild?.isActive != true && System.currentTimeMillis() - have.builtAtMs >= FILM_INDEX_REFRESH_MS) {
            filmRebuild = filmIndexScope.launch {
                runCatching { buildFilmGenreIndex(id, cats, key) }
                filmIndexBuilds.value++
            }
        }
        return have
    }

    private suspend fun buildFilmGenreIndex(id: String, cats: List<Category>, key: List<String>): FilmGenreIndex = filmIndexLock.withLock {
        // Someone may have built it while this waited for the lock.
        filmIndexes[id]?.takeIf { it.key == key && it.version == filmTablesVersion.get() }?.let { return it }
        val version = filmTablesVersion.get() // before the scan: a change during it leaves the index stale
        val start = System.nanoTime()
        // To keep it between launches: what the films looked like as the scan began.
        val signatureBefore = if (cacheDir == null) null else runCatching { db.movieGenreDao().genreScanSignature(id) }.getOrNull()
        val visible = cats.mapTo(HashSet()) { it.id }
        // Each category's genres by name (only those that have any).
        val categoryGenres = HashMap<String, MutableSet<Genre>>()
        genreIndexFor(id, ContentType.MOVIE, cats).categoryIds.forEach { (g, ids) -> ids.forEach { categoryGenres.getOrPut(it) { HashSet() }.add(g) } }
        val decoded = HashMap<String, Set<Genre>>()
        val newest = HashMap<Genre, TopFilms>()
        val popular = HashMap<Genre, TopFilms>()
        fun add(g: Genre, row: dev.jbos.data.db.FilmGenreRow) {
            newest.getOrPut(g) { TopFilms(GENRE_LIMIT, byPopularity = false) }.offer(row)
            popular.getOrPut(g) { TopFilms(GENRE_LIMIT, byPopularity = true) }.offer(row)
        }
        var after = Long.MIN_VALUE
        while (true) {
            val page = db.movieGenreDao().genreScan(id, after, FILM_SCAN_PAGE)
            for (row in page) {
                val cat = row.categoryId
                if (cat != null && cat !in visible) continue // a category the user hides
                val byCategory = cat?.let { categoryGenres[it] }.orEmpty()
                val own = row.genres?.takeIf { it.isNotEmpty() }?.let { s -> decoded.getOrPut(s) { Genre.decode(s) } }
                if (own == null) {
                    byCategory.forEach { add(it, row) }
                } else {
                    // A film's own genres (TMDB) decide when it has them; Music and Stage go by category too.
                    own.forEach { add(it, row) }
                    byCategory.forEach { if (it.byCategory && it !in own) add(it, row) }
                }
            }
            if (page.size < FILM_SCAN_PAGE) break
            after = page.last().streamId
        }
        val tookMs = JbosLog.msSince(start)
        JbosLog.i(TAG, "Built the film genre index in $tookMs ms")
        FilmGenreIndex(
            key = key,
            version = version,
            builtAtMs = System.currentTimeMillis(),
            tookMs = tookMs,
            newest = newest.mapValues { it.value.ids() },
            popular = popular.mapValues { it.value.ids() },
        ).also {
            filmIndexes[id] = it
            if (signatureBefore != null && tookMs >= filmIndexKeepMs) filmIndexScope.launch { saveFilmIndex(id, it, signatureBefore) }
        }
    }

    // Kept between launches: building it reads every film (seconds on a Stick), at each launch.
    // A fingerprint of the films says whether the saved one still fits; if not, it is used while
    // a new one builds, as when films change while the app runs.

    private fun filmIndexFile(id: String): java.io.File? = cacheDir?.let { dir ->
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        java.io.File(dir, "film-genres-$hash.bin")
    }

    /** Saves [index] if the films are still as they were when its scan began ([signature]). */
    private suspend fun saveFilmIndex(id: String, index: FilmGenreIndex, signature: String) {
        val file = filmIndexFile(id) ?: return
        runCatching {
            if (db.movieGenreDao().genreScanSignature(id) != signature) return // changed during the scan
            val tmp = java.io.File(file.path + ".tmp")
            java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(tmp), 64 * 1024)).use { out ->
                out.writeInt(FILM_INDEX_FORMAT)
                out.writeUTF(signature)
                out.writeInt(index.key.size)
                index.key.forEach(out::writeUTF)
                out.writeLong(index.builtAtMs)
                out.writeLong(index.tookMs)
                for (lists in listOf(index.newest, index.popular)) {
                    out.writeInt(lists.size)
                    lists.forEach { (genre, ids) ->
                        out.writeUTF(genre.name)
                        out.writeInt(ids.size)
                        ids.forEach(out::writeLong)
                    }
                }
            }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { JbosLog.w(TAG, "Couldn't keep the film genre index: ${it.javaClass.simpleName}") }
    }

    /** The index saved by an earlier launch: current if the films haven't changed since, else stale. */
    private suspend fun loadSavedFilmIndex(id: String): FilmGenreIndex? {
        val file = filmIndexFile(id)?.takeIf { it.exists() } ?: return null
        return filmIndexLock.withLock {
            filmIndexes[id]?.let { return@withLock it }
            val version = filmTablesVersion.get()
            val start = System.nanoTime()
            runCatching {
                java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(file), 64 * 1024)).use { input ->
                    if (input.readInt() != FILM_INDEX_FORMAT) return@runCatching null
                    val signature = input.readUTF()
                    val key = List(input.readInt()) { input.readUTF() }
                    val builtAtMs = input.readLong()
                    val tookMs = input.readLong()
                    val genres = Genre.entries.associateBy { it.name }
                    fun lists(): Map<Genre, LongArray> = buildMap {
                        repeat(input.readInt()) {
                            val genre = genres[input.readUTF()]
                            val ids = LongArray(input.readInt()) { input.readLong() }
                            if (genre != null) put(genre, ids)
                        }
                    }
                    val newest = lists()
                    val popular = lists()
                    val current = db.movieGenreDao().genreScanSignature(id) == signature
                    JbosLog.i(TAG, "Loaded the film genre index in ${JbosLog.msSince(start)} ms" + if (current) "" else " (out of date: rebuilding)")
                    // Stale (a version that never matches) when the films have changed since.
                    FilmGenreIndex(key, if (current) version else -1L, builtAtMs, tookMs, newest, popular)
                }
            }.onFailure { JbosLog.w(TAG, "Couldn't read the kept film genre index: ${it.javaClass.simpleName}") }
                .getOrNull()?.also { filmIndexes[id] = it }
        }
    }

    /**
     * The best [limit] films offered, kept in a heap with the weakest on top: newest first, or most
     * popular first (films TMDB has no popularity for after, newest first).
     */
    private class TopFilms(private val limit: Int, byPopularity: Boolean) {
        private class Entry(val id: Long, val added: Long, val popularity: Double?)

        private val better: Comparator<Entry> = if (byPopularity) {
            compareBy<Entry> { it.popularity == null }.thenByDescending { it.popularity ?: 0.0 }.thenByDescending { it.added }
        } else {
            compareByDescending { it.added }
        }
        private val heap = java.util.PriorityQueue(limit + 1, better.reversed())

        fun offer(row: dev.jbos.data.db.FilmGenreRow) {
            val e = Entry(row.streamId, row.addedEpochSec ?: 0L, row.popularity)
            if (heap.size < limit) heap.add(e)
            else if (better.compare(e, heap.peek()) < 0) { heap.poll(); heap.add(e) }
        }

        fun ids(): LongArray = heap.sortedWith(better).map { it.id }.toLongArray()
    }

    /** The genre categories with something in them: "Recently added" first (Movies, TV Shows), "Other channels" last (Live). */
    private fun genreCategories(id: String, type: ContentType): Flow<List<Category>> {
        // Films also count the genres TMDB found (TODO 43).
        val fromFilms = if (type == ContentType.MOVIE) {
            db.movieGenreDao().observeGenreSets(id).map { sets -> sets.flatMapTo(HashSet<Genre>()) { Genre.decode(it) } as Set<Genre> }.distinctUntilChanged()
        } else {
            flowOf(emptySet<Genre>())
        }
        return combine(genreIndex(id, type), fromFilms) { index, filmGenres -> genreCategoryList(type, index, filmGenres) }
    }

    private fun genreCategoryList(type: ContentType, index: GenreIndex, filmGenres: Set<Genre>): List<Category> =
        buildList {
            if (type != ContentType.LIVE) add(Category(Genre.recentId(type), type, "Recently added"))
            Genre.forType(type).forEach { g -> if (index.has(g) || g in filmGenres) add(Category(g.categoryId(type), type, g.label)) }
            if (type == ContentType.LIVE && index.other.isNotEmpty()) add(Category(Genre.otherId(), type, "Other channels"))
        }

    private fun genreMovies(id: String, categoryId: String): Flow<List<Movie>> =
        combine(
            providerCategoriesOf(id, ContentType.MOVIE),
            rules(id, ContentType.MOVIE),
            settings.movieVersionPicks(id),
            filmIndexBuilds, // a background rebuild of the film index shows here when it finishes
        ) { cats, r, picks, _ -> Triple(cats, r, picks) }
            .mapLatest { (cats, r, picks) ->
                val start = System.nanoTime()
                var tIndex = 0L
                val recent = Genre.isRecent(categoryId)
                val rows = if (recent) {
                    val visible = cats.mapTo(HashSet()) { it.id }
                    db.vodStreamDao().observeRecent(id, GENRE_LIMIT * 2).first().filter { it.categoryId == null || it.categoryId in visible }
                } else {
                    val genre = Genre.fromCategoryId(categoryId)?.second
                    if (genre == null) {
                        emptyList()
                    } else {
                        // The genre's films, worked out ahead of time (filmGenreIndex): a lookup by id.
                        // Most popular first when sorting by it, so the cap keeps the popular ones.
                        val index = filmGenreIndex(id, cats)
                        tIndex = JbosLog.msSince(start)
                        val ids = (if (r.sortOrder == SortOrder.POPULAR) index.popular[genre] else index.newest[genre]) ?: LongArray(0)
                        val order = HashMap<Long, Int>(ids.size * 2).apply { ids.forEachIndexed { i, s -> put(s, i) } }
                        ids.toList().chunked(SQL_CHUNK).flatMap { db.vodStreamDao().getByIds(id, it) }.sortedBy { order[it.streamId] }
                    }
                }
                val tRows = JbosLog.msSince(start)
                val items = rows.map { it.toDomain() }.filterNot { r.hideSeparators && SeparatorRows.isSeparator(it.name) }
                val sorted = if (recent) items else Sorting.sort(items, r.sortOrder, popularityFor(id, ContentType.MOVIE, r))
                val tSort = JbosLog.msSince(start)
                val picked = CopyPicker.onePerTitle(sorted, r, picks, storedKeys(rows.associate { it.streamId to it.titleKey })) { it.posterUrl != null }
                val tPick = JbosLog.msSince(start)
                picked.map { it.renamed(r) }
                    .also { JbosLog.i(TAG, "Loaded ${it.size} genre movies in ${JbosLog.msSince(start)} ms (index $tIndex, rows $tRows, sort $tSort, pick $tPick, renames ${r.renameRules.size})") }
            }.flowOn(Dispatchers.Default)

    private fun genreSeries(id: String, categoryId: String): Flow<List<Series>> =
        combine(providerCategoriesOf(id, ContentType.SERIES), rules(id, ContentType.SERIES)) { cats, r -> cats to r }
            .mapLatest { (cats, r) ->
                val start = System.nanoTime()
                val recent = Genre.isRecent(categoryId)
                val rows = if (recent) {
                    val visible = cats.mapTo(HashSet()) { it.id }
                    db.seriesDao().observeRecent(id, GENRE_LIMIT * 2).first().filter { it.categoryId == null || it.categoryId in visible }
                } else {
                    val genre = Genre.fromCategoryId(categoryId)?.second
                    val all = genre?.let { genreIndexFor(id, ContentType.SERIES, cats).itemIds[it] }.orEmpty()
                    // Most popular first when sorting by it, so the cap keeps the popular ones.
                    val pop = popularityFor(id, ContentType.SERIES, r)
                    val ids = (if (pop.isEmpty()) all else all.sortedByDescending { pop[it] ?: -1.0 }).take(GENRE_LIMIT)
                    val order = ids.withIndex().associate { it.value to it.index }
                    ids.chunked(SQL_CHUNK).flatMap { db.seriesDao().getByIds(id, it) }.sortedBy { order[it.seriesId] }
                }
                val items = rows.map { it.toDomain() }.filterNot { r.hideSeparators && SeparatorRows.isSeparator(it.name) }
                val sorted = if (recent) items else Sorting.sort(items, r.sortOrder, popularityFor(id, ContentType.SERIES, r))
                CopyPicker.onePerTitle(sorted, r, keyOf = storedKeys(rows.associate { it.seriesId to it.titleKey })) { it.posterUrl != null }.map { it.renamed(r) }
                    .also { JbosLog.i(TAG, "Loaded ${it.size} genre series in ${JbosLog.msSince(start)} ms") }
            }.flowOn(Dispatchers.Default)

    private fun genreChannels(id: String, categoryId: String): Flow<List<Channel>> =
        combine(providerCategoriesOf(id, ContentType.LIVE), rules(id, ContentType.LIVE)) { cats, r -> cats to r }
            .mapLatest { (cats, r) ->
                val start = System.nanoTime()
                val index = genreIndexFor(id, ContentType.LIVE, cats)
                val ids = if (categoryId == Genre.otherId()) index.other else Genre.fromCategoryId(categoryId)?.second?.let { index.itemIds[it] }.orEmpty()
                val order = ids.withIndex().associate { it.value to it.index }
                val channels = ids.chunked(SQL_CHUNK).flatMap { db.liveStreamDao().getByIds(id, it) }.sortedBy { order[it.streamId] }
                    .map { it.toDomain() }
                    .filterNot { r.hideSeparators && SeparatorRows.isSeparator(it.name) }
                (if (r.dedupeQualities) QualityDedupe.dedupe(channels, r.qualityPreference) else channels).map { it.renamed(r) }
                    .also { JbosLog.i(TAG, "Loaded ${it.size} genre channels in ${JbosLog.msSince(start)} ms") }
            }.flowOn(Dispatchers.Default)

    // ---------- Sport replays (TODO 50) ----------

    /** A sport replay, sorted into its sport, with its tidied name, when it was played (or added) and its two sides' team keys. */
    private class SportEntry(val movie: Movie, val sport: Sport, val sortKey: Long, val teamKeys: List<String>) {
        /** Its tidied name, normalized for search. */
        val searchText: String by lazy { TitleNormalizer.normalize(movie.name) }
    }

    /** Every replay, newest first, and every team: its name as most often spelled, and how many replays it has. */
    private class SportIndex(val entries: List<SportEntry>, val teams: Map<String, SportTeam>) {
        val byId: Map<Long, SportEntry> by lazy { entries.associateBy { it.movie.id } }
    }

    private var sportCache: Pair<Any, SportIndex>? = null
    private val sportLock = Mutex()

    /** Every sport replay in the categories the user shows, newest first; rebuilt when those or the films change. */
    private fun sportIndex(id: String): Flow<SportIndex> =
        combine(shownCategoriesOf(id, ContentType.MOVIE), db.vodStreamDao().observeCount(id)) { cats, count -> cats to count }
            .distinctUntilChanged()
            .mapLatest { (cats, count) ->
                val sportCats = cats.filter { !it.isVirtual && Sport.isSportCategory(it.rawName) }
                val key = Triple(id, sportCats.map { it.id + "=" + it.rawName }, count)
                sportLock.withLock {
                    sportCache?.takeIf { it.first == key }?.let { return@withLock it.second }
                    val start = System.nanoTime()
                    val names = sportCats.associate { it.id to it.rawName }
                    val rows = if (names.isEmpty()) emptyList() else db.vodStreamDao().newestInFew(id, names.keys.toList(), SPORT_LIMIT)
                    val r = rules(id, ContentType.MOVIE).first()
                    // Each category's sport once, not once per replay in it.
                    val categorySport = names.mapValues { Sport.ofCategory(it.value) }
                    // Names tidied before (this launch or an earlier one); tidying is most of the work.
                    val known = sportTitles(id)
                    val tidied = HashMap<String, TidiedName>(rows.size * 2)
                    var fresh = 0
                    // How often each team key is spelled each way, to name it as it's most often spelled.
                    val spellings = HashMap<String, HashMap<String, Int>>()
                    val entries = rows.map { row ->
                        val tidy = tidied[row.name] ?: (known[row.name] ?: TidiedName.of(row.name).also { fresh++ }).also { tidied[row.name] = it }
                        val sport = categorySport[row.categoryId] ?: Sport.of(null, row.name)
                        val keys = tidy.teams.mapIndexed { i, team ->
                            Sport.teamKeyOfPlain(sport, tidy.plainTeams[i]).also { k -> spellings.getOrPut(k) { HashMap() }.merge(team, 1, Int::plus) }
                        }
                        SportEntry(
                            movie = row.toDomain().copy(name = tidy.title),
                            sport = sport,
                            sortKey = tidy.epochDay?.let { it * 86_400 } ?: (row.addedEpochSec ?: 0L),
                            teamKeys = keys,
                        )
                    }.filterNot { r.hideSeparators && SeparatorRows.isSeparator(it.movie.name) }
                        .sortedByDescending { it.sortKey }
                    // Keep only the names still listed, and save them when any were new (or some went).
                    sportTitleCache = id to tidied
                    if (fresh > 0 || known.size != tidied.size) filmIndexScope.launch { saveSportTitles(id, tidied) }
                    val teams = spellings.mapValues { (k, names) ->
                        SportTeam(k, names.maxBy { it.value }.key, Sport.ofTeamKey(k)?.label.orEmpty(), names.values.sum())
                    }
                    SportIndex(entries, teams).also {
                        sportCache = key to it
                        JbosLog.i(TAG, "Sorted ${entries.size} sport replays (${teams.size} teams, $fresh names new) in ${JbosLog.msSince(start)} ms")
                    }
                }
            }.flowOn(Dispatchers.Default)

    /** A replay's name tidied ([Sport.tidy]), with its teams normalized for their keys. */
    private class TidiedName(val title: String, val epochDay: Long?, val teams: List<String>, val plainTeams: List<String>) {
        companion object {
            fun of(name: String): TidiedName = Sport.tidy(name).let { t -> TidiedName(t.title, t.epochDay, t.teams, t.teams.map(TitleNormalizer::normalize)) }
        }
    }

    // Tidied replay names, kept between launches: tidying thousands takes seconds on a Stick, and
    // the replays hardly change from one launch to the next.
    private var sportTitleCache: Pair<String, Map<String, TidiedName>>? = null

    private fun sportTitlesFile(id: String): java.io.File? = cacheDir?.let { dir ->
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        java.io.File(dir, "sport-titles-$hash.bin")
    }

    /** The names tidied before: this launch's, else the last launch's (when tidied the same way). */
    private fun sportTitles(id: String): Map<String, TidiedName> {
        sportTitleCache?.takeIf { it.first == id }?.let { return it.second }
        val file = sportTitlesFile(id)?.takeIf { it.exists() } ?: return emptyMap()
        return runCatching {
            java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(file), 64 * 1024)).use { input ->
                if (input.readInt() != SPORT_TITLES_FORMAT || input.readInt() != Sport.TIDY_VERSION) return@use emptyMap()
                val count = input.readInt()
                HashMap<String, TidiedName>(count * 2).apply {
                    repeat(count) {
                        val name = input.readUTF()
                        val title = input.readUTF()
                        val day = input.readLong().takeIf { it != Long.MIN_VALUE }
                        val teams = List(input.readInt()) { input.readUTF() }
                        val plain = List(teams.size) { input.readUTF() }
                        put(name, TidiedName(title, day, teams, plain))
                    }
                }
            }
        }.onFailure { JbosLog.w(TAG, "Couldn't read the kept sport names: ${it.javaClass.simpleName}") }.getOrDefault(emptyMap())
    }

    private fun saveSportTitles(id: String, titles: Map<String, TidiedName>) {
        val file = sportTitlesFile(id) ?: return
        runCatching {
            val tmp = java.io.File(file.path + ".tmp")
            java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(tmp), 64 * 1024)).use { out ->
                out.writeInt(SPORT_TITLES_FORMAT)
                out.writeInt(Sport.TIDY_VERSION)
                out.writeInt(titles.size)
                titles.forEach { (name, t) ->
                    out.writeUTF(name)
                    out.writeUTF(t.title)
                    out.writeLong(t.epochDay ?: Long.MIN_VALUE)
                    out.writeInt(t.teams.size)
                    t.teams.forEach(out::writeUTF)
                    t.plainTeams.forEach(out::writeUTF)
                }
            }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { JbosLog.w(TAG, "Couldn't keep the sport names: ${it.javaClass.simpleName}") }
    }

    /**
     * The Sport section's lists: My teams (and each of them, when there are two or more) once the
     * profile follows a team, then Latest, then each sport that has replays.
     */
    fun sportCategories(): Flow<List<Category>> = perLibrary(emptyList()) { id, lib ->
        combine(sportIndex(id), settings.sportTeams(lib)) { index, followed ->
            if (index.entries.isEmpty()) emptyList()
            else {
                val sports = index.entries.mapTo(HashSet()) { it.sport }
                val mine = followed.map { teamOf(index, it) }
                val teamLists = if (mine.size < 2) emptyList() else mine.labelled().map { (team, label) ->
                    Category(Sport.teamCategoryId(team.key), ContentType.MOVIE, label)
                }
                (if (mine.isEmpty()) emptyList() else listOf(Category(Sport.MY_TEAMS_ID, ContentType.MOVIE, "★ My teams"))) +
                    teamLists +
                    Category(Sport.LATEST_ID, ContentType.MOVIE, "Latest") +
                    Sport.entries.filter { it in sports }.map { Category(it.categoryId, ContentType.MOVIE, it.label) }
            }
        }.distinctUntilChanged()
    }

    private fun sportMovies(id: String, categoryId: String): Flow<List<Movie>> {
        if (categoryId == Sport.MY_TEAMS_ID) return perLibrary(emptyList()) { _, lib ->
            combine(sportIndex(id), settings.sportTeams(lib)) { index, followed ->
                val keys = followed.toHashSet()
                index.entries.asSequence().filter { e -> e.teamKeys.any { it in keys } }.take(GENRE_LIMIT).map { it.movie }.toList()
            }
        }
        Sport.teamKeyOf(categoryId)?.let { team ->
            return sportIndex(id).map { index -> index.entries.filter { team in it.teamKeys }.take(GENRE_LIMIT).map { it.movie } }
        }
        val sport = Sport.fromCategoryId(categoryId)
        return sportIndex(id).map { index ->
            (if (sport == null) index.entries else index.entries.filter { it.sport == sport }).take(GENRE_LIMIT).map { it.movie }
        }
    }

    /** [key]'s team, also when it has no replays now (named from its key). */
    private fun teamOf(index: SportIndex, key: String): SportTeam =
        index.teams[key] ?: SportTeam(key, key.substringAfter(':').split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }, Sport.ofTeamKey(key)?.label.orEmpty(), 0)

    /** The team keys the current profile follows in Sport, in the order picked. */
    fun followedSportTeams(): Flow<Set<String>> = perLibrary(emptySet()) { _, lib -> settings.sportTeams(lib).map { it.toSet() } }

    /** Follows the team [key] in Sport, or stops following it. */
    suspend fun setSportTeamFollowed(key: String, followed: Boolean) = settings.setSportTeam(libraryId(), key, followed)

    /** The two sides of the sport replay [streamId], when its name says (empty otherwise). */
    suspend fun sportTeamsOf(streamId: Long): List<SportTeam> {
        val index = sportIndex(accounts.currentCredentials().accountId).first()
        return index.byId[streamId]?.teamKeys.orEmpty().map { teamOf(index, it) }
    }

    /**
     * Sport search: the replays whose tidied names have every word of [query] (newest first), and
     * the teams whose names do (those with the most replays first).
     */
    suspend fun searchSport(query: String, limit: Int = SPORT_SEARCH_LIMIT): SportSearch {
        val words = TitleNormalizer.normalize(query).split(' ').filter { it.isNotBlank() }
        if (words.joinToString("").length < 2) return SportSearch(query, emptyList(), emptyList())
        val index = sportIndex(accounts.currentCredentials().accountId).first()
        return withContext(Dispatchers.Default) {
            fun matches(text: String) = words.all { w -> (" $text").contains(" $w") }
            SportSearch(
                query = query,
                games = index.entries.asSequence().filter { matches(it.searchText) }.take(limit).map { it.movie }.toList(),
                teams = index.teams.values.filter { matches(TitleNormalizer.normalize(it.name)) }
                    .sortedByDescending { it.games }.take(TEAM_SEARCH_LIMIT),
            )
        }
    }

    // ---------- TMDB: ids, popularity and what's trending (TODO 26) ----------

    /** TMDB's id for a show, when the lookup matched it surely. */
    suspend fun showTmdbId(seriesId: Long): Long? =
        db.seriesTmdbDao().tmdbId(accounts.currentCredentials().accountId, seriesId)

    /** The shows (every copy) surely matched to TMDB's [tmdbId], in categories the user shows. */
    suspend fun seriesWithTmdbId(tmdbId: Long): List<Series> {
        val visible = visibleCategoryIds(ContentType.SERIES)
        return db.seriesTmdbDao().seriesWithTmdbId(accounts.currentCredentials().accountId, tmdbId)
            .mapNotNull { seriesItem(it) }.filter { it.categoryId == null || it.categoryId in visible }
    }

    private val popularityCache = HashMap<String, Pair<Long, Map<Long, Double>>>()
    private val popularityLock = Mutex()

    /** TMDB popularity by film or show id when the list is sorted by it, else empty. Re-read every few minutes, as lookups add more. */
    private suspend fun popularityFor(id: String, type: ContentType, rules: CatalogRules): Map<Long, Double> {
        if (rules.sortOrder != SortOrder.POPULAR || type == ContentType.LIVE) return emptyMap()
        return popularityLock.withLock {
            val key = "$id:$type"
            popularityCache[key]?.takeIf { System.currentTimeMillis() - it.first < POPULARITY_CACHE_MS }?.let { return@withLock it.second }
            val rows = if (type == ContentType.MOVIE) db.movieGenreDao().popularity(id) else db.seriesTmdbDao().popularity(id)
            rows.associate { it.id to it.popularity }.also { popularityCache[key] = System.currentTimeMillis() to it }
        }
    }

    /** Whether any of this week's trending films or shows is in the catalog; updates as lookups match more. */
    private fun hasTrending(id: String, type: ContentType): Flow<Boolean> =
        if (type == ContentType.LIVE) flowOf(false) else settings.trending(type).distinctUntilChanged().flatMapLatest { ids ->
            if (ids.isEmpty()) flowOf(false)
            else if (type == ContentType.MOVIE) db.movieGenreDao().observeCountWithTmdbIds(id, ids.take(SQL_CHUNK)).map { it > 0 }
            else db.seriesTmdbDao().observeCountWithTmdbIds(id, ids.take(SQL_CHUNK)).map { it > 0 }
        }.distinctUntilChanged()

    /** This week's trending films the provider has, most trending first, one poster each. */
    private fun trendingMovies(id: String): Flow<List<Movie>> =
        combine(settings.trending(ContentType.MOVIE), providerCategoriesOf(id, ContentType.MOVIE), rules(id, ContentType.MOVIE), settings.movieVersionPicks(id)) { ids, cats, r, picks ->
            val visible = cats.mapTo(HashSet()) { it.id }
            val rank = ids.withIndex().associate { it.value to it.index }
            val rows = db.movieGenreDao().withTmdbIdsFull(id, ids.take(SQL_CHUNK))
                .filter { it.vod.categoryId == null || it.vod.categoryId in visible }
                .sortedBy { rank[it.tmdbId] ?: Int.MAX_VALUE }
            // Copies of one film share its TMDB id: one poster each, in trending order.
            rows.groupBy { it.tmdbId }.values.mapNotNull { copies ->
                CopyPicker.onePerTitle(copies.map { it.vod.toDomain() }, r, picks) { it.posterUrl != null }.firstOrNull()
            }.map { it.renamed(r) }
        }.flowOn(Dispatchers.Default)

    // ---------- For you: Trakt's recommendations (TODO 26) ----------

    /** The profile's recommended films the provider has, best first: one copy each, as the lists pick. */
    private fun forYouMovies(id: String, lib: String): Flow<List<Movie>> =
        combine(settings.forYou(lib, ContentType.MOVIE), providerCategoriesOf(id, ContentType.MOVIE), rules(id, ContentType.MOVIE), settings.movieVersionPicks(id)) { list, cats, r, picks ->
            val visible = cats.mapTo(HashSet()) { it.id }
            val rows = list.picks.flatMap { it.ids }.distinct().chunked(SQL_CHUNK).flatMap { db.vodStreamDao().getByIds(id, it) }.associateBy { it.streamId }
            list.picks.mapNotNull { pick ->
                val copies = pick.ids.mapNotNull { rows[it] }.filter { it.categoryId == null || it.categoryId in visible }.map { it.toDomain() }
                CopyPicker.onePerTitle(copies, r, picks) { it.posterUrl != null }.firstOrNull()
            }.map { it.renamed(r) }
        }.flowOn(Dispatchers.Default)

    /** The profile's recommended shows the provider has, best first. */
    private fun forYouSeries(id: String, lib: String): Flow<List<Series>> =
        combine(settings.forYou(lib, ContentType.SERIES), providerCategoriesOf(id, ContentType.SERIES), rules(id, ContentType.SERIES)) { list, cats, r ->
            val visible = cats.mapTo(HashSet()) { it.id }
            val rows = list.picks.flatMap { it.ids }.distinct().chunked(SQL_CHUNK).flatMap { db.seriesDao().getByIds(id, it) }.associateBy { it.seriesId }
            list.picks.mapNotNull { pick ->
                val copies = pick.ids.mapNotNull { rows[it] }.filter { it.categoryId == null || it.categoryId in visible }.map { it.toDomain() }
                CopyPicker.onePerTitle(copies, r) { it.posterUrl != null }.firstOrNull()
            }.map { it.renamed(r) }
        }.flowOn(Dispatchers.Default)

    /** The profile's recommendations for Home: the list's title ("For you", "For both of you"), its titles, and their notes by id. */
    fun forYou(type: ContentType): Flow<ForYouRow> = perLibrary(ForYouRow.EMPTY) { id, lib ->
        val items: Flow<List<PosterItem>> = if (type == ContentType.MOVIE) forYouMovies(id, lib) else forYouSeries(id, lib)
        combine(settings.forYou(lib, type), items) { list, shown ->
            val notes = HashMap<Long, String>()
            list.picks.forEach { p -> p.note?.let { n -> p.ids.forEach { notes[it] = n } } }
            ForYouRow(list.title, shown, shown.mapNotNull { item -> notes[item.id]?.let { item.id to it } }.toMap())
        }
    }

    /** This week's trending shows the provider has, most trending first. */
    private fun trendingSeries(id: String): Flow<List<Series>> =
        combine(settings.trending(ContentType.SERIES), providerCategoriesOf(id, ContentType.SERIES), rules(id, ContentType.SERIES)) { ids, cats, r ->
            val visible = cats.mapTo(HashSet()) { it.id }
            val rank = ids.withIndex().associate { it.value to it.index }
            val rows = db.seriesTmdbDao().withTmdbIdsFull(id, ids.take(SQL_CHUNK))
                .filter { it.series.categoryId == null || it.series.categoryId in visible }
                .sortedBy { rank[it.tmdbId] ?: Int.MAX_VALUE }
            rows.groupBy { it.tmdbId }.values.mapNotNull { copies ->
                CopyPicker.onePerTitle(copies.map { it.series.toDomain() }, r) { it.posterUrl != null }.firstOrNull()
            }.map { it.renamed(r) }
        }.flowOn(Dispatchers.Default)

    private fun <E, T> Flow<List<E>>.toCatalog(
        what: String,
        rules: Flow<CatalogRules>,
        convert: (E) -> T,
        applyRules: suspend (List<T>, CatalogRules) -> List<T>,
    ): Flow<List<T>> = combine(this, rules) { rows, r ->
        val start = System.nanoTime()
        applyRules(rows.map(convert), r).also {
            JbosLog.i(TAG, "Loaded ${it.size} $what in ${JbosLog.msSince(start)} ms")
        }
    }.flowOn(Dispatchers.Default)

    private companion object {
        const val TAG = "Catalog"
        /** A shared list stops being worked out this long after its last screen goes. */
        const val SHARE_STOP_MS = 1_000L
        const val CONTINUE_WATCHING_LIMIT = 30
        const val SEARCH_LIMIT = 40
        /** Most titles one genre lists (the newest), so a big genre stays quick on a Stick. */
        const val GENRE_LIMIT = 2000
        /** Under SQLite's 999 bound parameters. */
        const val SQL_CHUNK = 500
        /** Films read per page while building the film genre index. */
        const val FILM_SCAN_PAGE = 20_000
        /** A film genre index that built faster than this is rebuilt on the spot when films change. */
        const val FILM_INDEX_INLINE_MS = 300L
        /** Otherwise at most this often, in the background. */
        const val FILM_INDEX_REFRESH_MS = 30_000L
        /** The kept film genre index's file layout; a different one is ignored and rebuilt. */
        const val FILM_INDEX_FORMAT = 1
        /** The kept sport names' file layout. */
        const val SPORT_TITLES_FORMAT = 1
        /** How often the followed keywords and teams are looked up in the guide for reminders. */
        const val FOLLOWED_REFRESH_MS = 5 * 60_000L
        private const val FOLLOWED_LIMIT = 60
        const val POPULARITY_CACHE_MS = 5 * 60_000L
        /** Most sport replays read (the newest added). */
        const val SPORT_LIMIT = 20_000

        /** Most teams a sport search shows. */
        const val TEAM_SEARCH_LIMIT = 24

        /** Most replays a sport search shows (a club plays 50 a season). */
        const val SPORT_SEARCH_LIMIT = 100
        const val VERSION_CANDIDATES = 50
        const val KEY_BATCH = 2000
        const val KEY_PAUSE_MS = 100L
        /** How far ahead programme search looks: about what the guide keeps. */
        const val PROGRAMME_SEARCH_MS = 30 * 60 * 60 * 1000L
        /** How far ahead "Coming up for you" looks. */
        const val COMING_UP_MS = 24 * 60 * 60 * 1000L
        const val RECENT_LIMIT = 20
        /** Fetch extra rows: some fall in hidden categories and are dropped. */
        const val RECENT_OVERFETCH = 10
        // Copies of one title looked at to choose which one Home shows.
        const val COPY_LOOKUP_LIMIT = 60
        /** Movies and Series: the first list, before the profile has Trakt picks. */
        const val FOR_YOU_TITLE = "For you"
        /** The films and shows the user means to watch (kept as their favourites). */
        const val WATCHLIST_TITLE = "Watchlist"
    }
}

/** A guide programme and a channel to watch it on. */
/** A guide programme on a channel. [kickoffMs]: for a match, when play starts, where known. */
data class ProgrammeHit(val programme: EpgProgramme, val channel: Channel, val kickoffMs: Long? = null)

/** Ordering for "Coming up for you". */
object ComingUp {
    /** One entry per airing; those on at [now] first, then by start time. Programmes already over are dropped. */
    fun order(hits: List<ProgrammeHit>, now: Long): List<ProgrammeHit> = hits
        .filter { it.programme.stopMs > now }
        .distinctBy { it.programme.channelId to it.programme.startMs }
        .sortedWith(compareBy<ProgrammeHit>({ !it.programme.isOnAt(now) }, { it.programme.startMs }, { it.programme.title }))
}

/** One copy of a movie title: "IN-CAM" in "Bollywood", say. */
data class MovieVersion(val movie: Movie, val label: String, val categoryName: String?)

/** One copy of a show, for the series page's "Other versions". */
data class SeriesVersion(val series: Series, val label: String, val categoryName: String?)

/** Search hits per type, already filtered to what the user can browse. */
/** Recommendations for Home: the list's [title], its [items], and notes ("Sam loved this") by item id. */
data class ForYouRow(val title: String, val items: List<PosterItem>, val notes: Map<Long, String>) {
    companion object {
        val EMPTY = ForYouRow("For you", emptyList(), emptyMap())
    }
}

/** A team in Sport: its [key] ([Sport.teamKey]), [name], [sport]'s label and how many replays it has. */
data class SportTeam(val key: String, val name: String, val sport: String, val games: Int)

/** Names [this] teams for lists, adding the sport where two share a name (Real Madrid in football and basketball). */
fun List<SportTeam>.labelled(): List<Pair<SportTeam, String>> {
    val shared = groupingBy { it.name.lowercase() }.eachCount()
    return map { it to if ((shared[it.name.lowercase()] ?: 0) > 1) "${it.name} (${it.sport})" else it.name }
}

/** What a sport search found: replays and teams. */
data class SportSearch(val query: String, val games: List<Movie>, val teams: List<SportTeam>) {
    val isEmpty: Boolean get() = games.isEmpty() && teams.isEmpty()
}

data class SearchResults(
    val query: String,
    val channels: List<Channel>,
    val movies: List<Movie>,
    val series: List<Series>,
    /** Guide programmes on now or coming up. */
    val programmes: List<ProgrammeHit> = emptyList(),
) {
    val isEmpty: Boolean get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty() && programmes.isEmpty()

    companion object {
        val EMPTY = SearchResults("", emptyList(), emptyList(), emptyList())
    }
}

/**
 * A programme to pop up when it starts: its channel ([streamId], [categoryId] to zap through and
 * [channelName]) and its times and title. Stored as one tab-separated line.
 */
data class Reminder(
    val streamId: Long,
    val startMs: Long,
    val stopMs: Long,
    val categoryId: String?,
    val channelName: String,
    val title: String,
    /** For a match: when play starts, where known; reminders go by it rather than the programme's start. */
    val kickoffMs: Long? = null,
) {
    val key: String get() = "$streamId:$startMs"

    /** When it pops up. */
    val alertAtMs: Long get() = kickoffMs?.minus(MATCH_EARLY_MS) ?: (startMs - REMINDER_EARLY_MS)

    /** Whether it should pop up at [now]: from [alertAtMs] until a few minutes after it starts (or kicks off). */
    fun isDueAt(now: Long): Boolean = now >= alertAtMs && now <= (kickoffMs ?: startMs) + REMINDER_LATE_MS

    fun encode(): String = listOf(streamId, startMs, stopMs, categoryId.orEmpty(), channelName.clean(), title.clean(), kickoffMs?.toString().orEmpty()).joinToString("\t")

    companion object {
        /** A reminder pops up this long before the programme starts… */
        const val REMINDER_EARLY_MS = 60 * 1000L
        /** …and up to this long after (or after kick-off), if the app was busy or just opened. */
        const val REMINDER_LATE_MS = 5 * 60 * 1000L
        /** A match with a known kick-off pops up this long before it. */
        const val MATCH_EARLY_MS = 5 * 60 * 1000L

        fun of(hit: ProgrammeHit) = Reminder(hit.channel.id, hit.programme.startMs, hit.programme.stopMs, hit.channel.categoryId, hit.channel.name, hit.programme.title, hit.kickoffMs)

        fun decode(line: String): Reminder? {
            val f = line.split('\t')
            if (f.size < 6) return null
            return Reminder(
                streamId = f[0].toLongOrNull() ?: return null,
                startMs = f[1].toLongOrNull() ?: return null,
                stopMs = f[2].toLongOrNull() ?: return null,
                categoryId = f[3].ifEmpty { null },
                channelName = f[4],
                title = f[5],
                kickoffMs = f.getOrNull(6)?.toLongOrNull(),
            )
        }

        private fun String.clean() = replace('\t', ' ').replace('\n', ' ')
    }
}

/**
 * A pop-up: an event starting, on [main] (the channel most likely wanted), and the [others] showing
 * it too. [logoUrl]: [main]'s channel logo.
 */
data class ReminderAlert(val main: Reminder, val others: List<Reminder> = emptyList(), val logoUrl: String? = null) {
    val keys: List<String> get() = (listOf(main) + others).map { it.key }
}
