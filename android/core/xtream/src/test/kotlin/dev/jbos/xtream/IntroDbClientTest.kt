package dev.jbos.xtream

import dev.jbos.xtream.introdb.EpisodeSegments
import dev.jbos.xtream.introdb.IntroDbClient
import dev.jbos.xtream.introdb.IntroDbParser
import dev.jbos.xtream.introdb.Segment
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** IntroDB lookups, with made-up answers in IntroDB's format. */
class IntroDbClientTest {
    private val server = MockWebServer()
    private val client = IntroDbClient(OkHttpClient(), server.url("/").toString().trimEnd('/'))

    @AfterEach fun tearDown() = server.shutdown()

    private val answer = """
        {"imdb_id":"tt0000001","media_type":"tv","is_movie":false,"season":2,"episode":3,
         "intro":{"start_sec":54,"end_sec":86,"start_ms":54000,"end_ms":86000,"confidence":1,"submission_count":2,"updated_at":"2026-08-08T16:10:46.636Z"},
         "recap":null,
         "outro":{"start_sec":1224,"end_sec":null,"start_ms":1224000,"end_ms":null,"confidence":0.9,"submission_count":1,"updated_at":"2026-04-22T12:12:30.820Z"},
         "post_credits":null,"no_intro":false,"no_recap":true,"no_outro":false}
    """.trimIndent()

    @Test fun readsTheSegments_sendingOnlyTheIdAndNumbers() = runTest {
        server.enqueue(MockResponse().setBody(answer))
        assertEquals(
            EpisodeSegments(intro = Segment(54_000, 86_000), credits = Segment(1_224_000, null), noRecap = true),
            client.segments("tt0000001", 2, 3),
        )
        assertEquals("/segments?imdb_id=tt0000001&season=2&episode=3", server.takeRequest().path)
    }

    @Test fun nothingKnown_orUnknownSeason_isNull() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"imdb_id":"tt0000001","intro":null,"recap":null,"outro":null,"post_credits":null,"no_intro":false,"no_recap":false,"no_outro":false}""",
            ),
        )
        assertNull(client.segments("tt0000001", 1, 1))
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"Season 9 not found"}"""))
        assertNull(client.segments("tt0000001", 9, 1))
    }

    @Test fun backwardsOrBrokenSegments_areDropped() {
        assertNull(IntroDbParser.segments("""{"intro":{"start_ms":9000,"end_ms":5000}}"""))
        assertNull(IntroDbParser.segments("not json"))
    }
}
