package dev.jbos.tv.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.GuideState
import dev.jbos.data.store.BackgroundSyncRun
import dev.jbos.data.sync.SyncState
import dev.jbos.tv.JbosApp
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * The nightly background sync: around [HOUR] am, when the device is idle and online, it runs the
 * same catalog sync and guide update as "Sync now". A failed sync keeps the old catalog, as a
 * manual one does. Settings can turn it off.
 */
object NightlySync {
    const val WORK_NAME = "nightly-sync"
    const val HOUR = 4
    private const val TAG = "NightlySync"

    /** How long from [now] until the next [hour]:00 (tomorrow's if it's already past). */
    fun delayUntilNext(now: ZonedDateTime, hour: Int = HOUR): Duration {
        var next = now.withHour(hour).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    /** Schedules (keeping an existing schedule) or cancels the nightly job. */
    fun apply(context: Context, enabled: Boolean) {
        val work = WorkManager.getInstance(context)
        if (!enabled) {
            work.cancelUniqueWork(WORK_NAME)
            JbosLog.i(TAG, "Nightly sync off")
            return
        }
        val request = PeriodicWorkRequestBuilder<NightlySyncWorker>(24, TimeUnit.HOURS, 3, TimeUnit.HOURS)
            .setInitialDelay(delayUntilNext(ZonedDateTime.now()).toMinutes(), TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresDeviceIdle(true)
                    .build(),
            )
            .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

class NightlySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as JbosApp).container
        if (container.accountRepository.credentials.first() == null) return Result.success()
        if (!container.settingsStore.nightlySync.first()) return Result.success()
        JbosLog.i(TAG, "Nightly sync started")
        val sync = container.syncManager.syncAndWait()
        // A successful sync starts the guide update by itself; otherwise update the guide anyway.
        if (sync !is SyncState.Done) container.epgRepository.refresh()
        val guide = container.epgRepository.awaitRefresh()
        // Also started after the sync, but awaited here so it finishes while the worker runs.
        if (sync is SyncState.Done) runCatching { container.catalogRepository.checkNewEpisodes() }
        val ok = sync is SyncState.Done && guide !is GuideState.Failed
        JbosLog.i(TAG, "Nightly sync ${if (ok) "finished" else "failed"} (catalog: ${sync::class.simpleName}, guide: ${guide::class.simpleName})")
        container.settingsStore.setLastBackgroundSync(BackgroundSyncRun(System.currentTimeMillis(), ok))
        container.syncManager.reset()
        return Result.success()
    }

    private companion object { const val TAG = "NightlySync" }
}
