package dev.jbos.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The SQLite database. Bump [version] and add a Migration whenever an entity changes; the exported
 * schema JSON under core/data/schemas shows what changed.
 */
@Database(
    entities = [
        CategoryEntity::class,
        LiveStreamEntity::class,
        VodStreamEntity::class,
        FavoriteEntity::class,
        PlaybackPositionEntity::class,
        EpgProgrammeEntity::class,
        SeriesEntity::class,
        SeriesProgressEntity::class,
        GuideMatchEntity::class,
        WatchedEpisodeEntity::class,
        ChannelFailureEntity::class,
        GuideFeedChannelEntity::class,
        ChannelListEntity::class,
        ChannelListItemEntity::class,
        SeriesEpisodeCountEntity::class,
        MovieGenreEntity::class,
        SeriesTmdbEntity::class,
        WatchedMovieEntity::class,
    ],
    version = 16,
    exportSchema = true,
)
abstract class JbosDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun liveStreamDao(): LiveStreamDao
    abstract fun vodStreamDao(): VodStreamDao
    abstract fun epgDao(): EpgDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun playbackPositionDao(): PlaybackPositionDao
    abstract fun seriesDao(): SeriesDao
    abstract fun seriesProgressDao(): SeriesProgressDao
    abstract fun searchDao(): SearchDao
    abstract fun guideMatchDao(): GuideMatchDao
    abstract fun watchedEpisodeDao(): WatchedEpisodeDao
    abstract fun channelFailureDao(): ChannelFailureDao
    abstract fun channelListDao(): ChannelListDao
    abstract fun seriesEpisodeCountDao(): SeriesEpisodeCountDao
    abstract fun movieGenreDao(): MovieGenreDao
    abstract fun seriesTmdbDao(): SeriesTmdbDao
    abstract fun watchedMovieDao(): WatchedMovieDao
    abstract fun profileDao(): ProfileDao

    companion object {
        /** 1 → 2: series catalog and series progress (new tables only; existing data is kept). */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Copied from schemas/…/2.json so Room's schema check matches exactly.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `series` (`accountId` TEXT NOT NULL, `seriesId` INTEGER NOT NULL, " +
                        "`name` TEXT NOT NULL, `normalizedName` TEXT NOT NULL, `coverUrl` TEXT, `categoryId` TEXT, " +
                        "`rating` REAL, `lastModifiedEpochSec` INTEGER, `year` INTEGER, `plot` TEXT, `genre` TEXT, " +
                        "`sortIndex` INTEGER NOT NULL, `syncGen` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `seriesId`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_series_accountId_categoryId_sortIndex` " +
                        "ON `series` (`accountId`, `categoryId`, `sortIndex`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `series_progress` (`accountId` TEXT NOT NULL, `seriesId` INTEGER NOT NULL, " +
                        "`episodeId` INTEGER NOT NULL, `season` INTEGER NOT NULL, `episodeNum` INTEGER, " +
                        "`episodeTitle` TEXT NOT NULL, `containerExtension` TEXT, `positionMs` INTEGER NOT NULL, " +
                        "`durationMs` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `seriesId`))",
                )
            }
        }

        /** 2 → 3: channels linked to the TV guide by name (new table only). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `guide_matches` (`accountId` TEXT NOT NULL, `streamId` INTEGER NOT NULL, " +
                        "`guideId` TEXT NOT NULL, `manual` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `streamId`))",
                )
            }
        }

        /** 3 → 4: watched episodes (new table only). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watched_episodes` (`accountId` TEXT NOT NULL, `episodeId` INTEGER NOT NULL, " +
                        "`seriesId` INTEGER NOT NULL, `watchedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `episodeId`))",
                )
            }
        }

        /** 4 → 5: live channels that failed to play (new table only). */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `channel_failures` (`accountId` TEXT NOT NULL, `streamId` INTEGER NOT NULL, " +
                        "`failedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `streamId`))",
                )
            }
        }

        /** 5 → 6: favourites get an order the user can change; existing ones keep newest first. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `favorites` ADD COLUMN `sortIndex` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE favorites SET sortIndex = (SELECT COUNT(*) FROM favorites f2 WHERE f2.accountId = favorites.accountId " +
                        "AND f2.contentType = favorites.contentType AND (f2.addedAtEpochMs > favorites.addedAtEpochMs " +
                        "OR (f2.addedAtEpochMs = favorites.addedAtEpochMs AND f2.contentId < favorites.contentId)))",
                )
            }
        }

        /** 6 → 7: the guide feed's channel list, and the provider's id behind a guide link chosen by hand. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `guide_matches` ADD COLUMN `providerGuideId` TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `guide_feed_channels` (`accountId` TEXT NOT NULL, `guideId` TEXT NOT NULL, " +
                        "`displayName` TEXT, PRIMARY KEY(`accountId`, `guideId`))",
                )
            }
        }

        /** 7 → 8: the user's own channel lists (new tables only). */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `channel_lists` (`listId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`accountId` TEXT NOT NULL, `name` TEXT NOT NULL, `sortIndex` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_channel_lists_accountId` ON `channel_lists` (`accountId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `channel_list_items` (`listId` INTEGER NOT NULL, `accountId` TEXT NOT NULL, " +
                        "`streamId` INTEGER NOT NULL, `sortIndex` INTEGER NOT NULL, PRIMARY KEY(`listId`, `streamId`))",
                )
            }
        }

        /** 8 → 9: episode counts for the "New episodes" badge (new table only). */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `series_episode_counts` (`accountId` TEXT NOT NULL, `seriesId` INTEGER NOT NULL, " +
                        "`seenCount` INTEGER NOT NULL, `latestCount` INTEGER NOT NULL, `checkedLastModified` INTEGER, " +
                        "PRIMARY KEY(`accountId`, `seriesId`))",
                )
            }
        }

        /** 9 → 10: catch-up days per live channel (filled in by the next sync). */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `live_streams` ADD COLUMN `archiveDays` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 10 → 11: films' genres from TMDB (new table only). */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `movie_genres` (`accountId` TEXT NOT NULL, `streamId` INTEGER NOT NULL, " +
                        "`genres` TEXT NOT NULL, `checkedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `streamId`))",
                )
            }
        }

        /**
         * 11 → 12: films' TMDB id and popularity (existing rows get null, so they are looked up
         * again), and the same for shows (new table).
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `movie_genres` ADD COLUMN `tmdbId` INTEGER")
                db.execSQL("ALTER TABLE `movie_genres` ADD COLUMN `popularity` REAL")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_movie_genres_accountId_tmdbId` ON `movie_genres` (`accountId`, `tmdbId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `series_tmdb` (`accountId` TEXT NOT NULL, `seriesId` INTEGER NOT NULL, `tmdbId` INTEGER NOT NULL, " +
                        "`popularity` REAL, `checkedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `seriesId`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_series_tmdb_accountId_tmdbId` ON `series_tmdb` (`accountId`, `tmdbId`)")
            }
        }

        /**
         * 12 → 13: films' and shows' title keys, indexed, so a page finds the other copies of its
         * title by lookup rather than by scanning every name. Existing rows start unkeyed: the next
         * sync keys them, and CatalogRepository.keyTitles does so sooner.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `vod_streams` ADD COLUMN `titleKey` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_vod_streams_accountId_titleKey` ON `vod_streams` (`accountId`, `titleKey`)")
                db.execSQL("ALTER TABLE `series` ADD COLUMN `titleKey` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_series_accountId_titleKey` ON `series` (`accountId`, `titleKey`)")
            }
        }

        /** 13 → 14: name indexes for search (channels, films and shows). */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("live_streams", "vod_streams", "series")) {
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_accountId_normalizedName_sortIndex` ON `$table` (`accountId`, `normalizedName`, `sortIndex`)")
                }
            }
        }

        /** 14 → 15: the series genre lists read only an index (every show's category and genre), not the shows. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_series_accountId_categoryId_seriesId_genre_lastModifiedEpochSec` ON `series` (`accountId`, `categoryId`, `seriesId`, `genre`, `lastModifiedEpochSec`)")
            }
        }

        /** 15 → 16: films watched, for the tick on their posters. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `watched_movies` (`accountId` TEXT NOT NULL, `movieId` INTEGER NOT NULL, `watchedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `movieId`))")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16)

        fun create(context: Context): JbosDatabase =
            Room.databaseBuilder(context, JbosDatabase::class.java, "jbos.db")
                // The database holds user data (favourites, resume points), so a schema change must
                // come with a Migration: Room then throws at startup rather than silently wiping it.
                // Only a downgrade (installing an older build) may rebuild it.
                .addMigrations(*MIGRATIONS)
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}
