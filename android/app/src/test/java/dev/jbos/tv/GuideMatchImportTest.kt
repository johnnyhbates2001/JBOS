package dev.jbos.tv

import dev.jbos.data.repo.GuideLink
import dev.jbos.tv.di.AppContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Channels the provider didn't link to the guide get linked by name during the guide import. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideMatchImportTest {
    private lateinit var container: AppContainer

    @Before fun setUp() { container = seededContainer() }
    @After fun tearDown() { container.database.close() }

    private val fmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    private fun t(ms: Long) = fmt.format(Instant.ofEpochMilli(ms)) + " +0000"

    private fun feed(): String {
        val now = System.currentTimeMillis()
        return """
            <tv>
              <channel id="news1.uk"><display-name>News 1</display-name></channel>
              <channel id="newsthree.uk"><display-name>UK: News 3 HD</display-name></channel>
              <channel id="sportA.uk"><display-name>Sport 1</display-name></channel>
              <channel id="sportB.uk"><display-name>Sport 1</display-name></channel>
              <programme channel="news1.uk" start="${t(now - MIN * 10)}" stop="${t(now + MIN * 20)}"><title>Morning Bulletin</title></programme>
              <programme channel="newsthree.uk" start="${t(now - MIN * 5)}" stop="${t(now + MIN * 25)}"><title>Three O'Clock News</title></programme>
              <programme channel="sportA.uk" start="${t(now - MIN * 5)}" stop="${t(now + MIN * 25)}"><title>Football</title></programme>
            </tv>
        """.trimIndent()
    }

    private fun import() = runBlocking {
        container.epgRepository.importFeedForTest(TEST_CREDS.accountId, feed().byteInputStream())
    }

    private fun epgIdOf(streamId: Long) = runBlocking { container.catalogRepository.channel(streamId)?.epgChannelId }

    @Test
    fun matchesByName_keepsProgrammes_andSurvivesASync() = runBlocking {
        import()
        // "News 3" had no guide id; the feed calls it "UK: News 3 HD".
        assertEquals("newsthree.uk", epgIdOf(1003))
        val nowNext = container.epgRepository.nowNext(listOf("newsthree.uk")).first()
        assertEquals("Three O'Clock News", nowNext["newsthree.uk"]?.now?.title)
        // Two feed channels called "Sport 1": no guess.
        assertNull(epgIdOf(2001))
        // The provider's own ids are untouched.
        assertEquals("news1.uk", epgIdOf(1001))

        // A sync rewrites the channel without the match; the next import puts it back.
        val db = container.database
        val synced = db.liveStreamDao().get(TEST_CREDS.accountId, 1003)!!.copy(epgChannelId = null)
        db.liveStreamDao().upsertAll(listOf(synced))
        assertNull(epgIdOf(1003))
        import()
        assertEquals("newsthree.uk", epgIdOf(1003))
        assertEquals(1, db.guideMatchDao().getAll(TEST_CREDS.accountId).size)
    }

    @Test
    fun guideDataByHand_winsOverTheProviderAndMatching_andCanBeUndone() = runBlocking {
        import()
        val epg = container.epgRepository
        // The feed's channel list is kept for the picker.
        assertEquals(4, epg.feedChannelCount())
        assertEquals(listOf("sportA.uk", "sportB.uk"), epg.searchFeedChannels("sport").map { it.id })
        assertEquals(listOf("newsthree.uk"), epg.searchFeedChannels("NEWS 3").map { it.id })
        // Typed % and _ are themselves, not wildcards.
        assertEquals(emptyList<String>(), epg.searchFeedChannels("sport_").map { it.id })
        assertEquals(emptyList<String>(), epg.searchFeedChannels("%").map { it.id })

        // News 1 is linked by the provider; pick the feed's "Sport 1" (sportA) by hand instead.
        assertEquals(GuideLink(GuideLink.Source.PROVIDER, "news1.uk", "News 1"), epg.guideLink(1001))
        epg.setGuideByHand(1001, "sportA.uk")
        assertEquals("sportA.uk", epgIdOf(1001))
        assertEquals(GuideLink(GuideLink.Source.MANUAL, "sportA.uk", "Sport 1"), epg.guideLink(1001))

        // A sync puts the provider's id back; the next import applies the choice again.
        val db = container.database
        db.liveStreamDao().upsertAll(listOf(db.liveStreamDao().get(TEST_CREDS.accountId, 1001)!!.copy(epgChannelId = "news1.uk")))
        import()
        assertEquals("sportA.uk", epgIdOf(1001))
        assertEquals("Football", epg.nowNext(listOf("sportA.uk")).first()["sportA.uk"]?.now?.title)

        // "No guide data" on a matched channel: no link, and matching doesn't bring it back.
        assertEquals(GuideLink.Source.AUTOMATIC, epg.guideLink(1003).source)
        epg.setGuideByHand(1003, null)
        assertNull(epgIdOf(1003))
        import()
        assertNull(epgIdOf(1003))
        assertEquals(GuideLink(GuideLink.Source.MANUAL, null, null), epg.guideLink(1003))

        // Undoing: News 1 goes back to the provider's id; News 3 is matched by name again.
        epg.clearGuideByHand(1001)
        assertEquals("news1.uk", epgIdOf(1001))
        epg.clearGuideByHand(1003)
        import()
        assertEquals("newsthree.uk", epgIdOf(1003))
    }
}
