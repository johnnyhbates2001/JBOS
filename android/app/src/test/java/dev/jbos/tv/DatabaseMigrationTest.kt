package dev.jbos.tv

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import dev.jbos.data.db.JbosDatabase
import dev.jbos.domain.ContentType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Upgrading the app must keep favourites and resume points: builds a version 1 database from the
 * exported schema (core/data/schemas/…/1.json), then opens it with the current code.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigrationTest {

    /** Creates [file] as the app's database at [version], from the exported schema, with two favourites. */
    private fun buildOldDatabase(file: File, version: Int) {
        val schema = JSONObject(File(System.getProperty("user.dir"), "../core/data/schemas/dev.jbos.data.db.JbosDatabase/$version.json").readText())
            .getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.execSQL("INSERT INTO favorites (accountId, contentType, contentId, addedAtEpochMs) VALUES ('acc', 'LIVE', 1001, 1)")
            db.execSQL("INSERT INTO favorites (accountId, contentType, contentId, addedAtEpochMs) VALUES ('acc', 'MOVIE', 5001, 2)")
            db.version = version
        }
    }

    private fun openCurrent(file: File): JbosDatabase =
        Room.databaseBuilder(RuntimeEnvironment.getApplication(), JbosDatabase::class.java, file.absolutePath)
            .addMigrations(*JbosDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()

    private fun freshFile(name: String) =
        RuntimeEnvironment.getApplication().getDatabasePath(name).apply { parentFile?.mkdirs(); delete() }

    @Test
    fun fromEveryOldVersion_keepsUserData() {
        for (version in 1 until CURRENT_VERSION) {
            val file = freshFile("migration-test-$version.db")
            buildOldDatabase(file, version)
            val db = openCurrent(file)
            try {
                runBlocking {
                    assertEquals(listOf(1001L), db.favoriteDao().observeIds("acc", ContentType.LIVE.name).first())
                    assertEquals(listOf(5001L), db.favoriteDao().observeIds("acc", ContentType.MOVIE.name).first())
                    // Tables added since then exist and work.
                    assertEquals(0, db.seriesDao().observeCount("acc").first())
                    assertEquals(0, db.guideMatchDao().getAll("acc").size)
                    assertEquals(emptyList<Long>(), db.watchedEpisodeDao().observeIds("acc").first())
                    assertEquals(emptyList<Long>(), db.channelFailureDao().observeIdsSince("acc", 0).first())
                    assertEquals(0, db.guideMatchDao().feedChannelCount("acc"))
                    assertEquals(emptyList<Any>(), db.channelListDao().getLists("acc"))
                    assertEquals(null, db.seriesEpisodeCountDao().get("acc", 1))
                }
            } finally {
                db.close()
            }
        }
    }

    private companion object {
        /** Keep in step with JbosDatabase's version. */
        const val CURRENT_VERSION = 10
    }
}
