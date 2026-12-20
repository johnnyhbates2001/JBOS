package dev.jbos.data.db

import androidx.room.Dao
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

    @Query(
        "SELECT * FROM epg_programmes WHERE accountId = :accountId AND channelId IN (:channelIds) " +
            "AND stopEpochMs > :fromMs AND startEpochMs < :toMs ORDER BY channelId, startEpochMs",
    )
    fun observeForChannels(accountId: String, channelIds: List<String>, fromMs: Long, toMs: Long): Flow<List<EpgProgrammeEntity>>

    @Query(
        "SELECT * FROM epg_programmes WHERE accountId = :accountId AND channelId = :channelId " +
            "AND stopEpochMs > :fromMs ORDER BY startEpochMs LIMIT :limit",
    )
    suspend fun upcoming(accountId: String, channelId: String, fromMs: Long, limit: Int): List<EpgProgrammeEntity>

    @Query("SELECT MAX(stopEpochMs) FROM epg_programmes WHERE accountId = :accountId AND channelId = :channelId")
    suspend fun coveredUntil(accountId: String, channelId: String): Long?

    @Insert
    suspend fun insertAll(items: List<EpgProgrammeEntity>)

    @Query("DELETE FROM epg_programmes WHERE accountId = :accountId AND channelId = :channelId")
    suspend fun deleteChannel(accountId: String, channelId: String)

    @Query("DELETE FROM epg_programmes WHERE stopEpochMs < :beforeMs")
    suspend fun deleteEndedBefore(beforeMs: Long): Int
}
