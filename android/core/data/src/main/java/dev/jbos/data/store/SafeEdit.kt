package dev.jbos.data.store

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * [edit], tried again when the file write fails. DataStore writes to a temp file and renames it
 * into place; that rename can be refused for a moment when something else holds the file open.
 * Each try reads the stored values afresh, so [transform] is simply run again.
 */
internal suspend fun DataStore<Preferences>.safeEdit(transform: suspend (MutablePreferences) -> Unit): Preferences {
    var wait = 50L
    repeat(WRITE_TRIES - 1) {
        try {
            return edit(transform)
        } catch (e: IOException) {
            delay(wait)
            wait *= 2
        }
    }
    return edit(transform)
}

private const val WRITE_TRIES = 4
