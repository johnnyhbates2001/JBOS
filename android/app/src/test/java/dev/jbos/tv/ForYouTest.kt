package dev.jbos.tv

import dev.jbos.data.store.TraktSession
import dev.jbos.domain.Category
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.Profiles
import dev.jbos.tv.di.AppContainer
import dev.jbos.xtream.trakt.TraktClient
import dev.jbos.xtream.trakt.TraktTokens
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/** TODO 26: Trakt's recommendations the provider has, per profile, and Household's "For both of you". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ForYouTest {
    private lateinit var container: AppContainer
    private val acc = TEST_CREDS.accountId
    private val paths: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** "token path" (or just "path") -> reply body; anything else is a 404. */
    private val replies = mutableMapOf<String, String>()

    private val fakeTrakt = Interceptor { chain ->
        val req = chain.request()
        val token = req.header("Authorization")?.removePrefix("Bearer ")
        paths += "$token ${req.url.encodedPath}"
        val body = replies["$token ${req.url.encodedPath}"] ?: replies[req.url.encodedPath]
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(if (body != null) 200 else 404).message("x")
            .body((body ?: "").toResponseBody("application/json".toMediaType())).build()
    }

    /** One of the seeded films, "Action Movie n (20(10+n))", as Trakt names it (Trakt id 100 + n). */
    private fun film(n: Int) = """{"title":"Action Movie $n","year":${2010 + n},"ids":{"trakt":${100 + n}}}"""
    private fun films(vararg n: Int) = n.joinToString(",", "[", "]") { film(it) }
    private fun rated(rating: Int, vararg n: Int) = n.joinToString(",", "[", "]") { """{"rated_at":"2026-12-0${it % 9 + 1}T00:00:00.000Z","rating":$rating,"type":"movie","movie":${film(it)}}""" }
    private fun watched(vararg n: Int) = n.joinToString(",", "[", "]") { """{"plays":1,"movie":${film(it)}}""" }

    @Before fun setUp() {
        container = seededContainer()
        container.traktClient = TraktClient(OkHttpClient.Builder().addInterceptor(fakeTrakt).build(), "cid", apiUrl = "https://api.invalid", authUrl = "https://auth.invalid")
        runBlocking { listOf(acc, "$acc#p1", "$acc#p2").forEach { container.traktStore.clear(it) } }
    }

    @After fun tearDown() { container.database.close() }

    private fun signIn(libraryId: String, token: String) = runBlocking {
        container.traktStore.save(libraryId, TraktSession(TraktTokens(token, "ref", System.currentTimeMillis() + 7 * 86_400_000L), token))
    }

    @Test fun aPersonGetsTheirOwnPicks_thatTheProviderHas() = runBlocking {
        val sam = container.profileRepository.add("Sam")!!
        container.profileRepository.switchTo(sam.id)
        signIn(Profiles.libraryId(acc, sam.id), "sam")
        replies["sam /recommendations/movies"] = """[${film(3)},{"title":"Not On This Provider","year":2020,"ids":{"trakt":999}},${film(7)}]"""
        container.traktRecommendations.refresh()

        val repo = container.catalogRepository
        val cats = repo.categories(ContentType.MOVIE).first()
        assertEquals("For you", cats.first { it.id == Category.FOR_YOU_ID }.name)
        assertEquals(listOf(5003L, 5007L), repo.movies(Category.FOR_YOU_ID).first().map { it.id })
        assertEquals(listOf(5003L, 5007L), repo.forYou(ContentType.MOVIE).first().items.map { it.id })
        // No shows suggested: For you is still there (it holds the Watchlist), with no picks.
        assertEquals(Category.FOR_YOU_ID, repo.categories(ContentType.SERIES).first().first().id)
        assertTrue(repo.series(Category.FOR_YOU_ID).first().isEmpty())
        // Not worked out again for a while.
        paths.clear()
        container.traktRecommendations.refresh()
        assertEquals(emptyList<String>(), paths.toList())
    }

    @Test fun household_blendsEveryonesTaste_forBothOfYou() = runBlocking {
        val sam = container.profileRepository.add("Sam")!!
        val alex = container.profileRepository.add("Alex")!!
        signIn(acc, "home")
        signIn(Profiles.libraryId(acc, sam.id), "sam")
        signIn(Profiles.libraryId(acc, alex.id), "alex")
        // 1. Film 2 is on both people's lists.
        replies["sam /recommendations/movies"] = films(1, 2)
        replies["alex /recommendations/movies"] = films(2, 8)
        // 2. Household's own picks, less what was watched together (film 4).
        replies["home /recommendations/movies"] = films(9, 4)
        replies["home /sync/watched/movies"] = watched(4)
        // 3. Both rated film 10 👍: what's like it (film 12).
        replies["sam /sync/ratings/movies"] = rated(9, 10, 11)
        replies["alex /sync/ratings/movies"] = rated(8, 10)
        replies["/movies/110/related"] = films(12)
        // 4. Sam loved film 11, which Alex hasn't seen; both have seen film 10.
        replies["sam /sync/watched/movies"] = watched(10, 11)
        replies["alex /sync/watched/movies"] = watched(10)
        container.traktRecommendations.refresh()

        val row = container.catalogRepository.forYou(ContentType.MOVIE).first()
        assertEquals("For both of you", row.title)
        // Titles on only one person's list (films 1 and 8) are theirs, not for both.
        assertEquals(listOf(5002L, 5009L, 5012L, 5011L), row.items.map { it.id })
        assertTrue("watched together: left out", row.items.none { it.id == 5004L })
        assertEquals(mapOf(5011L to "Sam loved this"), row.notes)
        assertEquals("For both of you", container.catalogRepository.categories(ContentType.MOVIE).first().first { it.id == Category.FOR_YOU_ID }.name)
    }
}
