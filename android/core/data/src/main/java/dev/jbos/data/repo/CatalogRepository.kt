package dev.jbos.data.repo

import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.toDomain
import dev.jbos.data.log.JbosLog
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.domain.MovieDetails
import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.NameCleaner
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.applyItemRules
import dev.jbos.domain.rules.showingOnly
import dev.jbos.domain.rules.withGroupToggled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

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
) {
    /** Emits the current account id, or nothing useful until one is configured. */
    private val accountId: Flow<String?> = accounts.credentials.map { it?.accountId }

    private fun <T> perAccount(empty: T, block: (String) -> Flow<T>): Flow<T> =
        accountId.flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    private fun rules(accountId: String, type: ContentType): Flow<CatalogRules> = settings.catalogRules(accountId, type)

    /**
     * Visible categories, after the user's hide rules and renames, with the virtual ones first.
     * Live: Favourites. Movies: Continue watching (when there is something to resume), then Favourites.
     */
    fun categories(type: ContentType): Flow<List<Category>> = perAccount(emptyList()) { id ->
        val provider = db.categoryDao().observe(id, type.name)
            .toCatalog("${type.name.lowercase()} categories", rules(id, type), { it.toDomain() }) { cats, r ->
                CategoryFilter.apply(cats, r)
            }
        val hasResumable = if (type == ContentType.MOVIE) {
            db.playbackPositionDao().observeMovies(id, limit = 1).map { it.isNotEmpty() }
        } else {
            flowOf(false)
        }
        combine(provider, hasResumable) { cats, resumable ->
            buildList {
                if (resumable) add(Category(Category.CONTINUE_WATCHING_ID, type, "Continue watching"))
                if (type != ContentType.SERIES) add(Category(Category.FAVORITES_ID, type, "★ Favourites"))
                addAll(cats)
            }
        }
    }

    /** Every provider category of [type] with no hide rules applied (for the category manager). */
    fun allCategories(type: ContentType): Flow<List<Category>> = perAccount(emptyList()) { id ->
        db.categoryDao().observe(id, type.name).map { rows -> rows.map { it.toDomain() } }.flowOn(Dispatchers.Default)
    }

    fun channels(categoryId: String): Flow<List<Channel>> = perAccount(emptyList()) { id ->
        val r = rules(id, ContentType.LIVE)
        if (categoryId == Category.FAVORITES_ID) {
            db.favoriteDao().observeChannels(id).toCatalog("favourite channels", r, { it.toDomain() }) { items, rules ->
                items.map { it.renamed(rules) }
            }
        } else {
            db.liveStreamDao().observeByCategory(id, categoryId).toCatalog("channels", r, { it.toDomain() }) { items, rules ->
                applyItemRules(items, rules).map { it.renamed(rules) }
            }
        }
    }

    fun movies(categoryId: String): Flow<List<Movie>> = perAccount(emptyList()) { id ->
        val r = rules(id, ContentType.MOVIE)
        when (categoryId) {
            Category.FAVORITES_ID ->
                db.favoriteDao().observeMovies(id).toCatalog("favourite movies", r, { it.toDomain() }) { items, rules ->
                    items.map { it.renamed(rules) }
                }
            Category.CONTINUE_WATCHING_ID ->
                db.playbackPositionDao().observeMovies(id, CONTINUE_WATCHING_LIMIT)
                    .toCatalog("movies to continue", r, { it.vod.toDomain() }) { items, rules -> items.map { it.renamed(rules) } }
            else ->
                db.vodStreamDao().observeByCategory(id, categoryId).toCatalog("movies", r, { it.toDomain() }) { items, rules ->
                    applyItemRules(items, rules).map { it.renamed(rules) }
                }
        }
    }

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
        return if (categoryId == Category.FAVORITES_ID) {
            val rows = db.favoriteDao().getChannels(id)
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

    suspend fun movie(streamId: Long): Movie? {
        val id = accounts.currentCredentials().accountId
        return db.vodStreamDao().get(id, streamId)?.toDomain()?.renamed(rules(id, ContentType.MOVIE).first())
    }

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

    suspend fun movieStreamUrl(streamId: Long, containerExtension: String?): String {
        val ext = containerExtension ?: db.vodStreamDao().get(accounts.currentCredentials().accountId, streamId)?.containerExtension
        return accounts.client().urls.movie(streamId, ext)
    }

    // ---- The user's catalog rules ----

    fun stripPrefixes(): Flow<Boolean> = perAccount(false) { settings.stripPrefixes(it) }

    fun catalogRules(type: ContentType): Flow<CatalogRules> = perAccount(CatalogRules.Default) { rules(it, type) }

    suspend fun setStripPrefixes(enabled: Boolean) =
        settings.setStripPrefixes(accounts.currentCredentials().accountId, enabled)

    suspend fun setCategoryHidden(type: ContentType, categoryId: String, hidden: Boolean) =
        setCategoriesHidden(type, listOf(categoryId), hidden)

    suspend fun setCategoriesHidden(type: ContentType, categoryIds: Collection<String>, hidden: Boolean) =
        settings.setCategoriesHidden(accounts.currentCredentials().accountId, type, categoryIds, hidden)

    /** Hides a shown group or shows a hidden one (see [CatalogRules.withGroupToggled]). */
    suspend fun toggleGroup(type: ContentType, group: String) =
        settings.updateGroups(accounts.currentCredentials().accountId, type) { it.withGroupToggled(group) }

    /** Shows only [group] among countries; themes and untagged categories stay. */
    suspend fun showOnlyGroup(type: ContentType, group: String) =
        settings.updateGroups(accounts.currentCredentials().accountId, type) { it.showingOnly(group) }

    suspend fun showAllCategories(type: ContentType) =
        settings.showAllCategories(accounts.currentCredentials().accountId, type)

    // ---- Helpers ----

    private fun clean(name: String, rules: CatalogRules): String =
        if (rules.renameRules.isEmpty()) name else NameCleaner.clean(name, rules.renameRules)

    private fun Channel.renamed(rules: CatalogRules) = if (rules.renameRules.isEmpty()) this else copy(name = clean(name, rules))
    private fun Movie.renamed(rules: CatalogRules) = if (rules.renameRules.isEmpty()) this else copy(name = clean(name, rules))

    /**
     * Turns database rows into the cleaned-up list the UI shows: converts each row, then applies
     * the catalog rules. Re-runs whenever the table or the rules change.
     *
     * Runs on [Dispatchers.Default], not on the collector's thread. ViewModels collect on the main
     * thread, and converting a large list there froze the UI: on a Fire TV Stick, loading 929
     * live categories took 177 ms right after a sync, before the code was JIT-compiled.
     */
    private fun <E, T> Flow<List<E>>.toCatalog(
        what: String,
        rules: Flow<CatalogRules>,
        convert: (E) -> T,
        applyRules: (List<T>, CatalogRules) -> List<T>,
    ): Flow<List<T>> = combine(this, rules) { rows, r ->
        val start = System.nanoTime()
        applyRules(rows.map(convert), r).also {
            JbosLog.i(TAG, "Loaded ${it.size} $what in ${JbosLog.msSince(start)} ms")
        }
    }.flowOn(Dispatchers.Default)

    private companion object {
        const val TAG = "Catalog"
        const val CONTINUE_WATCHING_LIMIT = 30
    }
}
