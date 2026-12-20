package dev.jbos.data

import dev.jbos.data.db.toDomain
import dev.jbos.data.db.toEntity
import dev.jbos.xtream.XtreamLiveStream
import dev.jbos.xtream.XtreamVodStream
import org.junit.Assert.assertEquals
import org.junit.Test

class MappersTest {
    @Test
    fun vodMappingFillsYearFromTitleAndNormalizedName() {
        val dto = XtreamVodStream(
            streamId = 1, num = 1, name = "Amélie (2001)", icon = null, rating = 7.0,
            addedEpochSec = 10, categoryId = "5", containerExtension = "mkv", year = null,
        )
        val entity = dto.toEntity("acc", index = 3, gen = 99)
        assertEquals(2001, entity.year)
        assertEquals("amelie 2001", entity.normalizedName)
        assertEquals(3, entity.sortIndex)
        val movie = entity.toDomain()
        assertEquals(3, movie.providerOrder)
        assertEquals("mkv", movie.containerExtension)
    }

    @Test
    fun liveMappingKeepsCatchUpDays_onlyForArchiveChannels() {
        fun live(archive: Boolean, days: Int?) =
            XtreamLiveStream(1001, 1, "News", null, "news.uk", null, "1", archive, days).toEntity("acc", 0, 1)
        assertEquals(7, live(true, 7).archiveDays)
        assertEquals(7, live(true, 7).toDomain().archiveDays)
        assertEquals(0, live(true, null).archiveDays)
        assertEquals(0, live(false, 7).archiveDays) // a duration without the flag isn't catch-up
    }
}
