package dev.jbos.data.repo

import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.toDomain
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.domain.MovieDetails
import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFilter
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.domain.rules.applyItemRules
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Read side of the catalog: Room-backed Flows for the UI, plus on-demand network calls for
 * details and stream URLs. Catalog rules (rename/hide/dedupe/sort) are applied here, so every
 * screen shows the same cleaned-up view.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val settings: SettingsStore,
) {
    // Phase 1: default rules. Later this becomes a Flow from a rules store.
    private val rules: Flow<CatalogRules> = flowOf(CatalogRules.Default)

    /** Emits the current account id, or nothing useful until one is configured. */
    private val accountId: Flow<String?> = accounts.credentials.map { it?.accountId }

    private fun <T> perAccount(empty: T, block: (String) -> Flow<T>): Flow<T> =
        accountId.flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    fun categories(type: ContentType): Flow<List<Category>> = perAccount(emptyList()) { id ->
        db.categoryDao().observe(id, type.name)
            .map { rows -> rows.map { it.toDomain() } }
            .combineRules { cats, r -> CategoryFilter.apply(cats, r) }
    }

    fun channels(categoryId: String): Flow<List<Channel>> = perAccount(emptyList()) { id ->
        db.liveStreamDao().observeByCategory(id, categoryId)
            .map { rows -> rows.map { it.toDomain() } }
            .combineRules { items, r -> applyItemRules(items, r) }
    }

    fun movies(categoryId: String): Flow<List<Movie>> = perAccount(emptyList()) { id ->
        db.vodStreamDao().observeByCategory(id, categoryId)
            .map { rows -> rows.map { it.toDomain() } }
            .combineRules { items, r -> applyItemRules(items, r) }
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
        val items = db.liveStreamDao().getByCategory(id, categoryId).map { it.toDomain() }
        return applyItemRules(items, rules.first())
    }

    suspend fun channel(streamId: Long): Channel? =
        db.liveStreamDao().get(accounts.currentCredentials().accountId, streamId)?.toDomain()

    suspend fun movie(streamId: Long): Movie? =
        db.vodStreamDao().get(accounts.currentCredentials().accountId, streamId)?.toDomain()

    /** Fetches get_vod_info on demand and merges it with what the catalog already knows. */
    suspend fun movieDetails(streamId: Long): MovieDetails {
        val cached = movie(streamId)
        val info = accounts.client().vodInfo(streamId)
        val movie = cached ?: Movie(
            id = streamId,
            name = info.name ?: "Movie $streamId",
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
            title = info.name ?: movie.name,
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
        val ext = containerExtension ?: movie(streamId)?.containerExtension
        return accounts.client().urls.movie(streamId, ext)
    }

    private fun <T> Flow<T>.combineRules(transform: (T, CatalogRules) -> T): Flow<T> =
        kotlinx.coroutines.flow.combine(this, rules, transform)
}
