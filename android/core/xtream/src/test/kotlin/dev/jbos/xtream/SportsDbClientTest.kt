package dev.jbos.xtream

import dev.jbos.xtream.sportsdb.SportsDbClient
import dev.jbos.xtream.sportsdb.SportsDbEvent
import dev.jbos.xtream.sportsdb.SportsDbParser
import dev.jbos.xtream.sportsdb.SportsDbTeam
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/** TheSportsDB lookups, with made-up answers in its format. */
class SportsDbClientTest {
    private val server = MockWebServer()
    private val client = SportsDbClient(OkHttpClient(), key = "k", baseUrl = server.url("/api").toString().trimEnd('/'))

    @AfterEach fun tearDown() = server.shutdown()

    @Test fun findsTeams_andTheirNextMatches() = runTest {
        server.enqueue(MockResponse().setBody("""{"teams":[{"idTeam":"9001","strTeam":"Made-up United","strSport":"Soccer"}]}"""))
        server.enqueue(MockResponse().setBody(
            """{"events":[
                {"strHomeTeam":"Made-up United","strAwayTeam":"Example City","strTimestamp":"2027-01-03T17:30:00","dateEvent":"2027-01-03","strTime":"17:30:00"},
                {"strHomeTeam":"Example Town","strAwayTeam":"Made-up United","strTimestamp":"","dateEvent":"2027-01-10","strTime":"15:00:00+00:00"},
                {"strHomeTeam":"Made-up United","strAwayTeam":"Nowhere FC","dateEvent":"2027-01-17","strTime":"00:00:00"}
            ]}""",
        ))
        assertEquals(listOf(SportsDbTeam("9001", "Made-up United", "Soccer")), client.searchTeams("made-up united"))
        val events = client.nextEvents("9001")
        assertEquals(
            listOf(
                SportsDbEvent("Made-up United", "Example City", Instant.parse("2027-01-03T17:30:00Z").toEpochMilli()),
                SportsDbEvent("Example Town", "Made-up United", Instant.parse("2027-01-10T15:00:00Z").toEpochMilli()),
            ),
            events,
        ) // the third has no time yet
        assertEquals("/api/k/searchteams.php?t=made-up%20united", server.takeRequest().path)
        assertEquals("/api/k/eventsnext.php?id=9001", server.takeRequest().path)
    }

    @Test fun nothingListed_isEmpty() {
        assertTrue(SportsDbParser.events("""{"events":null}""").isEmpty())
        assertTrue(SportsDbParser.teams("not json").isEmpty())
    }
}
