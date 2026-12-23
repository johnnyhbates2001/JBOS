package dev.jbos.data.db

import androidx.room.ColumnInfo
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
    indices = [Index("accountId", "categoryId", "sortIndex"), Index("accountId", "epgChannelId"), Index("accountId", "normalizedName", "sortIndex")],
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
    /** Catch-up: how many days back the provider keeps recordings (tv_archive_duration), 0 if none. */
    @ColumnInfo(defaultValue = "0") val archiveDays: Int = 0,
)

@Entity(
    tableName = "vod_streams",
    primaryKeys = ["accountId", "streamId"],
    indices = [Index("accountId", "categoryId", "sortIndex"), Index("accountId", "addedEpochSec"), Index("accountId", "titleKey"), Index("accountId", "normalizedName", "sortIndex")],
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
    /**
     * TitleDedupe.key of the name: equal for every copy of a title, so a film page finds its
     * other versions by lookup. Empty until the row is keyed (rows from before version 13).
     */
    @ColumnInfo(defaultValue = "") val titleKey: String = "",
)

// ---- Tables for later phases (created now so those phases need no migration to get started) ----

@Entity(tableName = "favorites", primaryKeys = ["accountId", "contentType", "contentId"])
data class FavoriteEntity(
    val accountId: String,
    val contentType: String,
    val contentId: Long,
    val addedAtEpochMs: Long,
    /** The user's order (lowest first). New favourites go to the end. */
    @ColumnInfo(defaultValue = "0") val sortIndex: Int = 0,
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

/** Live channels that failed to play, and when: greyed out (or hidden) until they play again or a week passes. */
@Entity(tableName = "channel_failures", primaryKeys = ["accountId", "streamId"])
data class ChannelFailureEntity(
    val accountId: String,
    val streamId: Long,
    val failedAtEpochMs: Long,
)

/** Films the user has watched (to the end, or marked by hand): the tick on their posters. */
@Entity(tableName = "watched_movies", primaryKeys = ["accountId", "movieId"])
data class WatchedMovieEntity(
    val accountId: String,
    val movieId: Long,
    val watchedAtEpochMs: Long,
)

/** Episodes the user has watched (to the end, or ticked by hand). Survives re-syncs. */
@Entity(tableName = "watched_episodes", primaryKeys = ["accountId", "episodeId"])
data class WatchedEpisodeEntity(
    val accountId: String,
    val episodeId: Long,
    val seriesId: Long,
    val watchedAtEpochMs: Long,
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

// ---- Added in schema version 2 ----

@Entity(
    tableName = "series",
    primaryKeys = ["accountId", "seriesId"],
    indices = [Index("accountId", "categoryId", "sortIndex"), Index("accountId", "titleKey"), Index("accountId", "normalizedName", "sortIndex"), Index("accountId", "categoryId", "seriesId", "genre", "lastModifiedEpochSec")],
)
data class SeriesEntity(
    val accountId: String,
    val seriesId: Long,
    val name: String,
    val normalizedName: String,
    val coverUrl: String?,
    val categoryId: String?,
    val rating: Double?,
    val lastModifiedEpochSec: Long?,
    val year: Int?,
    val plot: String?,
    val genre: String?,
    val sortIndex: Int,
    val syncGen: Long,
    /** TitleDedupe.key of the name, as for films. */
    @ColumnInfo(defaultValue = "") val titleKey: String = "",
)

/**
 * A show's TMDB id and popularity (TODO 26), as [MovieGenreEntity] keeps them for films: [tmdbId]
 * is 0 when TMDB had no sure match (same title and first-air year).
 */
@Entity(tableName = "series_tmdb", primaryKeys = ["accountId", "seriesId"], indices = [Index("accountId", "tmdbId")])
data class SeriesTmdbEntity(
    val accountId: String,
    val seriesId: Long,
    val tmdbId: Long,
    val popularity: Double?,
    val checkedAtEpochMs: Long,
)

/**
 * How many episodes a watched or favourite series had when the user last opened it
 * ([seenCount]) and at the last background check ([latestCount]): more means new episodes.
 */
@Entity(tableName = "series_episode_counts", primaryKeys = ["accountId", "seriesId"])
data class SeriesEpisodeCountEntity(
    val accountId: String,
    val seriesId: Long,
    val seenCount: Int,
    val latestCount: Int,
    /** The series' lastModifiedEpochSec when last counted. */
    val checkedLastModified: Long?,
)

/** A series to check for new episodes, with its record if it has one. */
data class SeriesToCheck(
    val seriesId: Long,
    val lastModifiedEpochSec: Long?,
    val seenCount: Int?,
    val latestCount: Int?,
    val checkedLastModified: Long?,
)

/**
 * Where the user is in each series: the last episode played and how far into it. One row per
 * series, so "Continue watching" lists series, not individual episodes.
 */
@Entity(tableName = "series_progress", primaryKeys = ["accountId", "seriesId"])
data class SeriesProgressEntity(
    val accountId: String,
    val seriesId: Long,
    val episodeId: Long,
    val season: Int,
    val episodeNum: Int?,
    val episodeTitle: String,
    val containerExtension: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long,
)

/**
 * A live channel linked to a TV guide channel by JBOS rather than by the provider (see
 * GuideMatcher). [manual]: chosen by the user, which automatic matching never overrides.
 */
@Entity(tableName = "guide_matches", primaryKeys = ["accountId", "streamId"])
data class GuideMatchEntity(
    val accountId: String,
    val streamId: Long,
    /** Empty for a manual "No guide data". */
    val guideId: String,
    val manual: Boolean,
    /** Manual rows: the provider's own guide id they replace, restored when the choice is undone. */
    val providerGuideId: String? = null,
)

/** The user's own channel lists, per account, in [sortIndex] order. */
@Entity(tableName = "channel_lists", indices = [Index(value = ["accountId"])])
data class ChannelListEntity(
    @PrimaryKey(autoGenerate = true) val listId: Long = 0,
    val accountId: String,
    val name: String,
    val sortIndex: Int,
)

/** A channel in one of the user's lists, in [sortIndex] order. */
@Entity(tableName = "channel_list_items", primaryKeys = ["listId", "streamId"])
data class ChannelListItemEntity(
    val listId: Long,
    val accountId: String,
    val streamId: Long,
    val sortIndex: Int,
)

/** One channel of the guide feed (id and name), kept from the last import for picking by hand. */
@Entity(tableName = "guide_feed_channels", primaryKeys = ["accountId", "guideId"])
data class GuideFeedChannelEntity(
    val accountId: String,
    val guideId: String,
    val displayName: String?,
)

/**
 * A film's genres from TMDB (TODO 43), stored as [dev.jbos.domain.rules.Genre.encode] gives them:
 * "|ACTION|COMEDY|", or "" when TMDB has no match (so it isn't looked up again).
 *
 * [tmdbId] is TMDB's id for the film when the match is sure (same title and year), for finding
 * it on Trakt (TODO 26); 0 when it isn't sure; null for rows from before ids were kept, which
 * are looked up again. [popularity] is TMDB's score, for sorting by popularity.
 */
@Entity(tableName = "movie_genres", primaryKeys = ["accountId", "streamId"], indices = [Index("accountId", "tmdbId")])
data class MovieGenreEntity(
    val accountId: String,
    val streamId: Long,
    val genres: String,
    val checkedAtEpochMs: Long,
    val tmdbId: Long? = null,
    val popularity: Double? = null,
)
