package dev.jbos.xtream

import dev.jbos.xtream.trakt.ScrobbleAction
import dev.jbos.xtream.trakt.ScrobbleResult
import dev.jbos.xtream.trakt.ScrobbleTarget
import dev.jbos.xtream.trakt.TraktClient
import dev.jbos.xtream.trakt.TraktIds
import dev.jbos.xtream.trakt.TraktPoll
import dev.jbos.xtream.trakt.TraktTitle
import dev.jbos.xtream.trakt.TraktUnauthorizedException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Trakt (TODO 26), with responses in Trakt's format. */
class TraktClientTest {
    private val server = MockWebServer()
    private val client = TraktClient(OkHttpClient(), "client-id", server.url("/api").toString(), server.url("/auth").toString())

    @AfterEach fun tearDown() = server.shutdown()

    @Test fun signsInWithADeviceCode() = runTest {
        server.enqueue(MockResponse().setBody("""{"device_code":"dev123","user_code":"ABCD1234","verification_url":"https://auth.trakt.tv/activate","expires_in":600,"interval":5}"""))
        val code = client.deviceCode()
        assertEquals("ABCD1234", code.userCode)
        assertEquals(5, code.intervalSec)
        val req = server.takeRequest()
        assertEquals("/auth/oauth/device/code", req.path)
        assertTrue(req.body.readUtf8().contains("\"client_id\":\"client-id\""))

        server.enqueue(MockResponse().setResponseCode(400))
        assertEquals(TraktPoll.Pending, client.pollDeviceToken("dev123"))
        assertTrue(server.takeRequest().body.readUtf8().contains("\"code\":\"dev123\""))
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(TraktPoll.SlowDown, client.pollDeviceToken("dev123"))
        server.enqueue(MockResponse().setResponseCode(418))
        assertEquals(TraktPoll.Denied, client.pollDeviceToken("dev123"))
        server.enqueue(MockResponse().setResponseCode(410))
        assertEquals(TraktPoll.Expired, client.pollDeviceToken("dev123"))
        server.enqueue(MockResponse().setBody("""{"access_token":"a","token_type":"bearer","expires_in":604800,"refresh_token":"r","scope":"public","created_at":1000}"""))
        val done = client.pollDeviceToken("dev123") as TraktPoll.Done
        assertEquals("a", done.tokens.accessToken)
        assertEquals((1000 + 604800) * 1000L, done.tokens.expiresAtMs)
    }

    @Test fun aRefusedRefreshMeansSignInAgain() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""))
        assertNull(client.refresh("old"))
        val body = server.takeRequest().body.readUtf8()
        assertTrue("\"grant_type\":\"refresh_token\"" in body && "\"refresh_token\":\"old\"" in body, body)
    }

    @Test fun searchReadsTitlesYearsAndIds() = runTest {
        server.enqueue(MockResponse().setBody("""[{"type":"movie","score":1,"movie":{"title":"Dune","year":2021,"ids":{"trakt":287071,"slug":"dune-2021","imdb":"tt1160419","tmdb":438631}}}]"""))
        val hits = client.search("movie", "Dune")
        assertEquals(listOf(TraktTitle("Dune", 2021, TraktIds(287071, "dune-2021", "tt1160419", 438631))), hits)
        val req = server.takeRequest()
        assertTrue(req.path!!.startsWith("/api/search/movie?query=Dune"), req.path)
        assertEquals("client-id", req.getHeader("trakt-api-key"))
        assertEquals("2", req.getHeader("trakt-api-version"))
        assertNull(req.getHeader("Authorization"))
    }

    @Test fun scrobblesAnEpisodeByShowSeasonAndNumber() = runTest {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":1,"action":"start","progress":1.5}"""))
        val show = TraktTitle("Rick and Morty", 2013, TraktIds(trakt = 69293))
        assertEquals(ScrobbleResult.Ok, client.scrobble("tok", ScrobbleAction.START, ScrobbleTarget.Episode(show, 7, 5), 1.5))
        val req = server.takeRequest()
        assertEquals("/api/scrobble/start", req.path)
        assertEquals("Bearer tok", req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        assertTrue("\"progress\":1.5" in body && "\"season\":7" in body && "\"number\":5" in body && "\"trakt\":69293" in body, body)

        server.enqueue(MockResponse().setResponseCode(409))
        assertEquals(ScrobbleResult.Duplicate, client.scrobble("tok", ScrobbleAction.STOP, ScrobbleTarget.Episode(show, 7, 5), 99.0))
        server.enqueue(MockResponse().setResponseCode(401))
        assertEquals(ScrobbleResult.Unauthorized, client.scrobble("tok", ScrobbleAction.STOP, ScrobbleTarget.Episode(show, 7, 5), 99.0))
    }

    @Test fun readsPlaybackProgress() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """[{"progress":42.5,"paused_at":"2026-12-20T20:00:00.000Z","id":13,"type":"episode",
                  "episode":{"season":2,"number":3,"title":"x","ids":{"trakt":1}},
                  "show":{"title":"Severance","year":2022,"ids":{"trakt":154997,"tmdb":95396}}},
                  {"progress":10,"paused_at":"2026-12-19T20:00:00Z","id":14,"type":"movie",
                  "movie":{"title":"Dune","year":2021,"ids":{"trakt":287071}}}]""",
            ),
        )
        val items = client.playback("tok")
        assertEquals(2, items.size)
        assertEquals("Severance", items[0].show?.title)
        assertEquals(2, items[0].season)
        assertEquals(3, items[0].number)
        assertEquals(42.5, items[0].progress)
        assertEquals("Dune", items[1].movie?.title)
        assertTrue(items[0].pausedAtMs > items[1].pausedAtMs)

        server.enqueue(MockResponse().setResponseCode(401))
        assertThrows<TraktUnauthorizedException> { client.playback("tok") }
    }
}
