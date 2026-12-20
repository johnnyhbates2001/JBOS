package dev.jbos.data.store

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.CatalogRules
import dev.jbos.xtream.LiveFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** Non-secret app settings. DataStore = async, Flow-based key/value store (SharedPreferences successor). */
class SettingsStore(context: Context) {
    private val dataStore = context.applicationContext.settingsDataStore

    private val liveFormatKey = stringPreferencesKey("live_format")
    private fun lastSyncKey(accountId: String) = longPreferencesKey("last_sync_ms:$accountId")

    val liveFormat: Flow<LiveFormat> = dataStore.data.map { prefs ->
        prefs[liveFormatKey]?.let { runCatching { LiveFormat.valueOf(it) }.getOrNull() } ?: LiveFormat.TS
    }

    suspend fun setLiveFormat(format: LiveFormat) {
        dataStore.edit { it[liveFormatKey] = format.name }
    }

    fun lastSyncEpochMs(accountId: String): Flow<Long?> = dataStore.data.map { it[lastSyncKey(accountId)] }

    suspend fun setLastSync(accountId: String, epochMs: Long) {
        dataStore.edit { it[lastSyncKey(accountId)] = epochMs }
    }

    // ---- Catalog clean-up (per account; hidden categories also per content type) ----

    private fun hiddenIdsKey(accountId: String, type: ContentType) = stringSetPreferencesKey("hidden_ids:${type.name}:$accountId")
    private fun hiddenGroupsKey(accountId: String, type: ContentType) = stringSetPreferencesKey("hidden_groups:${type.name}:$accountId")
    private fun onlyGroupsKey(accountId: String, type: ContentType) = stringSetPreferencesKey("only_groups:${type.name}:$accountId")
    private fun stripPrefixesKey(accountId: String) = booleanPreferencesKey("strip_prefixes:$accountId")

    /** The user's clean-up rules for one content type. */
    fun catalogRules(accountId: String, type: ContentType): Flow<CatalogRules> = dataStore.data.map { prefs ->
        CatalogRules(
            hiddenCategoryIds = prefs[hiddenIdsKey(accountId, type)].orEmpty(),
            hiddenGroups = prefs[hiddenGroupsKey(accountId, type)].orEmpty(),
            onlyGroups = prefs[onlyGroupsKey(accountId, type)].orEmpty(),
            renameRules = if (prefs[stripPrefixesKey(accountId)] == true) listOf(CatalogRules.COUNTRY_PREFIX) else emptyList(),
        )
    }.distinctUntilChanged()

    fun stripPrefixes(accountId: String): Flow<Boolean> = dataStore.data.map { it[stripPrefixesKey(accountId)] == true }

    suspend fun setStripPrefixes(accountId: String, enabled: Boolean) {
        dataStore.edit { it[stripPrefixesKey(accountId)] = enabled }
    }

    suspend fun setCategoriesHidden(accountId: String, type: ContentType, categoryIds: Collection<String>, hidden: Boolean) {
        dataStore.edit { prefs ->
            val key = hiddenIdsKey(accountId, type)
            val current = prefs[key].orEmpty()
            prefs[key] = if (hidden) current + categoryIds else current - categoryIds.toSet()
        }
    }

    /**
     * Changes which groups are hidden: [change] gets the current rules and returns new ones, from
     * which hidden groups and "show only" groups are saved (in one atomic edit).
     */
    suspend fun updateGroups(accountId: String, type: ContentType, change: (CatalogRules) -> CatalogRules) {
        dataStore.edit { prefs ->
            val hiddenKey = hiddenGroupsKey(accountId, type)
            val onlyKey = onlyGroupsKey(accountId, type)
            val updated = change(CatalogRules(hiddenGroups = prefs[hiddenKey].orEmpty(), onlyGroups = prefs[onlyKey].orEmpty()))
            prefs[hiddenKey] = updated.hiddenGroups
            prefs[onlyKey] = updated.onlyGroups
        }
    }

    /** Shows every category of [type] again. */
    suspend fun showAllCategories(accountId: String, type: ContentType) {
        dataStore.edit { prefs ->
            prefs.remove(hiddenIdsKey(accountId, type))
            prefs.remove(hiddenGroupsKey(accountId, type))
            prefs.remove(onlyGroupsKey(accountId, type))
        }
    }
}
