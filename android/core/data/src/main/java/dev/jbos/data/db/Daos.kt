package dev.jbos.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/*
 * DAOs: Room generates the implementations at compile time and checks the SQL against the schema.
 * Functions returning Flow re-emit automatically whenever the underlying table changes.
 */

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE accountId = :accountId AND type = :type ORDER BY sortIndex")
    fun observe(accountId: String, type: String): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE accountId = :accountId AND type = :type AND syncGen != :keepGen")
    suspend fun deleteStale(accountId: String, type: String, keepGen: Long): Int
}

@Dao
interface LiveStreamDao {
    /** Guide ids of catch-up channels, with the longest archive among channels sharing one (TODO 1). */
    @Query(
        "SELECT epgChannelId AS guideId, MAX(archiveDays) AS days FROM live_streams " +
            "WHERE accountId = :accountId AND archiveDays > 0 AND epgChannelId IS NOT NULL AND epgChannelId != '' GROUP BY epgChannelId",
    )
    suspend fun archiveGuideIds(accountId: String): List<ArchiveGuideRow>

    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND categoryId = :categoryId ORDER BY sortIndex")
    fun observeByCategory(accountId: String, categoryId: String): Flow<List<LiveStreamEntity>>

    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND categoryId = :categoryId ORDER BY sortIndex")
    suspend fun getByCategory(accountId: String, categoryId: String): List<LiveStreamEntity>

    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun get(accountId: String, streamId: Long): LiveStreamEntity?

    /** Every channel's name and category, for the genre lists (TODO 43). */
    @Query("SELECT streamId, categoryId, name, num FROM live_streams WHERE accountId = :accountId AND categoryId IN (:categoryIds) ORDER BY sortIndex")
    suspend fun nameRows(accountId: String, categoryIds: List<String>): List<ChannelNameRow>

    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND streamId IN (:ids)")
    suspend fun getByIds(accountId: String, ids: List<Long>): List<LiveStreamEntity>

    @Query("SELECT COUNT(*) FROM live_streams WHERE accountId = :accountId")
    fun observeCount(accountId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LiveStreamEntity>)

    @Query("DELETE FROM live_streams WHERE accountId = :accountId AND syncGen != :keepGen")
    suspend fun deleteStale(accountId: String, keepGen: Long): Int
}

@Dao
interface VodStreamDao {
    @Query("SELECT * FROM vod_streams WHERE accountId = :accountId AND categoryId = :categoryId ORDER BY sortIndex")
    fun observeByCategory(accountId: String, categoryId: String): Flow<List<VodStreamEntity>>

    @Query("SELECT * FROM vod_streams WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun get(accountId: String, streamId: Long): VodStreamEntity?

    @Query("SELECT * FROM vod_streams WHERE accountId = :accountId AND streamId IN (:ids)")
    suspend fun getByIds(accountId: String, ids: List<Long>): List<VodStreamEntity>

    /** Newest films in [categoryIds], for a genre list (TODO 43). */
    @Query("SELECT * FROM vod_streams WHERE accountId = :accountId AND categoryId IN (:categoryIds) ORDER BY addedEpochSec DESC LIMIT :limit")
    suspend fun newestIn(accountId: String, categoryIds: List<String>, limit: Int): List<VodStreamEntity>

    /**
     * As [newestIn], for a few categories that are a small part of the catalog (sport): "+ 0" stops
     * SQLite walking every film by date to find theirs, so it reads them by category and sorts those.
     */
    @Query("SELECT * FROM vod_streams WHERE accountId = :accountId AND categoryId IN (:categoryIds) ORDER BY addedEpochSec + 0 DESC LIMIT :limit")
    suspend fun newestInFew(accountId: String, categoryIds: List<String>, limit: Int): List<VodStreamEntity>

    /** Candidates for the other copies of a title; the caller checks each one's title key. */
    @Query("SELECT * FROM vod_streams INDEXED BY index_vod_streams_accountId_normalizedName_sortIndex WHERE accountId = :accountId AND normalizedName LIKE :pattern ORDER BY sortIndex LIMIT :limit")
    suspend fun findByNormalizedName(accountId: String, pattern: String, limit: Int): List<VodStreamEntity>

    /** Every copy of a title, by its key (TitleDedupe.key). */
    @Query("SELECT * FROM vod_streams WHERE accountId = :accountId AND titleKey = :key ORDER BY sortIndex LIMIT :limit")
    suspend fun findByTitleKey(accountId: String, key: String, limit: Int): List<VodStreamEntity>

    /** Rows not keyed yet (from before version 13), to key them. */
    @Query("SELECT streamId AS id, name FROM vod_streams WHERE accountId = :accountId AND titleKey = '' LIMIT :limit")
    suspend fun unkeyed(accountId: String, limit: Int): List<IdAndName>

    @Query("UPDATE vod_streams SET titleKey = :key WHERE accountId = :accountId AND streamId = :id")
    suspend fun setTitleKey(accountId: String, id: Long, key: String)

    @Query("SELECT COUNT(*) FROM vod_streams WHERE accountId = :accountId")
    fun observeCount(accountId: String): Flow<Int>

    /** Newest first, by the provider's "added" date. Scans the table: fine for the home page. */
    @Query("SELECT * FROM vod_streams WHERE accountId = :accountId AND addedEpochSec IS NOT NULL ORDER BY addedEpochSec DESC LIMIT :limit")
    fun observeRecent(accountId: String, limit: Int): Flow<List<VodStreamEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<VodStreamEntity>)

