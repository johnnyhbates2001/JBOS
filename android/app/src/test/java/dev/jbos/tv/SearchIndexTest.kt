package dev.jbos.tv

import dev.jbos.tv.di.AppContainer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Name searches read the narrow name indexes (database 14), not every row. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchIndexTest {
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    @Test fun nameSearches_useTheNameIndexes() {
        val db = container.database.openHelper.readableDatabase
        for (table in listOf("live_streams", "vod_streams", "series")) {
            val index = "index_${table}_accountId_normalizedName_sortIndex"
            val plan = db.query(
                "EXPLAIN QUERY PLAN SELECT * FROM $table INDEXED BY $index WHERE accountId = ? AND normalizedName LIKE ? ORDER BY sortIndex LIMIT 10",
                arrayOf<Any>("acc", "%dune%"),
            ).use { c -> buildString { while (c.moveToNext()) append(c.getString(c.getColumnIndexOrThrow("detail"))).append('\n') } }
            assertTrue("$table: $plan", index in plan)
        }
    }

    @Test fun search_stillFindsByAnyPartOfTheName() = kotlinx.coroutines.runBlocking {
        val found = container.catalogRepository.search("ction movie 1")
        assertTrue(found.movies.any { "Action Movie 1" in it.name })
    }
}
