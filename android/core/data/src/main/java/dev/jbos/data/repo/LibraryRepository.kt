package dev.jbos.data.repo

import dev.jbos.data.db.ChannelListEntity
import dev.jbos.data.db.ChannelListItemEntity
import dev.jbos.data.db.FavoriteEntity
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.PlaybackPositionEntity
import androidx.room.withTransaction
import dev.jbos.data.db.SeriesProgressEntity
import dev.jbos.data.db.WatchedEpisodeEntity
import dev.jbos.data.db.WatchedMovieEntity
import dev.jbos.data.db.ChannelFailureEntity
import dev.jbos.data.db.toDomain
import dev.jbos.data.log.JbosLog
import dev.jbos.domain.ChannelList
import dev.jbos.domain.ContentType
import dev.jbos.domain.Episode
import dev.jbos.domain.ResumePoint
import dev.jbos.domain.SeriesProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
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
    /** Whose library this is (TODO 10); without it everything is the household's. */
    private val profiles: ProfileRepository? = null,
) {
    private fun <T> perAccount(empty: T, block: (String) -> Flow<T>): Flow<T> =
        accounts.credentials.map { it?.accountId }.distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    private val libraryIds: Flow<String?> =
        profiles?.library?.map { it?.id } ?: accounts.credentials.map { it?.accountId }

    /** Like [perAccount], with the current profile's library id: its own favourites, lists and progress. */
    private fun <T> perLibrary(empty: T, block: (String) -> Flow<T>): Flow<T> =
        libraryIds.distinctUntilChanged().flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    private suspend fun accountId() = accounts.currentCredentials().accountId

    private suspend fun libraryId() = profiles?.currentLibrary()?.id ?: accountId()

    // ---- Favourites ----

    /** Ids of favourite channels or movies, for drawing stars in lists. */
    fun favoriteIds(type: ContentType): Flow<Set<Long>> = perLibrary(emptySet()) { id ->
        db.favoriteDao().observeIds(id, type.name).map { it.toSet() }
    }

    suspend fun setFavorite(type: ContentType, contentId: Long, favorite: Boolean) {
        val id = libraryId()
        if (favorite) {
            val dao = db.favoriteDao()
            if (dao.exists(id, type.name, contentId)) return
            dao.insert(FavoriteEntity(id, type.name, contentId, System.currentTimeMillis(), dao.nextSortIndex(id, type.name)))
        } else {
            db.favoriteDao().delete(id, type.name, contentId)
        }
        JbosLog.i(TAG, "${if (favorite) "Added" else "Removed"} favourite ${type.name.lowercase()} $contentId")
    }

    /** Removes a favourite and returns what puts it back in the same place; null if it wasn't one. */
    suspend fun removeFavorite(type: ContentType, contentId: Long): (suspend () -> Unit)? {
        val id = libraryId()
        val dao = db.favoriteDao()
        val row = dao.get(id, type.name, contentId) ?: return null
        dao.delete(id, type.name, contentId)
        JbosLog.i(TAG, "Removed favourite ${type.name.lowercase()} $contentId")
        return {
            db.withTransaction {
                if (!dao.exists(row.accountId, row.contentType, row.contentId)) {
                    // Back in its place, ahead of anything that has taken that place since.
                    dao.makeRoomAt(row.accountId, row.contentType, row.sortIndex)
                    dao.insert(row)
                }
            }
            JbosLog.i(TAG, "Put back favourite ${type.name.lowercase()} $contentId")
        }
    }

    /**
     * Moves [contentId] by [delta] places (−1 = up / earlier) within [order], the favourites as
     * shown, and saves that order. Returns false when it is already at that end.
     */
    suspend fun moveFavorite(type: ContentType, order: List<Long>, contentId: Long, delta: Int): Boolean {
        val from = order.indexOf(contentId)
        if (from < 0) return false
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return false
        val updated = order.toMutableList().apply { add(to, removeAt(from)) }
        val id = libraryId()
        db.withTransaction {
            // Renumber them all: favourites the catalogue no longer shows keep their places.
            val all = reorderWithin(db.favoriteDao().idsInOrder(id, type.name), updated)
            all.forEachIndexed { index, item -> db.favoriteDao().setSortIndex(id, type.name, item, index) }
        }
        return true
    }

    // ---- The user's own channel lists ----

    /** The user's channel lists, in their order. */
    fun channelLists(): Flow<List<ChannelList>> = perLibrary(emptyList()) { id ->
        db.channelListDao().observeLists(id).map { rows -> rows.map { ChannelList(it.listId, it.name, it.channelCount) } }
    }

    /** Creates a list at the end; returns its id. */
    suspend fun createChannelList(name: String): Long {
        val id = libraryId()
        val dao = db.channelListDao()
        val listId = dao.insertList(ChannelListEntity(accountId = id, name = name.trim(), sortIndex = dao.getLists(id).size))
        JbosLog.i(TAG, "Channel list $listId created")
        return listId
    }

    suspend fun renameChannelList(listId: Long, name: String) = db.channelListDao().rename(libraryId(), listId, name.trim())

    suspend fun deleteChannelList(listId: Long) {
        val id = libraryId()
        db.withTransaction {
            db.channelListDao().deleteItems(id, listId)
            db.channelListDao().deleteList(id, listId)
        }
        JbosLog.i(TAG, "Channel list $listId deleted")
    }

    /** Moves list [listId] by [delta] places (−1 = up). */
    suspend fun moveChannelList(listId: Long, delta: Int): Boolean {
        val id = libraryId()
        val dao = db.channelListDao()
        val order = dao.getLists(id).map { it.listId }
        val from = order.indexOf(listId)
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (from < 0 || to == from) return false
        val updated = order.toMutableList().apply { add(to, removeAt(from)) }
        db.withTransaction { updated.forEachIndexed { index, list -> dao.setListSortIndex(id, list, index) } }
        return true
    }

    /** The lists [streamId] is in. */
    suspend fun listsContaining(streamId: Long): Set<Long> = db.channelListDao().listsContaining(libraryId(), streamId).toSet()

    /** Adds [streamId] to the end of list [listId], or removes it. */
    suspend fun setInChannelList(listId: Long, streamId: Long, inList: Boolean) {
        val id = libraryId()
        val dao = db.channelListDao()
        if (inList) dao.insertItem(ChannelListItemEntity(listId, id, streamId, dao.nextItemIndex(listId)))
        else dao.deleteItem(id, listId, streamId)
        JbosLog.i(TAG, "${if (inList) "Added" else "Removed"} channel $streamId ${if (inList) "to" else "from"} list $listId")
    }

    /** Moves [streamId] by [delta] places within list [listId], whose channels are shown in [order]. */
    suspend fun moveInChannelList(listId: Long, order: List<Long>, streamId: Long, delta: Int): Boolean {
        val from = order.indexOf(streamId)
        if (from < 0) return false
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return false
        val updated = order.toMutableList().apply { add(to, removeAt(from)) }
        db.withTransaction {
            val all = reorderWithin(db.channelListDao().itemIdsInOrder(listId), updated)
            all.forEachIndexed { index, item -> db.channelListDao().setItemSortIndex(listId, item, index) }
        }
        return true
    }

    // ---- Resume points (movies) ----

    /** Saved resume points for movies, by movie id. */
    fun resumePoints(): Flow<Map<Long, ResumePoint>> = perLibrary(emptyMap()) { id ->
        db.playbackPositionDao().observeAll(id, ContentType.MOVIE.name)
            .map { rows -> rows.associate { it.contentId to ResumePoint(it.positionMs, it.durationMs) } }
    }

    suspend fun resumePoint(movieId: Long): ResumePoint? =
        db.playbackPositionDao().get(libraryId(), ContentType.MOVIE.name, movieId)
            ?.let { ResumePoint(it.positionMs, it.durationMs) }

    /**
     * Saves where playback of [movieId] got to. Near the start there is nothing worth resuming,
     * and near the end the movie counts as watched: both clear the resume point instead.
     */
    suspend fun savePosition(movieId: Long, positionMs: Long, durationMs: Long, atMs: Long = System.currentTimeMillis()) {
        val id = libraryId()
        val dao = db.playbackPositionDao()
        if (!isResumable(positionMs, durationMs)) {
            // Watched to the end: off the Watchlist (films only; a show stays until taken off).
            if (durationMs > 0 && positionMs >= durationMs * WATCHED_FRACTION) markMovieWatched(movieId)
            else dao.delete(id, ContentType.MOVIE.name, movieId)
            return
        }
        dao.upsert(PlaybackPositionEntity(id, ContentType.MOVIE.name, movieId, positionMs, durationMs, atMs))
    }

    /** When each of [movieIds] that has a resume point last saved it. */
    suspend fun movieSavedAt(movieIds: Collection<Long>): Map<Long, Long> {
        val id = libraryId()
        return movieIds.mapNotNull { m -> db.playbackPositionDao().get(id, ContentType.MOVIE.name, m)?.let { m to it.updatedAtEpochMs } }.toMap()
    }

    /** When [seriesId]'s place in "Continue watching" was last saved, or null if it has none. */
    suspend fun seriesSavedAt(seriesId: Long): Long? =
        db.seriesProgressDao().observe(libraryId(), seriesId).first()?.updatedAtEpochMs

    suspend fun clearPosition(movieId: Long) {
        db.playbackPositionDao().delete(libraryId(), ContentType.MOVIE.name, movieId)
    }

    /** [movieId] was watched to the end: nothing left to resume, and it comes off the Watchlist. */
    suspend fun markMovieWatched(movieId: Long) {
        val id = libraryId()
        db.playbackPositionDao().delete(id, ContentType.MOVIE.name, movieId)
        db.watchedMovieDao().upsert(WatchedMovieEntity(id, movieId, System.currentTimeMillis()))
        if (db.favoriteDao().delete(id, ContentType.MOVIE.name, movieId) > 0) JbosLog.i(TAG, "Watched film $movieId: off the Watchlist")
    }

    /**
     * Ticks films watched elsewhere (Trakt), with when, leaving resume points and the Watchlist as
     * they are. Returns how many were new.
     */
    suspend fun tickMovies(movieIds: Collection<Long>, atMs: Long): Int {
        if (movieIds.isEmpty()) return 0
        val id = libraryId()
        val already = db.watchedMovieDao().observeIds(id).first().toHashSet()
        val fresh = movieIds.distinct().filter { it !in already }
        fresh.forEach { db.watchedMovieDao().upsert(WatchedMovieEntity(id, it, atMs)) }
        return fresh.size
    }

    /** Ids of the films watched to the end or marked by hand, for the tick on their posters. */
    fun watchedMovieIds(): Flow<Set<Long>> = perLibrary(emptySet()) { id ->
        db.watchedMovieDao().observeIds(id).map { it.toSet() }
    }

    /** Marks [movieId] watched (as if played to the end) or not watched; either way it starts from the beginning. */
    suspend fun setMovieWatched(movieId: Long, watched: Boolean) {
        if (watched) return markMovieWatched(movieId)
        val id = libraryId()
        db.playbackPositionDao().delete(id, ContentType.MOVIE.name, movieId)
        db.watchedMovieDao().delete(id, movieId)
    }

    // ---- Series: per-episode resume points, and where the user is in each series ----

    /** Resume points for episodes, by episode id. */
    fun episodeResumePoints(): Flow<Map<Long, ResumePoint>> = perLibrary(emptyMap()) { id ->
        db.playbackPositionDao().observeAll(id, EPISODE)
            .map { rows -> rows.associate { it.contentId to ResumePoint(it.positionMs, it.durationMs) } }
    }

    /** The last episode played in each series, by series id. */
    fun seriesProgress(): Flow<Map<Long, SeriesProgress>> = perLibrary(emptyMap()) { id ->
        db.seriesProgressDao().observeAll(id).map { rows -> rows.associate { it.seriesId to it.toDomain() } }
    }

    fun seriesProgress(seriesId: Long): Flow<SeriesProgress?> = perLibrary(null) { id ->
        db.seriesProgressDao().observe(id, seriesId).map { it?.toDomain() }
    }

    /**
     * Saves where playback of [episode] got to. The series remembers this episode even when it was
     * watched to the end, so "Continue" can offer the next one.
     */
    suspend fun saveEpisodePosition(episode: Episode, positionMs: Long, durationMs: Long, atMs: Long = System.currentTimeMillis()) {
        val id = libraryId()
        val positions = db.playbackPositionDao()
        if (isResumable(positionMs, durationMs)) {
            positions.upsert(PlaybackPositionEntity(id, EPISODE, episode.id, positionMs, durationMs, atMs))
        } else {
            positions.delete(id, EPISODE, episode.id)
        }
        // Watched to the end (or into the credits): tick it.
        if (durationMs > 0 && positionMs >= durationMs * WATCHED_FRACTION) {
            db.watchedEpisodeDao().upsert(WatchedEpisodeEntity(id, episode.id, episode.seriesId, atMs))
        }
        // Barely started: don't move the series' "Continue" to this episode yet.
        if (positionMs < MIN_RESUME_MS && durationMs > 0 && positionMs < durationMs * WATCHED_FRACTION) return
        db.seriesProgressDao().upsert(
            SeriesProgressEntity(
                accountId = id,
                seriesId = episode.seriesId,
                episodeId = episode.id,
                season = episode.season,
                episodeNum = episode.number,
                episodeTitle = episode.title,
                containerExtension = episode.containerExtension,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtEpochMs = atMs,
            ),
        )
    }

    /** Marks [episode] as watched to the end. */
    suspend fun markEpisodeWatched(episode: Episode, durationMs: Long) =
        saveEpisodePosition(episode, durationMs.coerceAtLeast(1), durationMs.coerceAtLeast(1))

    /** Live channels that failed to play in the last week (and haven't played since). */
    fun failedChannelIds(): Flow<Set<Long>> = perAccount(emptySet()) { id ->
        // The week moves on: look again every hour, so old failures drop off while the app stays open.
        flow { while (true) { emit(System.currentTimeMillis()); delay(HOURLY_MS) } }
            .flatMapLatest { now -> db.channelFailureDao().observeIdsSince(id, now - DEAD_CHANNEL_MS) }
            .map { it.toSet() }
            .distinctUntilChanged()
    }

    /** [streamId] failed to play, even after the player's retries. */
    suspend fun recordChannelFailure(streamId: Long) {
        val id = accountId()
        val now = System.currentTimeMillis()
        db.channelFailureDao().deleteOlderThan(id, now - DEAD_CHANNEL_MS)
        db.channelFailureDao().upsert(ChannelFailureEntity(id, streamId, now))
    }

    /** [streamId] played: it works again. */
    suspend fun clearChannelFailure(streamId: Long) = db.channelFailureDao().delete(accountId(), streamId)

    /** Ids of the episodes the user has watched, for the ✓ in episode lists. */
    fun watchedEpisodeIds(): Flow<Set<Long>> = perLibrary(emptySet()) { id ->
        db.watchedEpisodeDao().observeIds(id).map { it.toSet() }
    }

    /** Ticks or unticks [episode] by hand. Either way its resume point goes, so it starts from the beginning. */
    suspend fun setEpisodeWatched(episode: Episode, watched: Boolean) {
        val id = libraryId()
        db.playbackPositionDao().delete(id, EPISODE, episode.id)
        if (watched) db.watchedEpisodeDao().upsert(WatchedEpisodeEntity(id, episode.id, episode.seriesId, System.currentTimeMillis()))
        else db.watchedEpisodeDao().delete(id, episode.id)
        if (watched) finishPlaceOn(id, listOf(episode))
    }

    /**
     * Ticked by hand while a series' "Continue" was part-way into one of [episodes]: that place now
     * counts as finished, so Continue offers the next episode instead of resuming one marked
     * watched. Its time is kept, so it doesn't jump to the front of Continue watching.
     */
    private suspend fun finishPlaceOn(libraryId: String, episodes: List<Episode>) {
        val dao = db.seriesProgressDao()
        val ids = episodes.mapTo(HashSet()) { it.id }
        for (seriesId in episodes.mapTo(LinkedHashSet()) { it.seriesId }) {
            val place = dao.observe(libraryId, seriesId).first() ?: continue
            if (place.episodeId !in ids) continue
            val length = place.durationMs.takeIf { it > 0 } ?: 1L
            if (place.positionMs >= length * WATCHED_FRACTION) continue
            dao.upsert(place.copy(positionMs = length, durationMs = length))
        }
    }

    /** Ticks or unticks several episodes at once (a season, or everything up to one), in one transaction. */
    suspend fun setEpisodesWatched(episodes: List<Episode>, watched: Boolean) {
        if (episodes.isEmpty()) return
        val id = libraryId()
        val now = System.currentTimeMillis()
        db.withTransaction {
            episodes.forEach { e ->
                db.playbackPositionDao().delete(id, EPISODE, e.id)
                if (watched) db.watchedEpisodeDao().upsert(WatchedEpisodeEntity(id, e.id, e.seriesId, now))
                else db.watchedEpisodeDao().delete(id, e.id)
            }
        }
        if (watched) finishPlaceOn(id, episodes)
    }

    /**
     * Ticks episodes watched elsewhere (Trakt, TODO 26), each with when it was watched, without
     * moving Continue watching or touching resume points. Returns how many were new.
     */
    suspend fun tickEpisodes(watched: List<Pair<Episode, Long>>): Int {
        if (watched.isEmpty()) return 0
        val id = libraryId()
        val already = db.watchedEpisodeDao().observeIds(id).first().toHashSet()
        val fresh = watched.filter { (e, _) -> e.id !in already }
        fresh.forEach { (e, at) -> db.watchedEpisodeDao().upsert(WatchedEpisodeEntity(id, e.id, e.seriesId, at)) }
        return fresh.size
    }

    /** Removes a series from "Continue watching". */
    suspend fun clearSeriesProgress(seriesId: Long) {
        db.seriesProgressDao().delete(libraryId(), seriesId)
    }

    companion object {
        private const val TAG = "Library"
        private const val EPISODE = "EPISODE"

        /** Less than this into a movie, there is nothing worth resuming. */
        const val MIN_RESUME_MS = 60_000L

        /** Past this fraction, the movie counts as watched (credits). */
        const val WATCHED_FRACTION = 0.95

        /** How long a channel that failed stays greyed out, unless it plays again. */
        const val DEAD_CHANNEL_MS = 7 * 24 * 60 * 60 * 1000L
        private const val HOURLY_MS = 3_600_000L

        fun isResumable(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0 && positionMs >= MIN_RESUME_MS && positionMs < durationMs * WATCHED_FRACTION

        /** [all] with the ids also in [shown] put in [shown]'s order; the others keep their places. */
        internal fun reorderWithin(all: List<Long>, shown: List<Long>): List<Long> {
            val allSet = all.toHashSet()
            val shownSet = shown.toHashSet()
            val queue = ArrayDeque(shown.filter { it in allSet })
            return all.map { if (it in shownSet) queue.removeFirst() else it }
        }
    }
}