    @Query("DELETE FROM vod_streams WHERE accountId = :accountId AND syncGen != :keepGen")
    suspend fun deleteStale(accountId: String, keepGen: Long): Int
}

@Dao
interface EpgDao {
    @Insert
    suspend fun insertAll(items: List<EpgProgrammeEntity>)

    /** Programmes not yet over whose title contains the pattern, soonest first (LIKE ignores ASCII case). */
    @Query(
        "SELECT * FROM epg_programmes WHERE accountId = :accountId AND stopEpochMs > :fromMs AND startEpochMs < :toMs " +
            "AND title LIKE :pattern ORDER BY startEpochMs LIMIT :limit",
    )
    suspend fun searchTitles(accountId: String, pattern: String, fromMs: Long, toMs: Long, limit: Int): List<EpgProgrammeEntity>

    /** Channels that show the given guide channels. */
    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND epgChannelId IN (:guideIds) ORDER BY sortIndex")
    suspend fun channelsForGuideIds(accountId: String, guideIds: List<String>): List<LiveStreamEntity>

    @Query("DELETE FROM epg_programmes WHERE accountId = :accountId")
    suspend fun clear(accountId: String)

    @Query(
        "SELECT * FROM epg_programmes WHERE accountId = :accountId AND channelId = :channelId " +
            "AND stopEpochMs > :fromMs AND startEpochMs < :toMs ORDER BY startEpochMs",
    )
    fun observeProgrammes(accountId: String, channelId: String, fromMs: Long, toMs: Long): Flow<List<EpgProgrammeEntity>>

    /** Programmes of several channels overlapping [fromMs, toMs). Keep [channelIds] under 900 (SQLite limit). */
    @Query(
        "SELECT * FROM epg_programmes WHERE accountId = :accountId AND channelId IN (:channelIds) " +
            "AND stopEpochMs > :fromMs AND startEpochMs < :toMs ORDER BY channelId, startEpochMs",
    )
    fun observeForChannels(accountId: String, channelIds: List<String>, fromMs: Long, toMs: Long): Flow<List<EpgProgrammeEntity>>

    @Query("SELECT COUNT(*) FROM epg_programmes WHERE accountId = :accountId")
    suspend fun count(accountId: String): Int

    @Query("SELECT DISTINCT epgChannelId FROM live_streams WHERE accountId = :accountId AND categoryId IN (:categoryIds) AND epgChannelId IS NOT NULL AND epgChannelId != ''")
    suspend fun epgIdsInCategories(accountId: String, categoryIds: List<String>): List<String>

    /**
     * Channels in these categories that the provider didn't link to the guide, including those
     * whose guide id came from an automatic match (so matching can renew or drop it).
     */
    @Query(
        "SELECT l.streamId AS streamId, l.name AS name FROM live_streams l " +
            "LEFT JOIN guide_matches g ON g.accountId = l.accountId AND g.streamId = l.streamId " +
            "WHERE l.accountId = :accountId AND l.categoryId IN (:categoryIds) " +
            "AND (l.epgChannelId IS NULL OR l.epgChannelId = '' OR (g.manual = 0 AND l.epgChannelId = g.guideId))",
    )
    suspend fun withoutGuideId(accountId: String, categoryIds: List<String>): List<StreamName>

    /** Gives a channel a guide id (from a match) while the provider's own is empty. */
    @Query("UPDATE live_streams SET epgChannelId = :guideId WHERE accountId = :accountId AND streamId = :streamId AND (epgChannelId IS NULL OR epgChannelId = '' OR epgChannelId = :previous)")
    suspend fun setMatchedGuideId(accountId: String, streamId: Long, guideId: String, previous: String)

    /** Removes a guide id that came from a match that no longer holds. */
    @Query("UPDATE live_streams SET epgChannelId = NULL WHERE accountId = :accountId AND streamId = :streamId AND epgChannelId = :previous")
    suspend fun clearMatchedGuideId(accountId: String, streamId: Long, previous: String)
}

data class StreamName(val streamId: Long, val name: String)

@Dao
interface GuideMatchDao {
    @Query("SELECT * FROM guide_matches WHERE accountId = :accountId")
    suspend fun getAll(accountId: String): List<GuideMatchEntity>

    @Upsert
    suspend fun upsertAll(items: List<GuideMatchEntity>)

    @Query("DELETE FROM guide_matches WHERE accountId = :accountId AND manual = 0")
    suspend fun deleteAutomatic(accountId: String)

