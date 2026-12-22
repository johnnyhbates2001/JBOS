package dev.jbos.data.repo

import dev.jbos.data.log.JbosLog
import dev.jbos.domain.rules.Fixture
import dev.jbos.domain.rules.Sport
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.xtream.sportsdb.SportsDbEvent
import dev.jbos.xtream.sportsdb.SportsDbTeam
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The next matches of a team you follow, for their real kick-off times (the guide's programme
 * usually starts with the build-up). From TheSportsDB, looked up at most twice a day a team:
 * only the team's name, then its id, are sent.
 */
class FixturesRepository(
    private val searchTeams: suspend (String) -> List<SportsDbTeam>,
    private val nextEvents: suspend (String) -> List<SportsDbEvent>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val atMs: Long, val fixtures: List<Fixture>, val ok: Boolean)

    private val lock = Mutex()
    private val cache = HashMap<String, Entry>()

    /** [teamKey]'s upcoming matches ("FOOTBALL:arsenal"); empty when unknown or the lookup failed. */
    suspend fun fixtures(teamKey: String): List<Fixture> = lock.withLock {
        val now = clock()
        cache[teamKey]?.let { e -> if (now - e.atMs < if (e.ok) FRESH_MS else RETRY_MS) return@withLock e.fixtures }
        val sport = Sport.ofTeamKey(teamKey)
        val sportsDbSport = sport?.let(SPORTS_DB_SPORT::get) ?: return@withLock emptyList<Fixture>().also { cache[teamKey] = Entry(now, it, true) }
        val name = teamKey.substringAfter(':')
        val entry = try {
            val team = searchTeams(name.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) })
                .filter { it.sport.equals(sportsDbSport, ignoreCase = true) }
                .firstOrNull { Sport.teamKey(sport, it.name) == teamKey || TitleNormalizer.normalize(it.name) == name }
            if (team == null) {
                JbosLog.i(TAG, "No fixtures list for a followed ${sport.label.lowercase()} team")
                Entry(now, emptyList(), true)
            } else {
                Entry(now, nextEvents(team.id).map { Fixture(it.home, it.away, it.kickoffMs) }, true)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "Couldn't fetch fixtures", e)
            Entry(now, cache[teamKey]?.fixtures.orEmpty(), false)
        }
        cache[teamKey] = entry
        entry.fixtures
    }

    private companion object {
        const val TAG = "Fixtures"
        const val FRESH_MS = 12 * 60 * 60 * 1000L
        const val RETRY_MS = 60 * 60 * 1000L

        /** TheSportsDB's name for each sport with teams. */
        val SPORTS_DB_SPORT = mapOf(
            Sport.FOOTBALL to "Soccer",
            Sport.AMERICAN_FOOTBALL to "American Football",
            Sport.BASKETBALL to "Basketball",
            Sport.ICE_HOCKEY to "Ice Hockey",
            Sport.BASEBALL to "Baseball",
            Sport.RUGBY to "Rugby",
        )
    }
}
