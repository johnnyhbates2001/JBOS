package dev.jbos.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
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
    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND categoryId = :categoryId ORDER BY sortIndex")
    fun observeByCategory(accountId: String, categoryId: String): Flow<List<LiveStreamEntity>>

    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND categoryId = :categoryId ORDER BY sortIndex")
    suspend fun getByCategory(accountId: String, categoryId: String): List<LiveStreamEntity>

    @Query("SELECT * FROM live_streams WHERE accountId = :accountId AND streamId = :streamId")
    suspend fun get(accountId: String, streamId: Long): LiveStreamEntity?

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

    @Query("SELECT COUNT(*) FROM vod_streams WHERE accountId = :accountId")
    fun observeCount(accountId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<VodStreamEntity>)

    @Query("DELETE FROM vod_streams WHERE accountId = :accountId AND syncGen != :keepGen")
    suspend fun deleteStale(accountId: String, keepGen: Long): Int
}

@Dao
interface EpgDao {
    /** Blocking on purpose: called from the XMLTV parser callback on a background thread. */
    @Insert
    fun insertAllBlocking(items: List<EpgProgrammeEntity>)

    @Query("DELETE FROM epg_programmes WHERE accountId = :accountId")
    suspend fun clear(accountId: String)

    @Query(
        "SELECT * FROM epg_programmes WHERE accountId = :accountId AND channelId = :channelId " +
            "AND stopEpochMs > :fromMs AND startEpochMs < :toMs ORDER BY startEpochMs",
    )
    fun observeProgrammes(accountId: String, channelId: String, fromMs: Long, toMs: Long): Flow<List<EpgProgrammeEntity>>
}

/** Favourites, joined to the catalog so a favourite that left the provider's catalog just disappears. */
@Dao
interface FavoriteDao {
    @Query(
        "SELECT l.* FROM live_streams l JOIN favorites f " +
            "ON f.accountId = l.accountId AND f.contentId = l.streamId AND f.contentType = 'LIVE' " +
            "WHERE l.accountId = :accountId ORDER BY f.addedAtEpochMs DESC",
    )
    fun observeChannels(accountId: String): Flow<List<LiveStreamEntity>>

    @Query(
        "SELECT v.* FROM vod_streams v JOIN favorites f " +
            "ON f.accountId = v.accountId AND f.contentId = v.streamId AND f.contentType = 'MOVIE' " +
            "WHERE v.accountId = :accountId ORDER BY f.addedAtEpochMs DESC",
    )
    fun observeMovies(accountId: String): Flow<List<VodStreamEntity>>

    @Query(
        "SELECT l.* FROM live_streams l JOIN favorites f " +
            "ON f.accountId = l.accountId AND f.contentId = l.streamId AND f.contentType = 'LIVE' " +
            "WHERE l.accountId = :accountId ORDER BY f.addedAtEpochMs DESC",
    )
    suspend fun getChannels(accountId: String): List<LiveStreamEntity>

    /** Ids of all favourites of one type, for showing stars in lists. */
    @Query("SELECT contentId FROM favorites WHERE accountId = :accountId AND contentType = :contentType")
    fun observeIds(accountId: String, contentType: String): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun delete(accountId: String, contentType: String, contentId: Long): Int
}

/** A movie with its saved resume point. */
data class VodWithPosition(
    @Embedded val vod: VodStreamEntity,
    val positionMs: Long,
    val durationMs: Long,
)

@Dao
interface PlaybackPositionDao {
    @Query(
        "SELECT v.*, p.positionMs, p.durationMs FROM vod_streams v JOIN playback_positions p " +
            "ON p.accountId = v.accountId AND p.contentId = v.streamId AND p.contentType = 'MOVIE' " +
            "WHERE v.accountId = :accountId ORDER BY p.updatedAtEpochMs DESC LIMIT :limit",
    )
    fun observeMovies(accountId: String, limit: Int): Flow<List<VodWithPosition>>

    @Query("SELECT * FROM playback_positions WHERE accountId = :accountId AND contentType = :contentType")
    fun observeAll(accountId: String, contentType: String): Flow<List<PlaybackPositionEntity>>

    @Query("SELECT * FROM playback_positions WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun get(accountId: String, contentType: String, contentId: Long): PlaybackPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PlaybackPositionEntity)

    @Query("DELETE FROM playback_positions WHERE accountId = :accountId AND contentType = :contentType AND contentId = :contentId")
    suspend fun delete(accountId: String, contentType: String, contentId: Long)
}
