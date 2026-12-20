package dev.jbos.xtream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Item 1, step 1: catch-up (timeshift) URLs. Fake credentials only. */
class TimeshiftUrlTest {
    private val urls = StreamUrlBuilder(XtreamCredentials.create("http://example.test:8080", "us er", "p@ss/word"))
    private val london = ZoneId.of("Europe/London")

    @Test
    fun `start is written in the server's zone and the length in whole minutes`() {
        // 19:00 UTC on a summer day is 20:00 in London.
        val start = ZonedDateTime.of(2026, 7, 4, 19, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(
            "http://example.test:8080/timeshift/us%20er/p@ss%2Fword/60/2026-07-04:20-00/1001.ts",
            urls.timeshift(1001, start, durationMs = 60 * 60_000L, serverZone = london),
        )
        // A programme of 29.5 minutes asks for 30; in winter London is on UTC.
        val winter = ZonedDateTime.of(2026, 12, 20, 9, 5, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals(
            "http://example.test:8080/timeshift/us%20er/p@ss%2Fword/30/2026-12-20:09-05/1001.ts",
            urls.timeshift(1001, winter, durationMs = 29 * 60_000L + 30_000, serverZone = london),
        )
    }

    @Test
    fun `php form carries the same values as query parameters`() {
        val start = ZonedDateTime.of(2026, 12, 20, 9, 5, 0, 0, london).toInstant().toEpochMilli()
        assertEquals(
            "http://example.test:8080/streaming/timeshift.php?username=us%20er&password=p%40ss%2Fword&stream=1001&start=2026-12-20%3A09-05&duration=45",
            urls.timeshiftPhp(1001, start, durationMs = 45 * 60_000L, serverZone = london),
        )
    }
}
