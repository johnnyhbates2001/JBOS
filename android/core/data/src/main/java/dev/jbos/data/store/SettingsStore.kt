package dev.jbos.data.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jbos.xtream.LiveFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Non-secret app settings. DataStore = async, Flow-based key/value store (SharedPreferences successor). */
class SettingsStore(context: Context) {
    private val dataStore = context.applicationContext.settingsDataStore

    private val liveFormatKey = stringPreferencesKey("live_format")
    private val livePreviewsKey = booleanPreferencesKey("live_previews")
    private fun lastSyncKey(accountId: String) = longPreferencesKey("last_sync_ms:$accountId")

    val liveFormat: Flow<LiveFormat> = dataStore.data.map { prefs ->
        prefs[liveFormatKey]?.let { runCatching { LiveFormat.valueOf(it) }.getOrNull() } ?: LiveFormat.TS
    }

    suspend fun setLiveFormat(format: LiveFormat) {
        dataStore.edit { it[liveFormatKey] = format.name }
    }

    /** Muted live previews in the guide and on Home. Off for providers that allow one connection. */
    val livePreviews: Flow<Boolean> = dataStore.data.map { it[livePreviewsKey] ?: true }

    suspend fun setLivePreviews(enabled: Boolean) {
        dataStore.edit { it[livePreviewsKey] = enabled }
    }

    fun lastSyncEpochMs(accountId: String): Flow<Long?> = dataStore.data.map { it[lastSyncKey(accountId)] }

    suspend fun setLastSync(accountId: String, epochMs: Long) {
        dataStore.edit { it[lastSyncKey(accountId)] = epochMs }
    }
}
