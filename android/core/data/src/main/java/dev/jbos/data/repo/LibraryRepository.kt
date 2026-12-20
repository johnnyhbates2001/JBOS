package dev.jbos.data.repo

import dev.jbos.data.db.FavoriteEntity
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.PlaybackPositionEntity
import dev.jbos.data.log.JbosLog
import dev.jbos.domain.ContentType
import dev.jbos.domain.ResumePoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * The user's own data: favourites and movie resume points. Both live in Room next to the catalog,
 * keyed by account, and survive syncs (a sync only replaces catalog rows).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
) {
    private fun <T> perAccount(empty: T, block: (String) -> Flow<T>): Flow<T> =
        accounts.credentials.map { it?.accountId }.distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    private suspend fun accountId() = accounts.currentCredentials().accountId

    // ---- Favourites ----

    /** Ids of favourite channels or movies, for drawing stars in lists. */
    fun favoriteIds(type: ContentType): Flow<Set<Long>> = perAccount(emptySet()) { id ->
        db.favoriteDao().observeIds(id, type.name).map { it.toSet() }
    }

    suspend fun setFavorite(type: ContentType, contentId: Long, favorite: Boolean) {
        val id = accountId()
        if (favorite) {
            db.favoriteDao().insert(FavoriteEntity(id, type.name, contentId, System.currentTimeMillis()))
        } else {
            db.favoriteDao().delete(id, type.name, contentId)
        }
        JbosLog.i(TAG, "${if (favorite) "Added" else "Removed"} favourite ${type.name.lowercase()} $contentId")
    }

    // ---- Resume points (movies) ----

    /** Saved resume points for movies, by movie id. */
    fun resumePoints(): Flow<Map<Long, ResumePoint>> = perAccount(emptyMap()) { id ->
        db.playbackPositionDao().observeAll(id, ContentType.MOVIE.name)
            .map { rows -> rows.associate { it.contentId to ResumePoint(it.positionMs, it.durationMs) } }
    }

    suspend fun resumePoint(movieId: Long): ResumePoint? =
        db.playbackPositionDao().get(accountId(), ContentType.MOVIE.name, movieId)
            ?.let { ResumePoint(it.positionMs, it.durationMs) }

    /**
     * Saves where playback of [movieId] got to. Near the start there is nothing worth resuming,
     * and near the end the movie counts as watched: both clear the resume point instead.
     */
    suspend fun savePosition(movieId: Long, positionMs: Long, durationMs: Long) {
        val id = accountId()
        val dao = db.playbackPositionDao()
        if (!isResumable(positionMs, durationMs)) {
            dao.delete(id, ContentType.MOVIE.name, movieId)
            return
        }
        dao.upsert(PlaybackPositionEntity(id, ContentType.MOVIE.name, movieId, positionMs, durationMs, System.currentTimeMillis()))
    }

    suspend fun clearPosition(movieId: Long) {
        db.playbackPositionDao().delete(accountId(), ContentType.MOVIE.name, movieId)
    }

    companion object {
        private const val TAG = "Library"

        /** Less than this into a movie, there is nothing worth resuming. */
        const val MIN_RESUME_MS = 60_000L

        /** Past this fraction, the movie counts as watched (credits). */
        const val WATCHED_FRACTION = 0.95

        fun isResumable(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0 && positionMs >= MIN_RESUME_MS && positionMs < durationMs * WATCHED_FRACTION
    }
}
