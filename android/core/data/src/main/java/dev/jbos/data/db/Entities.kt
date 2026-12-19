package dev.jbos.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Room tables. Every row is keyed by accountId (host:port/username) so several provider accounts
 * can live side by side later without a migration.
 *
 * syncGen: each sync writes rows tagged with a new generation number and then deletes rows from
 * older generations. A failed sync therefore leaves the previous catalog usable, and we avoid
 * holding one huge transaction open while downloading.
 */

@Entity(
    tableName = "categories",
    primaryKeys = ["accountId", "type", "categoryId"],
)
data class CategoryEntity(
    val accountId: String,
    /** ContentType name: LIVE / MOVIE / SERIES. */
    val type: String,
    val categoryId: String,
    val name: String,
    val parentId: String?,
    val sortIndex: Int,
    val syncGen: Long,
)

@Entity(
    tableName = "live_streams",
    primaryKeys = ["accountId", "streamId"],
    indices = [Index("accountId", "categoryId", "sortIndex"), Index("accountId", "epgChannelId")],
)
data class LiveStreamEntity(
    val accountId: String,
    val streamId: Long,
    val num: Int?,
    val name: String,
    /** Lower-case, accent-free name for search (Phase 2). */
    val normalizedName: String,
    val iconUrl: String?,
    val categoryId: String?,
    val epgChannelId: String?,
    val addedEpochSec: Long?,
    val hasArchive: Boolean,
    val sortIndex: Int,
    val syncGen: Long,
)

@Entity(
    tableName = "vod_streams",
    primaryKeys = ["accountId", "streamId"],
    indices = [Index("accountId", "categoryId", "sortIndex"), Index("accountId", "addedEpochSec")],
)
data class VodStreamEntity(
    val accountId: String,
    val streamId: Long,
    val name: String,
    val normalizedName: String,
    val iconUrl: String?,
    val categoryId: String?,
    val rating: Double?,
    val addedEpochSec: Long?,
    val year: Int?,
    val containerExtension: String?,
    val sortIndex: Int,
    val syncGen: Long,
)

// ---- Tables for later phases (created now so those phases need no migration to get started) ----

@Entity(tableName = "favorites", primaryKeys = ["accountId", "contentType", "contentId"])
data class FavoriteEntity(
    val accountId: String,
    val contentType: String,
    val contentId: Long,
    val addedAtEpochMs: Long,
)

/** Resume points for "continue watching". */
@Entity(tableName = "playback_positions", primaryKeys = ["accountId", "contentType", "contentId"])
data class PlaybackPositionEntity(
    val accountId: String,
    val contentType: String,
    val contentId: Long,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long,
)

@Entity(
    tableName = "epg_programmes",
    indices = [Index("accountId", "channelId", "startEpochMs")],
)
data class EpgProgrammeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: String,
    val channelId: String,
    val startEpochMs: Long,
    val stopEpochMs: Long,
    val title: String,
    val description: String?,
)
