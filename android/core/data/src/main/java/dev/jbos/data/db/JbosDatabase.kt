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
    abstract fun playbackDao(): PlaybackDao
    abstract fun favoriteDao(): FavoriteDao

    companion object {
        fun create(context: Context): JbosDatabase =
            Room.databaseBuilder(context, JbosDatabase::class.java, "jbos.db")
                // The catalog is a cache of provider data, but favourites and resume points are
                // user data now: the next schema change needs a real Migration, or they are lost.
                .fallbackToDestructiveMigration()
                .build()
    }
}
