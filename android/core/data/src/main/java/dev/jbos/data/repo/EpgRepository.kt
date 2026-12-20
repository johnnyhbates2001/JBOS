package dev.jbos.data.repo

import androidx.room.withTransaction
import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.log.JbosLog
import dev.jbos.domain.Programme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/**
 * Programme guide for the channels on screen.
 *
 * Instead of the full XMLTV feed (often hundreds of MB for thousands of channels), we ask the
 * panel's get_short_epg for the channels actually shown (the guide's visible rows, the player's
 * current channel) and keep about the next 12 programmes (~6 hours) per channel in Room.
 * A channel is re-fetched at most every [REFRESH_MS], or sooner once its cached programmes run out.
 * Rows are keyed "s:<streamId>" so they never collide with XMLTV channel ids.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EpgRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao get() = db.epgDao()
    private val lastFetch = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val limit = Semaphore(MAX_PARALLEL)

    private fun key(streamId: Long) = "s:$streamId"

    /** Programmes overlapping [fromMs, toMs) for each stream id; re-emits as the cache fills. */
    fun programmes(streamIds: List<Long>, fromMs: Long, toMs: Long): Flow<Map<Long, List<Programme>>> =
        accounts.credentials.map { it?.accountId }.flatMapLatest { accountId ->
            if (accountId == null || streamIds.isEmpty()) flowOf(emptyMap())
            else dao.observeForChannels(accountId, streamIds.map(::key), fromMs, toMs).map { rows ->
                rows.groupBy({ it.channelId.removePrefix("s:").toLong() }, { it.toDomain() })
            }
        }

    /** The programme on now and the next one, fetching the channel's guide if needed. */
    suspend fun nowAndNext(streamId: Long): Pair<Programme?, Programme?> {
        refresh(listOf(streamId))
        val accountId = accounts.currentCredentials().accountId
        val now = clock()
        val upcoming = dao.upcoming(accountId, key(streamId), now, 2).map { it.toDomain() }
        val current = upcoming.firstOrNull()?.takeIf { it.isOnAt(now) }
        val next = if (current != null) upcoming.getOrNull(1) else upcoming.firstOrNull()
        return current to next
    }

    /** Fetches the guide for each stream that has none, or a stale or nearly exhausted one. */
    suspend fun refresh(streamIds: Collection<Long>) = coroutineScope {
        val accountId = runCatching { accounts.currentCredentials().accountId }.getOrNull() ?: return@coroutineScope
        val now = clock()
        for (id in streamIds.distinct()) {
            val k = key(id)
            val last = lastFetch[k]
            if (last != null && now - last < REFRESH_MS) {
                val covered = dao.coveredUntil(accountId, k) ?: 0L
                // A panel with no guide for this channel returns nothing: don't ask again soon.
                if (covered == 0L || covered > now + MIN_AHEAD_MS) continue
            }
            if (!inFlight.add(k)) continue
            launch {
                try {
                    limit.withPermit { fetch(accountId, id) }
                } finally {
                    inFlight.remove(k)
                }
            }
        }
    }

    private suspend fun fetch(accountId: String, streamId: Long) {
        val k = key(streamId)
        lastFetch[k] = clock()
        val listings = try {
            accounts.client().shortEpg(streamId, LISTINGS)
        } catch (e: CancellationException) {
            lastFetch.remove(k)
            throw e
        } catch (e: Exception) {
            JbosLog.w(TAG, "No guide for stream $streamId: ${e.message}")
            return
        }
        db.withTransaction {
            dao.deleteChannel(accountId, k)
            dao.insertAll(
                listings.map {
                    EpgProgrammeEntity(
                        accountId = accountId,
                        channelId = k,
                        startEpochMs = it.startEpochMs,
                        stopEpochMs = it.stopEpochMs,
                        title = it.title,
                        description = it.description,
                    )
                },
            )
        }
        // Keep the table small: programmes that ended over an hour ago are never shown.
        if (Math.floorMod(streamId, 20L) == 0L) dao.deleteEndedBefore(clock() - 60 * 60 * 1000L)
    }

    private fun EpgProgrammeEntity.toDomain() = Programme(title, description, startEpochMs, stopEpochMs)

    private companion object {
        const val TAG = "Epg"
        const val LISTINGS = 12
        const val MAX_PARALLEL = 4
        const val REFRESH_MS = 30 * 60 * 1000L
        const val MIN_AHEAD_MS = 2 * 60 * 60 * 1000L
    }
}