    @Query("SELECT * FROM guide_matches WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun get(accountId: String, streamId: Long): GuideMatchEntity?

    @Query("DELETE FROM guide_matches WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun delete(accountId: String, streamId: Long)

    /** Sets a channel's guide id whatever it was: for links chosen by hand. */
    @Query("UPDATE live_streams SET epgChannelId = :guideId WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun forceGuideId(accountId: String, streamId: Long, guideId: String?)

    @Query("SELECT epgChannelId FROM live_streams WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun currentGuideId(accountId: String, streamId: Long): String?

    // ---- The feed's channel list ----

    @Query("DELETE FROM guide_feed_channels WHERE accountId = :accountId")
    suspend fun clearFeedChannels(accountId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeedChannels(items: List<GuideFeedChannelEntity>)

    @Query(
        "SELECT * FROM guide_feed_channels WHERE accountId = :accountId AND (displayName LIKE :pattern ESCAPE '\\' OR guideId LIKE :pattern ESCAPE '\\') " +
            "ORDER BY displayName COLLATE NOCASE LIMIT :limit",
    )
    suspend fun searchFeedChannels(accountId: String, pattern: String, limit: Int): List<GuideFeedChannelEntity>

    @Query("SELECT * FROM guide_feed_channels WHERE accountId = :accountId AND guideId = :guideId")
    suspend fun feedChannel(accountId: String, guideId: String): GuideFeedChannelEntity?

    @Query("SELECT COUNT(*) FROM guide_feed_channels WHERE accountId = :accountId")
    suspend fun feedChannelCount(accountId: String): Int
}

@Dao
interface ChannelFailureDao {
    @Query("SELECT streamId FROM channel_failures WHERE accountId = :accountId AND failedAtEpochMs >= :sinceMs")
    fun observeIdsSince(accountId: String, sinceMs: Long): Flow<List<Long>>

    @Upsert
    suspend fun upsert(item: ChannelFailureEntity)

    @Query("DELETE FROM channel_failures WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun delete(accountId: String, streamId: Long)

    @Query("DELETE FROM channel_failures WHERE accountId = :accountId AND failedAtEpochMs < :beforeMs")
    suspend fun deleteOlderThan(accountId: String, beforeMs: Long)
}

@Dao
interface WatchedEpisodeDao {
    @Query("SELECT episodeId FROM watched_episodes WHERE accountId = :accountId")
    fun observeIds(accountId: String): Flow<List<Long>>

    @Upsert
    suspend fun upsert(item: WatchedEpisodeEntity)

    @Query("DELETE FROM watched_episodes WHERE accountId = :accountId AND episodeId = :episodeId")
    suspend fun delete(accountId: String, episodeId: Long)
}

@Dao
interface WatchedMovieDao {
    @Query("SELECT movieId FROM watched_movies WHERE accountId = :accountId")
    fun observeIds(accountId: String): Flow<List<Long>>

    @Upsert
    suspend fun upsert(item: WatchedMovieEntity)

    @Query("DELETE FROM watched_movies WHERE accountId = :accountId AND movieId = :movieId")
    suspend fun delete(accountId: String, movieId: Long)
}

/** Favourites, joined to the catalog so a favourite that left the provider's catalog just disappears. */
@Dao
interface FavoriteDao {
    // [libraryId]: whose favourites (the account id for Household, "<account>#p<n>" for a profile, TODO 10).
    @Query(
        "SELECT l.* FROM live_streams l JOIN favorites f " +
            "ON f.accountId = :libraryId AND f.contentId = l.streamId AND f.contentType = 'LIVE' " +
            "WHERE l.accountId = :accountId ORDER BY f.sortIndex, f.addedAtEpochMs DESC",
    )
    fun observeChannels(accountId: String, libraryId: String): Flow<List<LiveStreamEntity>>

    @Query(
        "SELECT v.* FROM vod_streams v JOIN favorites f " +
            "ON f.accountId = :libraryId AND f.contentId = v.streamId AND f.contentType = 'MOVIE' " +
            "WHERE v.accountId = :accountId ORDER BY f.sortIndex, f.addedAtEpochMs DESC",
    )
    fun observeMovies(accountId: String, libraryId: String): Flow<List<VodStreamEntity>>

    @Query(
        "SELECT l.* FROM live_streams l JOIN favorites f " +
            "ON f.accountId = :libraryId AND f.contentId = l.streamId AND f.contentType = 'LIVE' " +
            "WHERE l.accountId = :accountId ORDER BY f.sortIndex, f.addedAtEpochMs DESC",
    )
    suspend fun getChannels(accountId: String, libraryId: String): List<LiveStreamEntity>

    /** Guide ids of every profile's favourite channels, so the guide keeps their programmes. */
    @Query(
        "SELECT DISTINCT l.epgChannelId FROM live_streams l JOIN favorites f " +
            "ON (f.accountId = :accountId OR f.accountId LIKE :accountId || '#p%') AND f.contentId = l.streamId AND f.contentType = 'LIVE' " +
            "WHERE l.accountId = :accountId AND l.epgChannelId IS NOT NULL AND l.epgChannelId != ''",
    )
    suspend fun epgIdsOfAnyProfile(accountId: String): List<String>

    /** Ids of all favourites of one type, for showing stars in lists. */
    @Query("SELECT contentId FROM favorites WHERE accountId = :accountId AND contentType = :contentType")
    fun observeIds(accountId: String, contentType: String): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: FavoriteEntity)

    /** Every favourite of one type in the user's order, including ones the catalogue no longer has. */
    @Query("SELECT contentId FROM favorites WHERE accountId = :accountId AND contentType = :contentType ORDER BY sortIndex, addedAtEpochMs DESC")
    suspend fun idsInOrder(accountId: String, contentType: String): List<Long>

    /** The next free place at the end of one type's favourites. */
    @Query("SELECT COALESCE(MAX(sortIndex), -1) + 1 FROM favorites WHERE accountId = :accountId AND contentType = :contentType")
    suspend fun nextSortIndex(accountId: String, contentType: String): Int

    @Query("SELECT * FROM favorites WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun get(accountId: String, contentType: String, contentId: Long): FavoriteEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId)")
    suspend fun exists(accountId: String, contentType: String, contentId: Long): Boolean

    /** Moves every favourite from place [from] on one place later, to make room. */
    @Query("UPDATE favorites SET sortIndex = sortIndex + 1 WHERE accountId = :accountId AND contentType = :contentType AND sortIndex >= :from")
    suspend fun makeRoomAt(accountId: String, contentType: String, from: Int)

    @Query("UPDATE favorites SET sortIndex = :sortIndex WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun setSortIndex(accountId: String, contentType: String, contentId: Long, sortIndex: Int)

    @Query("DELETE FROM favorites WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun delete(accountId: String, contentType: String, contentId: Long): Int
}

/** A movie with its saved resume point. */
data class VodWithPosition(
    @Embedded val vod: VodStreamEntity,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long,
)

@Dao
interface PlaybackPositionDao {
    @Query(
        "SELECT v.*, p.positionMs, p.durationMs, p.updatedAtEpochMs FROM vod_streams v JOIN playback_positions p " +
            "ON p.accountId = :libraryId AND p.contentId = v.streamId AND p.contentType = 'MOVIE' " +
            "WHERE v.accountId = :accountId ORDER BY p.updatedAtEpochMs DESC LIMIT :limit",
    )
    fun observeMovies(accountId: String, libraryId: String, limit: Int): Flow<List<VodWithPosition>>

    @Query("SELECT * FROM playback_positions WHERE accountId = :accountId AND contentType = :contentType")
    fun observeAll(accountId: String, contentType: String): Flow<List<PlaybackPositionEntity>>

    @Query("SELECT * FROM playback_positions WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun get(accountId: String, contentType: String, contentId: Long): PlaybackPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PlaybackPositionEntity)

    @Query("DELETE FROM playback_positions WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun delete(accountId: String, contentType: String, contentId: Long)
}

// ---- Added in schema version 2 ----

@Dao
interface SeriesDao {
    @Query("SELECT * FROM series WHERE accountId = :accountId AND categoryId = :categoryId ORDER BY sortIndex")
    fun observeByCategory(accountId: String, categoryId: String): Flow<List<SeriesEntity>>

    @Query("SELECT * FROM series WHERE accountId = :accountId AND seriesId = :seriesId")
    suspend fun get(accountId: String, seriesId: Long): SeriesEntity?

    /** Every show's category and genre string, for the genre lists (TODO 43). */
    @Query("SELECT seriesId, categoryId, genre, lastModifiedEpochSec FROM series WHERE accountId = :accountId AND categoryId IN (:categoryIds)")
    suspend fun genreRows(accountId: String, categoryIds: List<String>): List<SeriesGenreRow>

    @Query("SELECT * FROM series WHERE accountId = :accountId AND seriesId IN (:ids)")
    suspend fun getByIds(accountId: String, ids: List<Long>): List<SeriesEntity>

    /** Most recently updated first (new episodes count), by the provider's "last modified" date. */
    @Query("SELECT * FROM series WHERE accountId = :accountId AND lastModifiedEpochSec IS NOT NULL ORDER BY lastModifiedEpochSec DESC LIMIT :limit")
    fun observeRecent(accountId: String, limit: Int): Flow<List<SeriesEntity>>

    @Query(
        "SELECT s.* FROM series s JOIN favorites f " +
            "ON f.accountId = :libraryId AND f.contentId = s.seriesId AND f.contentType = 'SERIES' " +
            "WHERE s.accountId = :accountId ORDER BY f.sortIndex, f.addedAtEpochMs DESC",
    )
    fun observeFavorites(accountId: String, libraryId: String): Flow<List<SeriesEntity>>

    @Query(
        "SELECT s.* FROM series s JOIN series_progress p ON p.accountId = :libraryId AND p.seriesId = s.seriesId " +
            "WHERE s.accountId = :accountId ORDER BY p.updatedAtEpochMs DESC LIMIT :limit",
    )
    fun observeInProgress(accountId: String, libraryId: String, limit: Int): Flow<List<SeriesEntity>>

    @Query("SELECT COUNT(*) FROM series WHERE accountId = :accountId")
    fun observeCount(accountId: String): Flow<Int>

    /** Candidates for the other copies of a show; the caller checks each one's title key. */
    @Query("SELECT * FROM series INDEXED BY index_series_accountId_normalizedName_sortIndex WHERE accountId = :accountId AND normalizedName LIKE :pattern ORDER BY sortIndex LIMIT :limit")
    suspend fun findByNormalizedName(accountId: String, pattern: String, limit: Int): List<SeriesEntity>

    /** Every copy of a show, by its key (TitleDedupe.key). */
    @Query("SELECT * FROM series WHERE accountId = :accountId AND titleKey = :key ORDER BY sortIndex LIMIT :limit")
    suspend fun findByTitleKey(accountId: String, key: String, limit: Int): List<SeriesEntity>

    /** Rows not keyed yet (from before version 13), to key them. */
    @Query("SELECT seriesId AS id, name FROM series WHERE accountId = :accountId AND titleKey = '' LIMIT :limit")
    suspend fun unkeyed(accountId: String, limit: Int): List<IdAndName>

    @Query("UPDATE series SET titleKey = :key WHERE accountId = :accountId AND seriesId = :id")
    suspend fun setTitleKey(accountId: String, id: Long, key: String)

    @Query(
        "SELECT * FROM series INDEXED BY index_series_accountId_normalizedName_sortIndex WHERE accountId = :accountId AND normalizedName LIKE :pattern " +
            "ORDER BY (normalizedName LIKE :prefix OR normalizedName LIKE :wordStart) DESC, sortIndex LIMIT :limit",
    )
    suspend fun search(accountId: String, pattern: String, prefix: String, wordStart: String, limit: Int): List<SeriesEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SeriesEntity>)

    @Query("DELETE FROM series WHERE accountId = :accountId AND syncGen != :keepGen")
    suspend fun deleteStale(accountId: String, keepGen: Long): Int
}

@Dao
interface SeriesProgressDao {
    @Query("SELECT * FROM series_progress WHERE accountId = :accountId")
    fun observeAll(accountId: String): Flow<List<SeriesProgressEntity>>

    @Query("SELECT * FROM series_progress WHERE accountId = :accountId AND seriesId = :seriesId")
    fun observe(accountId: String, seriesId: Long): Flow<SeriesProgressEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SeriesProgressEntity)

    @Query("DELETE FROM series_progress WHERE accountId = :accountId AND seriesId = :seriesId")
    suspend fun delete(accountId: String, seriesId: Long)
}

@Dao
interface SeriesEpisodeCountDao {
    @Query("SELECT * FROM series_episode_counts WHERE accountId = :accountId AND seriesId = :seriesId")
    suspend fun get(accountId: String, seriesId: Long): SeriesEpisodeCountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SeriesEpisodeCountEntity)

    /** Series anyone (any profile) is watching or has in Favourites, most recently watched first, with what is known of them. */
    @Query(
        "SELECT s.seriesId, s.lastModifiedEpochSec, c.seenCount, c.latestCount, c.checkedLastModified FROM series s " +
            "LEFT JOIN series_episode_counts c ON c.accountId = s.accountId AND c.seriesId = s.seriesId " +
            "WHERE s.accountId = :accountId AND (" +
            "s.seriesId IN (SELECT seriesId FROM series_progress WHERE (accountId = :accountId OR accountId LIKE :accountId || '#p%')) OR " +
            "s.seriesId IN (SELECT contentId FROM favorites WHERE (accountId = :accountId OR accountId LIKE :accountId || '#p%') AND contentType = 'SERIES')) " +
            "ORDER BY (SELECT MAX(updatedAtEpochMs) FROM series_progress p WHERE (p.accountId = :accountId OR p.accountId LIKE :accountId || '#p%') AND p.seriesId = s.seriesId) DESC",
    )
    suspend fun toCheck(accountId: String): List<SeriesToCheck>

    /**
     * The profile's ([libraryId]) watched or favourite series with more episodes than when last
     * opened, most recently updated first.
     */
    @Query(
        "SELECT s.* FROM series s JOIN series_episode_counts c ON c.accountId = s.accountId AND c.seriesId = s.seriesId " +
            "WHERE s.accountId = :accountId AND c.latestCount > c.seenCount AND (" +
            "s.seriesId IN (SELECT seriesId FROM series_progress WHERE accountId = :libraryId) OR " +
            "s.seriesId IN (SELECT contentId FROM favorites WHERE accountId = :libraryId AND contentType = 'SERIES')) " +
            "ORDER BY s.lastModifiedEpochSec DESC",
    )
    fun observeWithNew(accountId: String, libraryId: String): Flow<List<SeriesEntity>>
}

/** Search over the catalog by normalised name. Prefix matches rank first. */
@Dao
interface SearchDao {
    // Name searches go through each table's (accountId, normalizedName, sortIndex) index: LIKE
    // '%…%' still reads every name, but from the narrow index rather than whole rows (shows
    // carry their plots), and only the matches' rows are read. INDEXED BY because the planner
    // would otherwise pick another index that starts with accountId.
    @Query(
        "SELECT * FROM live_streams INDEXED BY index_live_streams_accountId_normalizedName_sortIndex WHERE accountId = :accountId AND normalizedName LIKE :pattern " +
            "ORDER BY (normalizedName LIKE :prefix OR normalizedName LIKE :wordStart) DESC, sortIndex LIMIT :limit",
    )
    suspend fun channels(accountId: String, pattern: String, prefix: String, wordStart: String, limit: Int): List<LiveStreamEntity>

    @Query(
        "SELECT * FROM vod_streams INDEXED BY index_vod_streams_accountId_normalizedName_sortIndex WHERE accountId = :accountId AND normalizedName LIKE :pattern " +
            "ORDER BY (normalizedName LIKE :prefix OR normalizedName LIKE :wordStart) DESC, sortIndex LIMIT :limit",
    )
    suspend fun movies(accountId: String, pattern: String, prefix: String, wordStart: String, limit: Int): List<VodStreamEntity>
}

/** The user's own channel lists and their channels. */
@Dao
interface ChannelListDao {
    @Query(
        "SELECT c.listId, c.name, (SELECT COUNT(*) FROM channel_list_items i WHERE i.listId = c.listId) AS channelCount " +
            "FROM channel_lists c WHERE c.accountId = :accountId ORDER BY c.sortIndex, c.listId",
    )
    fun observeLists(accountId: String): Flow<List<ChannelListRow>>

    @Query("SELECT * FROM channel_lists WHERE accountId = :accountId ORDER BY sortIndex, listId")
    suspend fun getLists(accountId: String): List<ChannelListEntity>

    @Insert
    suspend fun insertList(list: ChannelListEntity): Long

    @Query("UPDATE channel_lists SET name = :name WHERE accountId = :accountId AND listId = :listId")
    suspend fun rename(accountId: String, listId: Long, name: String)

    @Query("UPDATE channel_lists SET sortIndex = :sortIndex WHERE accountId = :accountId AND listId = :listId")
    suspend fun setListSortIndex(accountId: String, listId: Long, sortIndex: Int)

    @Query("DELETE FROM channel_lists WHERE accountId = :accountId AND listId = :listId")
    suspend fun deleteList(accountId: String, listId: Long)

    @Query("DELETE FROM channel_list_items WHERE accountId = :accountId AND listId = :listId")
    suspend fun deleteItems(accountId: String, listId: Long)

    @Query(
        "SELECT l.* FROM live_streams l JOIN channel_list_items i ON i.accountId = :libraryId AND i.streamId = l.streamId " +
            "WHERE l.accountId = :accountId AND i.listId = :listId ORDER BY i.sortIndex",
    )
    fun observeChannels(accountId: String, libraryId: String, listId: Long): Flow<List<LiveStreamEntity>>

    @Query(
        "SELECT l.* FROM live_streams l JOIN channel_list_items i ON i.accountId = :libraryId AND i.streamId = l.streamId " +
            "WHERE l.accountId = :accountId AND i.listId = :listId ORDER BY i.sortIndex",
    )
    suspend fun getChannels(accountId: String, libraryId: String, listId: Long): List<LiveStreamEntity>

    /** Guide ids of every channel in any profile's lists, so the guide keeps their programmes. */
    @Query(
        "SELECT DISTINCT l.epgChannelId FROM live_streams l JOIN channel_list_items i ON (i.accountId = :accountId OR i.accountId LIKE :accountId || '#p%') AND i.streamId = l.streamId " +
            "WHERE l.accountId = :accountId AND l.epgChannelId IS NOT NULL AND l.epgChannelId != ''",
    )
    suspend fun epgIdsInLists(accountId: String): List<String>

    @Query("SELECT listId FROM channel_list_items WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun listsContaining(accountId: String, streamId: Long): List<Long>

    /** Every channel in list [listId] in order, including ones the catalogue no longer has. */
    @Query("SELECT streamId FROM channel_list_items WHERE listId = :listId ORDER BY sortIndex")
    suspend fun itemIdsInOrder(listId: Long): List<Long>

    @Query("SELECT COALESCE(MAX(sortIndex), -1) + 1 FROM channel_list_items WHERE listId = :listId")
    suspend fun nextItemIndex(listId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertItem(item: ChannelListItemEntity)

    @Query("DELETE FROM channel_list_items WHERE accountId = :accountId AND listId = :listId AND streamId = :streamId")
    suspend fun deleteItem(accountId: String, listId: Long, streamId: Long)

    @Query("UPDATE channel_list_items SET sortIndex = :sortIndex WHERE listId = :listId AND streamId = :streamId")
    suspend fun setItemSortIndex(listId: Long, streamId: Long, sortIndex: Int)
}

/** A channel list with how many channels it holds. */
data class ChannelListRow(val listId: Long, val name: String, val channelCount: Int)

/** A channel's name and category, without the rest of the row. */
/** A guide id and how many days its catch-up channel keeps. */
data class ArchiveGuideRow(val guideId: String, val days: Int)

data class ChannelNameRow(val streamId: Long, val categoryId: String?, val name: String, val num: Int?)

/** A show's category and genre string, without the rest of the row. */
data class SeriesGenreRow(val seriesId: Long, val categoryId: String?, val genre: String?, val lastModifiedEpochSec: Long?)

/** A film to look up on TMDB. */
data class MovieToLookUp(val streamId: Long, val name: String, val year: Int?)

/** A film row with its TMDB genres, if looked up. */
data class FilmGenreRow(val streamId: Long, val categoryId: String?, val addedEpochSec: Long?, val genres: String?, val popularity: Double?)

@Dao
interface MovieGenreDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MovieGenreEntity>)

    /**
     * Newest films in [categoryIds] not looked up yet, looked up before TMDB ids were kept, or with
     * no match last checked before [retryBefore].
     */
    @Query(
        "SELECT v.streamId, v.name, v.year FROM vod_streams v LEFT JOIN movie_genres g ON g.accountId = v.accountId AND g.streamId = v.streamId " +
            "WHERE v.accountId = :accountId AND (g.streamId IS NULL OR g.tmdbId IS NULL OR (g.genres = '' AND g.checkedAtEpochMs < :retryBefore)) " +
            "AND v.categoryId IN (:categoryIds) ORDER BY v.addedEpochSec DESC LIMIT :limit",
    )
    suspend fun toLookUp(accountId: String, categoryIds: List<String>, limit: Int, retryBefore: Long): List<MovieToLookUp>

    /**
     * Every film's category, date added, TMDB genres and popularity, a page at a time in id order
     * (after [after]), for the film genre index: a handful of narrow columns, so the whole catalog
     * streams through in a few MB.
     */
    @Query(
        "SELECT v.streamId AS streamId, v.categoryId AS categoryId, v.addedEpochSec AS addedEpochSec, g.genres AS genres, g.popularity AS popularity " +
            "FROM vod_streams v LEFT JOIN movie_genres g ON g.accountId = v.accountId AND g.streamId = v.streamId " +
            "WHERE v.accountId = :accountId AND v.streamId > :after ORDER BY v.streamId LIMIT :limit",
    )
    suspend fun genreScan(accountId: String, after: Long, limit: Int): List<FilmGenreRow>

    /**
     * A fingerprint of what [genreScan] reads: changes when films come or go, move category or
     * change date, or their TMDB genres or popularity change. Aggregates only, so it's quick: each
     * film column is summed on its own, so SQLite reads an index for it rather than every film.
     */
    @Query(
        "SELECT (SELECT COUNT(*) || ':' || IFNULL(MAX(streamId), 0) || ':' || TOTAL(streamId) FROM vod_streams WHERE accountId = :accountId) || ':' || " +
            "(SELECT TOTAL(addedEpochSec) FROM vod_streams WHERE accountId = :accountId) || ':' || " +
            "(SELECT TOTAL(CAST(categoryId AS INTEGER)) FROM vod_streams WHERE accountId = :accountId) || '/' || " +
            "(SELECT COUNT(*) || ':' || IFNULL(MAX(checkedAtEpochMs), 0) || ':' || TOTAL(popularity) || ':' || TOTAL(LENGTH(genres)) " +
            "FROM movie_genres WHERE accountId = :accountId)",
    )
    suspend fun genreScanSignature(accountId: String): String

    /** Every copy of the films surely matched to any of [tmdbIds]. */
    @Query(
        "SELECT v.*, g.tmdbId AS tmdbId FROM vod_streams v JOIN movie_genres g ON g.accountId = v.accountId AND g.streamId = v.streamId " +
            "WHERE v.accountId = :accountId AND g.tmdbId IN (:tmdbIds)",
    )
    suspend fun withTmdbIdsFull(accountId: String, tmdbIds: List<Long>): List<VodWithTmdb>

    /** How many films are surely matched to any of [tmdbIds]; updates as lookups add more. */
    @Query("SELECT COUNT(*) FROM movie_genres WHERE accountId = :accountId AND tmdbId IN (:tmdbIds)")
    fun observeCountWithTmdbIds(accountId: String, tmdbIds: List<Long>): Flow<Int>

    /** TMDB's id for a film, when the match was sure. */
    @Query("SELECT tmdbId FROM movie_genres WHERE accountId = :accountId AND streamId = :streamId AND tmdbId > 0")
    suspend fun tmdbId(accountId: String, streamId: Long): Long?

    /** The films TMDB's [tmdbId] was surely matched to (every copy). */
    @Query("SELECT streamId FROM movie_genres WHERE accountId = :accountId AND tmdbId = :tmdbId")
    suspend fun streamsWithTmdbId(accountId: String, tmdbId: Long): List<Long>

    @Query("SELECT streamId AS id, popularity FROM movie_genres WHERE accountId = :accountId AND popularity IS NOT NULL")
    suspend fun popularity(accountId: String): List<IdPopularity>

    /** TMDB ids of surely matched films whose popularity was last checked before [before], oldest first. */
    @Query("SELECT tmdbId FROM movie_genres WHERE accountId = :accountId AND tmdbId > 0 AND checkedAtEpochMs < :before GROUP BY tmdbId ORDER BY MIN(checkedAtEpochMs) LIMIT :limit")
    suspend fun staleTmdbIds(accountId: String, before: Long, limit: Int): List<Long>

    /** Stores a film's new popularity on every copy matched to it. */
    @Query("UPDATE movie_genres SET popularity = :popularity, checkedAtEpochMs = :atMs WHERE accountId = :accountId AND tmdbId = :tmdbId")
    suspend fun setPopularity(accountId: String, tmdbId: Long, popularity: Double?, atMs: Long)

    /** The distinct genre sets found so far: which genres have films. */
    @Query("SELECT DISTINCT genres FROM movie_genres WHERE accountId = :accountId AND genres != ''")
    fun observeGenreSets(accountId: String): Flow<List<String>>
}

/** A film's or show's id with its TMDB popularity. */
data class IdPopularity(val id: Long, val popularity: Double)

/** A film row with its TMDB id. */
data class VodWithTmdb(@androidx.room.Embedded val vod: VodStreamEntity, val tmdbId: Long)

/** A show row with its TMDB id. */
data class SeriesWithTmdb(@androidx.room.Embedded val series: SeriesEntity, val tmdbId: Long)

/** A show to look up on TMDB. */
data class SeriesToLookUp(val seriesId: Long, val name: String, val year: Int?)

@Dao
interface SeriesTmdbDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SeriesTmdbEntity>)

    /** Most recently updated shows in [categoryIds] not looked up yet, or with no sure match last checked before [retryBefore]. */
    @Query(
        "SELECT s.seriesId, s.name, s.year FROM series s LEFT JOIN series_tmdb t ON t.accountId = s.accountId AND t.seriesId = s.seriesId " +
            "WHERE s.accountId = :accountId AND (t.seriesId IS NULL OR (t.tmdbId = 0 AND t.checkedAtEpochMs < :retryBefore)) " +
            "AND s.categoryId IN (:categoryIds) ORDER BY s.lastModifiedEpochSec DESC LIMIT :limit",
    )
    suspend fun toLookUp(accountId: String, categoryIds: List<String>, limit: Int, retryBefore: Long): List<SeriesToLookUp>

    @Query("SELECT tmdbId FROM series_tmdb WHERE accountId = :accountId AND seriesId = :seriesId AND tmdbId > 0")
    suspend fun tmdbId(accountId: String, seriesId: Long): Long?

    @Query("SELECT seriesId FROM series_tmdb WHERE accountId = :accountId AND tmdbId = :tmdbId")
    suspend fun seriesWithTmdbId(accountId: String, tmdbId: Long): List<Long>

    /** Every copy of the shows surely matched to any of [tmdbIds]. */
    @Query(
        "SELECT s.*, t.tmdbId AS tmdbId FROM series s JOIN series_tmdb t ON t.accountId = s.accountId AND t.seriesId = s.seriesId " +
            "WHERE s.accountId = :accountId AND t.tmdbId IN (:tmdbIds)",
    )
    suspend fun withTmdbIdsFull(accountId: String, tmdbIds: List<Long>): List<SeriesWithTmdb>

    @Query("SELECT COUNT(*) FROM series_tmdb WHERE accountId = :accountId AND tmdbId IN (:tmdbIds)")
    fun observeCountWithTmdbIds(accountId: String, tmdbIds: List<Long>): Flow<Int>

    @Query("SELECT seriesId AS id, popularity FROM series_tmdb WHERE accountId = :accountId AND popularity IS NOT NULL")
    suspend fun popularity(accountId: String): List<IdPopularity>

    @Query("SELECT tmdbId FROM series_tmdb WHERE accountId = :accountId AND tmdbId > 0 AND checkedAtEpochMs < :before GROUP BY tmdbId ORDER BY MIN(checkedAtEpochMs) LIMIT :limit")
    suspend fun staleTmdbIds(accountId: String, before: Long, limit: Int): List<Long>

    @Query("UPDATE series_tmdb SET popularity = :popularity, checkedAtEpochMs = :atMs WHERE accountId = :accountId AND tmdbId = :tmdbId")
    suspend fun setPopularity(accountId: String, tmdbId: Long, popularity: Double?, atMs: Long)
}

/** Clears one profile's own rows (TODO 10): [libraryId] is "<account>#p<n>", never a plain account id. */
@Dao
interface ProfileDao {
    @Query("DELETE FROM favorites WHERE accountId = :libraryId")
    suspend fun deleteFavorites(libraryId: String)

    @Query("DELETE FROM playback_positions WHERE accountId = :libraryId")
    suspend fun deletePositions(libraryId: String)

    @Query("DELETE FROM series_progress WHERE accountId = :libraryId")
    suspend fun deleteSeriesProgress(libraryId: String)

    @Query("DELETE FROM watched_episodes WHERE accountId = :libraryId")
    suspend fun deleteWatched(libraryId: String)

    @Query("DELETE FROM watched_movies WHERE accountId = :libraryId")
    suspend fun deleteWatchedMovies(libraryId: String)

    @Query("DELETE FROM channel_list_items WHERE accountId = :libraryId")
    suspend fun deleteListItems(libraryId: String)

    @Query("DELETE FROM channel_lists WHERE accountId = :libraryId")
    suspend fun deleteLists(libraryId: String)
}

/** A film or show and its name, for keying rows. */
data class IdAndName(val id: Long, val name: String)
