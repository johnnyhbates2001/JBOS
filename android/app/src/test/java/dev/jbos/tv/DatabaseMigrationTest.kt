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

    @Test
    fun v1ToV2_keepsUserData() {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("migration-test.db").apply { parentFile?.mkdirs(); delete() }
        val schema = JSONObject(File(System.getProperty("user.dir"), "../core/data/schemas/dev.jbos.data.db.JbosDatabase/1.json").readText())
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
            db.version = 1
        }

        val db = Room.databaseBuilder(context, JbosDatabase::class.java, file.absolutePath)
            .addMigrations(*JbosDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                assertEquals(listOf(1001L), db.favoriteDao().observeIds("acc", ContentType.LIVE.name).first())
                assertEquals(listOf(5001L), db.favoriteDao().observeIds("acc", ContentType.MOVIE.name).first())
                // The new tables exist and work.
                assertEquals(0, db.seriesDao().observeCount("acc").first())
            }
        } finally {
            db.close()
        }
    }
}
