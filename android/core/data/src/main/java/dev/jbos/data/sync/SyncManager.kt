package dev.jbos.data.sync

import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.toEntity
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.AccountRepository
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.ContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class SyncStep(val label: String) {
    LIVE_CATEGORIES("Live categories"),
    LIVE_STREAMS("Live channels"),
    VOD_CATEGORIES("Movie categories"),
    VOD_STREAMS("Movies"),
}

sealed interface SyncState {
    data object Idle : SyncState
    data class Running(val step: SyncStep, val itemsInStep: Int) : SyncState {
        val stepIndex: Int get() = step.ordinal
        val totalSteps: Int get() = SyncStep.entries.size
    }
    data class Done(val liveCount: Int, val movieCount: Int) : SyncState
    data class Failed(val error: Throwable) : SyncState
}

/**
 * Downloads categories and streams into Room and exposes progress as a StateFlow.
 *
 * It runs in an app-wide scope, so leaving the sync screen does not cancel it. Streams are parsed
 * and written in batches of [BATCH] as they arrive, so memory stays flat even for 50k+ items.
 */
class SyncManager(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val settings: SettingsStore,
    private val appScope: CoroutineScope,
) {
    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state.asStateFlow()

    private var job: Job? = null

    /** Starts a sync unless one is already running. */
    fun start() {
        if (job?.isActive == true) return
        job = appScope.launch {
            _state.value = SyncState.Running(SyncStep.LIVE_CATEGORIES, 0)
            val started = System.nanoTime()
            JbosLog.i(TAG, "Sync started")
            _state.value = try {
                runSync().also {
                    JbosLog.i(TAG, "Sync finished in ${JbosLog.msSince(started)} ms: ${it.liveCount} channels, ${it.movieCount} movies")
                }
            } catch (e: CancellationException) {
                JbosLog.i(TAG, "Sync cancelled after ${JbosLog.msSince(started)} ms")
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Sync failed after ${JbosLog.msSince(started)} ms during ${(_state.value as? SyncState.Running)?.step}", e)
                SyncState.Failed(e)
            }
        }
    }

    fun reset() {
        if (job?.isActive != true) _state.value = SyncState.Idle
    }

    private suspend fun runSync(): SyncState.Done {
        val client = accounts.client()
        val accountId = client.credentials.accountId
        val gen = System.currentTimeMillis()
        val categoryDao = db.categoryDao()
        val liveDao = db.liveStreamDao()
        val vodDao = db.vodStreamDao()

        // Live categories
        var t = startStep(SyncStep.LIVE_CATEGORIES)
        val liveCats = client.liveCategories()
        categoryDao.upsertAll(liveCats.mapIndexed { i, c -> c.toEntity(accountId, ContentType.LIVE, i, gen) })
        var removed = categoryDao.deleteStale(accountId, ContentType.LIVE.name, gen)
        progress(SyncStep.LIVE_CATEGORIES, liveCats.size)
        endStep(SyncStep.LIVE_CATEGORIES, t, liveCats.size, removed)

        // Live streams (streamed)
        t = startStep(SyncStep.LIVE_STREAMS)
        val liveCount = client.liveStreams { seq ->
            var n = 0
            seq.chunked(BATCH).forEach { batch ->
                liveDao.upsertAll(batch.mapIndexed { i, s -> s.toEntity(accountId, n + i, gen) })
                n += batch.size
                progress(SyncStep.LIVE_STREAMS, n)
            }
            n
        }
        removed = liveDao.deleteStale(accountId, gen)
        endStep(SyncStep.LIVE_STREAMS, t, liveCount, removed)

        // VOD categories
        t = startStep(SyncStep.VOD_CATEGORIES)
        val vodCats = client.vodCategories()
        categoryDao.upsertAll(vodCats.mapIndexed { i, c -> c.toEntity(accountId, ContentType.MOVIE, i, gen) })
        removed = categoryDao.deleteStale(accountId, ContentType.MOVIE.name, gen)
        progress(SyncStep.VOD_CATEGORIES, vodCats.size)
        endStep(SyncStep.VOD_CATEGORIES, t, vodCats.size, removed)

        // VOD streams (streamed)
        t = startStep(SyncStep.VOD_STREAMS)
        val vodCount = client.vodStreams { seq ->
            var n = 0
            seq.chunked(BATCH).forEach { batch ->
                vodDao.upsertAll(batch.mapIndexed { i, s -> s.toEntity(accountId, n + i, gen) })
                n += batch.size
                progress(SyncStep.VOD_STREAMS, n)
            }
            n
        }
        removed = vodDao.deleteStale(accountId, gen)
        endStep(SyncStep.VOD_STREAMS, t, vodCount, removed)

        settings.setLastSync(accountId, System.currentTimeMillis())
        return SyncState.Done(liveCount, vodCount)
    }

    private fun progress(step: SyncStep, items: Int) {
        _state.value = SyncState.Running(step, items)
    }

    /** Marks [step] as running and returns its start time for [endStep]. */
    private fun startStep(step: SyncStep): Long {
        progress(step, 0)
        return System.nanoTime()
    }

    private fun endStep(step: SyncStep, startNanos: Long, count: Int, removed: Int) {
        JbosLog.i(TAG, "${step.label}: $count in ${JbosLog.msSince(startNanos)} ms ($removed stale removed)")
    }

    private companion object {
        const val BATCH = 500
        const val TAG = "Sync"
    }
}
