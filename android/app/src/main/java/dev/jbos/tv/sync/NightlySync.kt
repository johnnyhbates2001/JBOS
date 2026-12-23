package dev.jbos.tv.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.GuideState
import dev.jbos.data.store.BackgroundSyncRun
import dev.jbos.data.sync.SyncState
import dev.jbos.tv.JbosApp
import dev.jbos.tv.di.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * The nightly background sync: around [HOUR] am, when the device is idle and online, it runs the
 * same catalog sync and guide update as "Sync now". A failed sync keeps the old catalog, as a
 * manual one does. Settings can turn it off.
 *
 * Each run is booked for one night and books the next as it ends, worked out from the clock each
 * time: a repeating 24-hour job would start a night late and drift later every night.
 */
object NightlySync {
    const val WORK_NAME = "nightly-sync-once"
    /** The repeating job used before, cancelled wherever it is still booked. */
    private const val OLD_WORK_NAME = "nightly-sync"
    const val HOUR = 4
    /** A run this recent means tonight's is done (one stopped part-way and booked again by Android). */
    const val RAN_RECENTLY_MS = 12 * 60 * 60 * 1000L
    private const val TAG = "NightlySync"

    /** How long from [now] until the next [hour]:00 (tomorrow's if it's already past). */
    fun delayUntilNext(now: ZonedDateTime, hour: Int = HOUR): Duration {
        var next = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    /** Books the next run (keeping one already booked) or cancels it. */
    fun apply(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        work.cancelUniqueWork(OLD_WORK_NAME)
        if (!enabled) {
            work.cancelUniqueWork(WORK_NAME)
            JbosLog.i(TAG, "Nightly sync off")
            return
        }
        book(context, ExistingWorkPolicy.KEEP)
    }

    /**
     * Books the run for the coming [HOUR] am. From the run itself, [ExistingWorkPolicy.APPEND_OR_REPLACE]
     * queues it after the one running, so its wait starts as that one ends.
     */
    internal fun book(context: Context, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<NightlySyncWorker>()
            .setInitialDelay(delayUntilNext(ZonedDateTime.now()).toMinutes(), TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresDeviceIdle(true)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
    }
}

class NightlySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as JbosApp).container
        if (!container.settingsStore.nightlySync.first()) return Result.success() // off: not booked again
        if (container.accountRepository.credentials.first() == null) return next()
        // Already ran tonight: this is a run stopped part-way (the TV woke) that Android booked
        // again. The sync it started carried on and was recorded, so not twice.
        val last = container.settingsStore.lastBackgroundSync.first()
        if (last != null && System.currentTimeMillis() - last.atEpochMs in 0 until NightlySync.RAN_RECENTLY_MS) {
            JbosLog.i(TAG, "Nightly sync already ran tonight")
            return next()
        }
        // A sync already under way (Sync now, or the first one) is joined, and its screen keeps its result.
        val joined = container.syncManager.isRunning
        JbosLog.i(TAG, if (joined) "Nightly sync joining the sync under way" else "Nightly sync started")
        try {
            val sync = container.syncManager.syncAndWait()
            record(container, sync, joined)
        } catch (e: CancellationException) {
            // Stopped (the TV woke, or it went offline): the sync goes on in the app. Its result
            // is still recorded when it ends, so the run Android books again knows.
            container.appScope.launch {
                runCatching { record(container, container.syncManager.awaitCurrent(), joined) }
                    .onFailure { JbosLog.w(TAG, "Couldn't record the nightly sync", it) }
            }
            throw e
        }
        return next()
    }

    private suspend fun record(container: AppContainer, sync: SyncState, joined: Boolean) {
        // A successful sync starts the guide update by itself; otherwise update the guide anyway.
        if (sync !is SyncState.Done) container.epgRepository.refresh()
        val guide = container.epgRepository.awaitRefresh()
        // Also started after the sync, but awaited here so it finishes while the worker runs.
        if (sync is SyncState.Done) runCatching { container.catalogRepository.checkNewEpisodes() }
        val ok = sync is SyncState.Done && guide !is GuideState.Failed
        JbosLog.i(TAG, "Nightly sync ${if (ok) "finished" else "failed"} (catalog: ${sync::class.simpleName}, guide: ${guide::class.simpleName})")
        container.settingsStore.setLastBackgroundSync(BackgroundSyncRun(System.currentTimeMillis(), ok))
        // Back to idle only for its own sync: one joined is the sync screen's to show.
        if (!joined) container.syncManager.reset()
    }

    /** Books tomorrow night's run, then ends this one. */
    private fun next(): Result {
        NightlySync.book(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    private companion object { const val TAG = "NightlySync" }
}
