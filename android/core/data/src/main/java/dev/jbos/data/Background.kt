package dev.jbos.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Threads for work nobody is waiting on (warming the genre indexes, keying titles), at a lower
 * priority than the UI and render threads. The Stick has four slow cores: on the shared
 * Dispatchers.Default pool, warming up took the CPU from the first moves around Home.
 *
 * Nice 9, one step short of Android's "background" priority: that one also moves the thread
 * into a cgroup capped at a few percent of the CPU, which would make the warm-up crawl. At 9 the
 * UI threads get about ten times the CPU when both want it, and idle cores still go to this.
 */
object Background {
    val dispatcher: CoroutineDispatcher = Executors.newFixedThreadPool(2) { task ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND + android.os.Process.THREAD_PRIORITY_MORE_FAVORABLE)
            task.run()
        }, "jbos-background").apply { isDaemon = true }
    }.asCoroutineDispatcher()
}
