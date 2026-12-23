package dev.jbos.tv.ui.common

import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.domain.ContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Favourites on and off from a grid or the guide, with Undo for the last removal. A press counts
 * from what was asked last, not only from [saved], which lags a quick second press; the saves run
 * one after another, in the order pressed. A failed save is logged, never thrown: a database error
 * mustn't crash the app from a key press.
 */
class FavouriteToggles(
    private val scope: CoroutineScope,
    private val type: ContentType,
    private val library: LibraryRepository,
    private val saved: StateFlow<Set<Long>>,
) {
    /** Asked for and not in [saved] yet: on (true) or off. Used on the main thread only. */
    private val pending = HashMap<Long, Boolean>()
    private val saves = Mutex()
    private var lastRemoval: Pair<Long, Deferred<(suspend () -> Unit)?>>? = null

    init {
        // Saved as asked: the list says so from now on.
        scope.launch { saved.collect { ids -> pending.entries.removeAll { (id, on) -> (id in ids) == on } } }
    }

    fun isFavourite(id: Long): Boolean = pending[id] ?: (id in saved.value)

    /** Returns whether [id] is now a favourite. */
    fun toggle(id: Long): Boolean {
        val on = !isFavourite(id)
        if (on) add(id) else remove(id)
        return on
    }

    fun add(id: Long) {
        pending[id] = true
        scope.launch { saves.withLock { safely(id, "add") { library.setFavorite(type, id, true) } } }
    }

    /**
     * Takes [id] out (the Watchlist's Remove): never puts it in. Returns whether Undo now puts
     * back [id]; false when it was on its way out already (Undo stays with that removal's toast).
     */
    fun remove(id: Long): Boolean {
        if (pending[id] == false) return lastRemoval?.first == id
        pending[id] = false
        lastRemoval = id to scope.async { saves.withLock { safely(id, "remove") { library.removeFavorite(type, id) } } }
        return true
    }

    /** Puts back the favourite removed last, in its old place. */
    fun undo() {
        val (id, removal) = lastRemoval ?: return
        lastRemoval = null
        pending[id] = true
        scope.launch {
            val putBack = removal.await()
            if (putBack == null) { pending.remove(id); return@launch }
            saves.withLock { safely(id, "put back") { putBack() } }
        }
    }

    private suspend fun <T> safely(id: Long, what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        JbosLog.w(TAG, "Couldn't $what a favourite", e)
        pending.remove(id) // back to what's saved
        null
    }

    private companion object { const val TAG = "Favourites" }
}
