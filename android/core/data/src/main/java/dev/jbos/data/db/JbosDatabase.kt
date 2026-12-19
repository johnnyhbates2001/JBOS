package dev.jbos.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
    ],
    version = 1,
    exportSchema = true,
)
abstract class JbosDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun liveStreamDao(): LiveStreamDao
    abstract fun vodStreamDao(): VodStreamDao
    abstract fun epgDao(): EpgDao

    companion object {
        fun create(context: Context): JbosDatabase =
            Room.databaseBuilder(context, JbosDatabase::class.java, "jbos.db")
                // The DB is only a cache of provider data, so during early development a schema
                // change may simply rebuild it (it is re-synced). Replace with real migrations once
                // user data (favourites, resume points) is stored.
                .fallbackToDestructiveMigration()
                .build()
    }
}
