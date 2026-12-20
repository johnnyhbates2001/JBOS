package dev.jbos.data.repo

import dev.jbos.data.db.FavoriteEntity
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.PlaybackPositionEntity
import dev.jbos.data.db.toDomain
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** A film part-way through. */
data class InProgress(val movie: Movie, val positionMs: Long, val durationMs: Long) {
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val remainingMs: Long get() = (durationMs - positionMs).coerceAtLeast(0)
}

/**
 * What the user has done, as opposed to what the provider offers: resume points, recently
 * watched channels and favourites. All per account.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private fun <T> perAccount(empty: T, block: (String) -> Flow<T>): Flow<T> =
        accounts.credentials.map { it?.accountId }.flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    private suspend fun accountId() = accounts.currentCredentials().accountId

    // ---------- Resume points ----------

    /** Films with a resume point, most recent first. */
    fun continueWatching(limit: Int = 12): Flow<List<InProgress>> = perAccount(emptyList()) { id ->
        db.playbackDao().observeContinueMovies(id, limit).map { rows ->
            rows.map { InProgress(it.vod.toDomain(), it.positionMs, it.durationMs) }
        }
    }

    fun resumePoint(movieId: Long): Flow<InProgress?> = perAccount(null) { id ->
        db.playbackDao().observe(id, ContentType.MOVIE.name, movieId).map { p ->
            p?.let { InProgress(Movie(movieId, "", null, null, null, null, null, null, 0), it.positionMs, it.durationMs) }
        }
    }

    /**
     * Saves where a film was stopped. Near the start (under a minute) nothing is kept; near the
     * end (the last 5%, or under 2 minutes left) it counts as finished and the point is removed.
     */
    suspend fun savePosition(movieId: Long, positionMs: Long, durationMs: Long) {
        val id = accountId()
        val dao = db.playbackDao()
        val finished = durationMs > 0 && (positionMs >= durationMs * 0.95 || durationMs - positionMs < 120_000)
        when {
            finished -> dao.delete(id, ContentType.MOVIE.name, movieId)
            positionMs < 60_000 -> Unit
            else -> dao.upsert(PlaybackPositionEntity(id, ContentType.MOVIE.name, movieId, positionMs, durationMs, clock()))
        }
    }

    suspend fun clearPosition(movieId: Long) = db.playbackDao().delete(accountId(), ContentType.MOVIE.name, movieId)

    // ---------- Recently watched channels ----------

    suspend fun recordChannelWatched(channelId: Long) {
        db.playbackDao().upsert(PlaybackPositionEntity(accountId(), ContentType.LIVE.name, channelId, 0, 0, clock()))
    }

    fun recentChannels(limit: Int = 10): Flow<List<Channel>> = perAccount(emptyList()) { id ->
        db.playbackDao().observeRecentChannels(id, limit).map { rows -> rows.map { it.toDomain() } }
    }

    // ---------- Favourites ----------

    fun favouriteChannels(): Flow<List<Channel>> = perAccount(emptyList()) { id ->
        db.favoriteDao().observeChannels(id).map { rows -> rows.map { it.toDomain() } }
    }

    fun favouriteChannelIds(): Flow<Set<Long>> = perAccount(emptySet()) { id ->
        db.favoriteDao().observeIds(id, ContentType.LIVE.name).map { it.toSet() }
    }

    /** Adds or removes a favourite channel; returns whether it is a favourite now. */
    suspend fun toggleFavouriteChannel(channelId: Long): Boolean {
        val id = accountId()
        val dao = db.favoriteDao()
        return if (dao.isFavorite(id, ContentType.LIVE.name, channelId)) {
            dao.remove(id, ContentType.LIVE.name, channelId)
            false
        } else {
            dao.add(FavoriteEntity(id, ContentType.LIVE.name, channelId, clock()))
            true
        }
    }
}
