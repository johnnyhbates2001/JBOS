package dev.jbos.data.store

import dev.jbos.domain.rules.HomeLayout
import dev.jbos.domain.rules.Profile
import dev.jbos.domain.rules.Profiles
import dev.jbos.domain.rules.ShowMarkers
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.CatalogRules
import dev.jbos.domain.rules.CategoryFormat
import dev.jbos.domain.rules.SortOrder
import dev.jbos.xtream.LiveFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

enum class SubtitleSize(val label: String) { SMALL("Small"), MEDIUM("Medium"), LARGE("Large") }

/** How the picture fills the screen: whole picture with bars, cropped to fill, or stretched. */
enum class PictureMode(val label: String) {
    FIT("Fit"), ZOOM("Zoom"), STRETCH("Stretch");

    fun next(): PictureMode = entries[(ordinal + 1) % entries.size]
}

/**
 * The viewer's subtitle choice, remembered across movies and episodes.
 * [language] is the language of the track last chosen (an IETF tag such as "en"), or null when
 * that track didn't say: then tracks without a language are picked.
 */
data class SubtitlePrefs(
    val enabled: Boolean = false,
    val language: String? = null,
    val size: SubtitleSize = SubtitleSize.MEDIUM,
    /** The language to look for online when a stream has none in it (OpenSubtitles' code, e.g. "en", "pt-BR"). */
    val online: String = "en",
)

/** One run of the nightly background sync. */
data class BackgroundSyncRun(val atEpochMs: Long, val ok: Boolean)

/**
 * Non-secret app settings. DataStore = async, Flow-based key/value store (SharedPreferences successor).
 * [dataStore]: the app's one settings file; tests give each run its own (the shared one stays
 * pointed at the first test's folder, which later runs can no longer write to).
 */
class SettingsStore private constructor(
    private val dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
) {
    constructor(context: Context) : this(context.applicationContext.settingsDataStore)

    companion object {
        private val ownFiles = HashMap<String, androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>>()

        /** Tests: settings kept in [file]. One DataStore per file, as DataStore refuses a second on an open file. */
        fun ofOwnFile(file: java.io.File): SettingsStore = SettingsStore(
            synchronized(ownFiles) { ownFiles.getOrPut(file.absolutePath) { androidx.datastore.preferences.core.PreferenceDataStoreFactory.create { file } } },
        )
    }

    private val liveFormatKey = stringPreferencesKey("live_format")
    private val livePreviewsKey = booleanPreferencesKey("live_previews")
    private val matchFrameRateKey = booleanPreferencesKey("match_frame_rate")
    private val nightlySyncKey = booleanPreferencesKey("nightly_sync")
    private val navigationSoundsKey = booleanPreferencesKey("navigation_sounds")
    private val autoplayNextKey = booleanPreferencesKey("autoplay_next_episode")
    private val autoSkipIntrosKey = booleanPreferencesKey("auto_skip_intros")
    private val backgroundSyncKey = stringPreferencesKey("background_sync") // "<epoch ms>:ok" or "<epoch ms>:failed"

    private val subtitlesKey = stringPreferencesKey("subtitles") // "off", "on:<lang>" or "on:"
    private val subtitleSizeKey = stringPreferencesKey("subtitle_size")
    private val onlineSubtitlesKey = stringPreferencesKey("subtitle_online_language")
    private val audioLanguageKey = stringPreferencesKey("audio_language")
    private fun lastChannelKey(accountId: String) = stringPreferencesKey("last_channel:$accountId") // "<id>:<epoch ms>"
    private fun recentChannelsKey(accountId: String) = stringPreferencesKey("recent_channels:$accountId") // "<id>,<id>,…"
    /** [scope]: "vod" for movies and episodes, or "live:<accountId>:<channelId>" per channel. */
    private fun pictureModeKey(scope: String) = stringPreferencesKey("picture_mode:$scope")
    private fun showMarkersKey(accountId: String, seriesId: Long) = stringPreferencesKey("show_markers:$accountId:$seriesId")
    private fun lastSyncKey(accountId: String) = longPreferencesKey("last_sync_ms:$accountId")
    private fun profilesKey(accountId: String) = stringPreferencesKey("profiles:$accountId") // see Profiles.encode
    private fun activeProfileKey(accountId: String) = longPreferencesKey("active_profile:$accountId")

    val liveFormat: Flow<LiveFormat> = dataStore.data.map { prefs ->
        prefs[liveFormatKey]?.let { runCatching { LiveFormat.valueOf(it) }.getOrNull() } ?: LiveFormat.TS
    }

    suspend fun setLiveFormat(format: LiveFormat) {
        dataStore.safeEdit { it[liveFormatKey] = format.name }
    }

    /** Muted live previews in the guide and on Home. Off for providers that allow one connection. */
    val livePreviews: Flow<Boolean> = dataStore.data.map { it[livePreviewsKey] ?: true }

    suspend fun setLivePreviews(enabled: Boolean) {
        dataStore.safeEdit { it[livePreviewsKey] = enabled }
    }

    /** Switch the TV's refresh rate to the video's while playing (TODO 41). */
    val matchFrameRate: Flow<Boolean> = dataStore.data.map { it[matchFrameRateKey] ?: true }

    suspend fun setMatchFrameRate(enabled: Boolean) {
        dataStore.safeEdit { it[matchFrameRateKey] = enabled }
    }

    /** Soft clicks when moving around the menus (they also follow the TV's own sound setting). On by default. */
    val navigationSounds: Flow<Boolean> = dataStore.data.map { it[navigationSoundsKey] ?: true }.distinctUntilChanged()

    suspend fun setNavigationSounds(enabled: Boolean) {
        dataStore.safeEdit { it[navigationSoundsKey] = enabled }
    }

    /** Near an episode's end, the next one starts by itself after a countdown. On by default; off, it waits for OK. */
    val autoplayNext: Flow<Boolean> = dataStore.data.map { it[autoplayNextKey] ?: true }.distinctUntilChanged()

    /** Intros and recaps skipped without asking, once an episode. Off by default: a learned intro can be wrong. */
    val autoSkipIntros: Flow<Boolean> = dataStore.data.map { it[autoSkipIntrosKey] ?: false }.distinctUntilChanged()

    suspend fun setAutoSkipIntros(enabled: Boolean) {
        dataStore.safeEdit { it[autoSkipIntrosKey] = enabled }
    }

    suspend fun setAutoplayNext(enabled: Boolean) {
        dataStore.safeEdit { it[autoplayNextKey] = enabled }
    }

    /** The nightly background sync of the catalog and guide. On unless turned off. */
    val nightlySync: Flow<Boolean> = dataStore.data.map { it[nightlySyncKey] ?: true }.distinctUntilChanged()

    suspend fun setNightlySync(enabled: Boolean) {
        dataStore.safeEdit { it[nightlySyncKey] = enabled }
    }

    /** The last background sync: when it ran and whether it worked; null before the first. */
    val lastBackgroundSync: Flow<BackgroundSyncRun?> = dataStore.data.map { prefs ->
        val (at, result) = prefs[backgroundSyncKey]?.split(':')?.takeIf { it.size == 2 } ?: return@map null
        at.toLongOrNull()?.let { BackgroundSyncRun(it, result == "ok") }
    }

    suspend fun setLastBackgroundSync(run: BackgroundSyncRun) {
        dataStore.safeEdit { it[backgroundSyncKey] = "${run.atEpochMs}:${if (run.ok) "ok" else "failed"}" }
    }

    val subtitles: Flow<SubtitlePrefs> = dataStore.data.map { prefs ->
        val choice = prefs[subtitlesKey]
        SubtitlePrefs(
            enabled = choice?.startsWith("on:") == true,
            language = choice?.removePrefix("on:")?.takeIf { choice.startsWith("on:") && it.isNotBlank() },
            size = prefs[subtitleSizeKey]?.let { runCatching { SubtitleSize.valueOf(it) }.getOrNull() } ?: SubtitleSize.MEDIUM,
            online = prefs[onlineSubtitlesKey] ?: "en",
        )
    }

    /** Turns subtitles off, or on in [language] (null: tracks that don't name a language). */
    suspend fun setSubtitles(enabled: Boolean, language: String?) {
        dataStore.safeEdit { it[subtitlesKey] = if (enabled) "on:" + language.orEmpty() else "off" }
    }

    /** The language of the audio track last picked (an IETF tag such as "en"), or null. */
    val audioLanguage: Flow<String?> = dataStore.data.map { it[audioLanguageKey] }

    suspend fun setAudioLanguage(language: String) {
        dataStore.safeEdit { it[audioLanguageKey] = language }
    }

    suspend fun setSubtitleSize(size: SubtitleSize) {
        dataStore.safeEdit { it[subtitleSizeKey] = size.name }
    }

    /** The language to look for subtitles in online (OpenSubtitles' code). */
    suspend fun setOnlineSubtitleLanguage(code: String) {
        dataStore.safeEdit { it[onlineSubtitlesKey] = code }
    }

    // ---- Profiles (TODO 10) ----

    /** The account's profiles, Household first. */
    fun profiles(accountId: String): Flow<List<Profile>> =
        dataStore.data.map { Profiles.decode(it[profilesKey(accountId)]) }.distinctUntilChanged()

    suspend fun updateProfiles(accountId: String, change: (List<Profile>) -> List<Profile>) {
        dataStore.safeEdit { it[profilesKey(accountId)] = Profiles.encode(change(Profiles.decode(it[profilesKey(accountId)]))) }
    }

    /** The profile in use, Household until another is picked. */
    fun activeProfileId(accountId: String): Flow<Long> =
        dataStore.data.map { it[activeProfileKey(accountId)] ?: Profile.HOUSEHOLD_ID }.distinctUntilChanged()

    suspend fun setActiveProfile(accountId: String, profileId: Long) {
        dataStore.safeEdit { it[activeProfileKey(accountId)] = profileId }
    }

    /** Forgets a deleted profile's own settings: its last and recent channels and recent searches. */
    suspend fun forgetLibrary(libraryId: String) {
        dataStore.safeEdit {
            it.remove(lastChannelKey(libraryId))
            it.remove(recentChannelsKey(libraryId))
            it.remove(recentSearchesKey(libraryId))
            it.remove(sportTeamsKey(libraryId))
            ContentType.entries.forEach { type -> it.remove(stringPreferencesKey("for_you:${type.name}:$libraryId")) }
            it.remove(longPreferencesKey("for_you_at:$libraryId"))
        }
    }

    // [accountId] in the next few is a profile's library id (Profiles.libraryId): each person has their own.

    /** The last live channel watched and when, for Continue watching; null when none or removed. */
    fun lastChannel(accountId: String): Flow<Pair<Long, Long>?> = dataStore.data.map { prefs ->
        prefs[lastChannelKey(accountId)]?.split(':')?.takeIf { it.size == 2 }?.let { (id, at) ->
            id.toLongOrNull()?.let { channelId -> at.toLongOrNull()?.let { channelId to it } }
        }
    }

    suspend fun setLastChannel(accountId: String, channelId: Long?, atMs: Long = System.currentTimeMillis()) {
        dataStore.safeEdit {
            if (channelId == null) {
                it.remove(lastChannelKey(accountId))
            } else {
                it[lastChannelKey(accountId)] = "$channelId:$atMs"
                // Also the newest of the recent channels.
                val recent = listOf(channelId) + parseRecent(it[recentChannelsKey(accountId)]).filter { id -> id != channelId }
                it[recentChannelsKey(accountId)] = recent.take(RECENT_CHANNELS).joinToString(",")
            }
        }
    }

    /** The last [RECENT_CHANNELS] live channels watched, newest first (the first is the last channel). */
    fun recentChannels(accountId: String): Flow<List<Long>> =
        dataStore.data.map { parseRecent(it[recentChannelsKey(accountId)]) }.distinctUntilChanged()

    /** Takes [channelId] off the recent channels (null: all of them). */
    suspend fun removeRecentChannel(accountId: String, channelId: Long?) {
        dataStore.safeEdit {
            if (channelId == null) it.remove(recentChannelsKey(accountId))
            else it[recentChannelsKey(accountId)] = parseRecent(it[recentChannelsKey(accountId)]).filter { id -> id != channelId }.joinToString(",")
        }
    }

    private fun parseRecent(value: String?): List<Long> = value.orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    suspend fun pictureMode(scope: String): PictureMode =
        dataStore.data.first()[pictureModeKey(scope)]?.let { runCatching { PictureMode.valueOf(it) }.getOrNull() } ?: PictureMode.FIT

    suspend fun setPictureMode(scope: String, mode: PictureMode) {
        dataStore.safeEdit { if (mode == PictureMode.FIT) it.remove(pictureModeKey(scope)) else it[pictureModeKey(scope)] = mode.name }
    }

    /** What has been learned about a show's intro and credits (see EpisodeMarkers). */
    suspend fun showMarkers(accountId: String, seriesId: Long): ShowMarkers =
        ShowMarkers.decode(dataStore.data.first()[showMarkersKey(accountId, seriesId)])

    suspend fun setShowMarkers(accountId: String, seriesId: Long, markers: ShowMarkers) {
        dataStore.safeEdit { it[showMarkersKey(accountId, seriesId)] = markers.encode() }
    }

    fun lastSyncEpochMs(accountId: String): Flow<Long?> = dataStore.data.map { it[lastSyncKey(accountId)] }

    suspend fun setLastSync(accountId: String, epochMs: Long) {
        dataStore.safeEdit { it[lastSyncKey(accountId)] = epochMs }
    }

    // ---- Catalog clean-up (per account; hidden categories also per content type) ----

    private fun hiddenIdsKey(accountId: String, type: ContentType) = stringSetPreferencesKey("hidden_ids:${type.name}:$accountId")
    private fun hiddenGroupsKey(accountId: String, type: ContentType) = stringSetPreferencesKey("hidden_groups:${type.name}:$accountId")
    private fun onlyGroupsKey(accountId: String, type: ContentType) = stringSetPreferencesKey("only_groups:${type.name}:$accountId")
    private fun stripPrefixesKey(accountId: String) = booleanPreferencesKey("strip_prefixes:$accountId")
    private fun hiddenFormatsKey(accountId: String) = stringSetPreferencesKey("hidden_formats:$accountId")
    private fun showSeparatorsKey(accountId: String) = booleanPreferencesKey("show_separators:$accountId")
    // Ordered, so a comma-separated string rather than a set. Category ids are numeric.
    private fun pinnedKey(accountId: String, type: ContentType) = stringPreferencesKey("pinned:${type.name}:$accountId")
    private fun hideDeadChannelsKey(accountId: String) = booleanPreferencesKey("hide_dead_channels:$accountId")
    private fun providerCategoriesKey(accountId: String) = booleanPreferencesKey("provider_categories:$accountId")
    private fun versionPicksKey(accountId: String) = stringSetPreferencesKey("movie_version_picks:$accountId")
    private fun sortOrderKey(accountId: String, type: ContentType) = stringPreferencesKey("sort_order:${type.name}:$accountId")
    private fun recentSearchesKey(accountId: String) = stringPreferencesKey("recent_searches:$accountId")
    private fun sportTeamsKey(libraryId: String) = stringPreferencesKey("sport_teams:$libraryId")
    private fun epgImportedKey(accountId: String) = longPreferencesKey("epg_imported_ms:$accountId")
    private fun homeLayoutKey(accountId: String) = stringPreferencesKey("home_layout:$accountId")

    /** The home page's rows: order, hidden ones and pinned categories (see [HomeLayout]). */
    fun homeLayout(accountId: String): Flow<HomeLayout> = dataStore.data
        .map { prefs -> HomeLayout.parse(prefs[homeLayoutKey(accountId)]) }
        .distinctUntilChanged()

    suspend fun updateHomeLayout(accountId: String, change: (HomeLayout) -> HomeLayout) {
        dataStore.safeEdit { prefs -> prefs[homeLayoutKey(accountId)] = change(HomeLayout.parse(prefs[homeLayoutKey(accountId)])).encode() }
    }

    private fun followsKey(accountId: String) = stringPreferencesKey("follows:$accountId") // one keyword per line

    /** Keywords the user follows ("Arsenal", "Formula 1"), for "Coming up for you" on Home. */
    fun follows(accountId: String): Flow<List<String>> = dataStore.data
        .map { prefs -> prefs[followsKey(accountId)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty() }
        .distinctUntilChanged()

    suspend fun setFollows(accountId: String, keywords: List<String>) {
        dataStore.safeEdit { prefs ->
            val clean = keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            if (clean.isEmpty()) prefs.remove(followsKey(accountId)) else prefs[followsKey(accountId)] = clean.joinToString("\n")
        }
    }

    private fun remindersKey(accountId: String) = stringPreferencesKey("reminders:$accountId") // one per line, fields tab-separated
    private val remindFollowsKey = booleanPreferencesKey("remind_follows")

    /** Programmes the user asked to be reminded of, as stored lines (see [Reminder]). */
    fun reminderLines(accountId: String): Flow<List<String>> = dataStore.data
        .map { prefs -> prefs[remindersKey(accountId)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty() }
        .distinctUntilChanged()

    suspend fun updateReminderLines(accountId: String, change: (List<String>) -> List<String>) {
        dataStore.safeEdit { prefs ->
            val now = prefs[remindersKey(accountId)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            val next = change(now)
            if (next.isEmpty()) prefs.remove(remindersKey(accountId)) else prefs[remindersKey(accountId)] = next.joinToString("\n")
        }
    }

    /** Whether programmes matching what you follow (keywords and Sport teams) pop up as they start. On by default. */
    val remindFollows: Flow<Boolean> = dataStore.data.map { it[remindFollowsKey] ?: true }.distinctUntilChanged()

    suspend fun setRemindFollows(on: Boolean) {
        dataStore.safeEdit { it[remindFollowsKey] = on }
    }

    /** The user's clean-up rules for one content type. */
    fun catalogRules(accountId: String, type: ContentType): Flow<CatalogRules> = dataStore.data.map { prefs ->
        CatalogRules(
            hiddenCategoryIds = prefs[hiddenIdsKey(accountId, type)].orEmpty(),
            hiddenGroups = prefs[hiddenGroupsKey(accountId, type)].orEmpty(),
            onlyGroups = prefs[onlyGroupsKey(accountId, type)].orEmpty(),
            renameRules = if (prefs[stripPrefixesKey(accountId)] == true) listOf(CatalogRules.COUNTRY_PREFIX) else emptyList(),
            hiddenFormats = prefs[hiddenFormatsKey(accountId)].orEmpty()
                .mapNotNull { runCatching { CategoryFormat.valueOf(it) }.getOrNull() }.toSet(),
            pinnedCategoryIds = prefs[pinnedKey(accountId, type)].toIdList(),
            hideSeparators = prefs[showSeparatorsKey(accountId)] != true,
            sortOrder = prefs[sortOrderKey(accountId, type)]
                ?.let { runCatching { SortOrder.valueOf(it) }.getOrNull() } ?: defaultSort(type),
        )
    }.distinctUntilChanged()

    /** How a section's categories are sorted (Movies or TV Shows); the default ([defaultSort]) is not stored. */
    suspend fun setSortOrder(accountId: String, type: ContentType, order: SortOrder) {
        dataStore.safeEdit { prefs ->
            if (order == defaultSort(type)) prefs.remove(sortOrderKey(accountId, type))
            else prefs[sortOrderKey(accountId, type)] = order.name
        }
    }

    /** Films and shows: most popular first (TODO 26). Channels: the provider's order. */
    private fun defaultSort(type: ContentType) = if (type == ContentType.LIVE) SortOrder.PROVIDER else SortOrder.POPULAR

    /** Whether the guide hides channels that failed to play recently (otherwise they are greyed out). */
    /** Browse by the provider's own categories instead of JBOS's genres (TODO 43). Off by default. */
    fun providerCategories(accountId: String): Flow<Boolean> = dataStore.data.map { it[providerCategoriesKey(accountId)] == true }.distinctUntilChanged()

    suspend fun setProviderCategories(accountId: String, on: Boolean) {
        dataStore.safeEdit { if (on) it[providerCategoriesKey(accountId)] = true else it.remove(providerCategoriesKey(accountId)) }
    }

    fun hideDeadChannels(accountId: String): Flow<Boolean> = dataStore.data.map { it[hideDeadChannelsKey(accountId)] == true }.distinctUntilChanged()

    suspend fun setHideDeadChannels(accountId: String, hide: Boolean) {
        dataStore.safeEdit { if (hide) it[hideDeadChannelsKey(accountId)] = true else it.remove(hideDeadChannelsKey(accountId)) }
    }

    /** Stream ids of the movie copies the user picked on a detail page: they stand for their title in the grid. */
    fun movieVersionPicks(accountId: String): Flow<Set<Long>> = dataStore.data
        .map { prefs -> prefs[versionPicksKey(accountId)].orEmpty().mapNotNull { it.toLongOrNull() }.toSet() }
        .distinctUntilChanged()

    /** Remembers [picked] as the copy to show for its title, forgetting [others] (the same title's other copies). */
    suspend fun pickMovieVersion(accountId: String, picked: Long, others: Collection<Long>) {
        dataStore.safeEdit { prefs ->
            val drop = others.mapTo(HashSet()) { it.toString() }
            prefs[versionPicksKey(accountId)] = prefs[versionPicksKey(accountId)].orEmpty() - drop + picked.toString()
        }
    }

    fun stripPrefixes(accountId: String): Flow<Boolean> = dataStore.data.map { it[stripPrefixesKey(accountId)] == true }

    suspend fun setStripPrefixes(accountId: String, enabled: Boolean) {
        dataStore.safeEdit { it[stripPrefixesKey(accountId)] = enabled }
    }

    private fun hideWatchedFilmsKey(accountId: String) = booleanPreferencesKey("hide_watched_films:$accountId")

    /** Movies: films watched (to the end, or marked) are left out of the grids. Off by default. */
    fun hideWatchedFilms(accountId: String): Flow<Boolean> = dataStore.data.map { it[hideWatchedFilmsKey(accountId)] == true }.distinctUntilChanged()

    suspend fun setHideWatchedFilms(accountId: String, hide: Boolean) {
        dataStore.safeEdit { prefs ->
            if (hide) prefs[hideWatchedFilmsKey(accountId)] = true else prefs.remove(hideWatchedFilmsKey(accountId))
        }
    }

    suspend fun setCategoriesHidden(accountId: String, type: ContentType, categoryIds: Collection<String>, hidden: Boolean) {
        dataStore.safeEdit { prefs ->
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
        dataStore.safeEdit { prefs ->
            val hiddenKey = hiddenGroupsKey(accountId, type)
            val onlyKey = onlyGroupsKey(accountId, type)
            val updated = change(CatalogRules(hiddenGroups = prefs[hiddenKey].orEmpty(), onlyGroups = prefs[onlyKey].orEmpty()))
            prefs[hiddenKey] = updated.hiddenGroups
            prefs[onlyKey] = updated.onlyGroups
        }
    }

    fun hiddenFormats(accountId: String): Flow<Set<CategoryFormat>> = dataStore.data.map { prefs ->
        prefs[hiddenFormatsKey(accountId)].orEmpty().mapNotNull { runCatching { CategoryFormat.valueOf(it) }.getOrNull() }.toSet()
    }

    suspend fun setFormatHidden(accountId: String, format: CategoryFormat, hidden: Boolean) {
        dataStore.safeEdit { prefs ->
            val current = prefs[hiddenFormatsKey(accountId)].orEmpty()
            prefs[hiddenFormatsKey(accountId)] = if (hidden) current + format.name else current - format.name
        }
    }

    fun hideSeparators(accountId: String): Flow<Boolean> = dataStore.data.map { it[showSeparatorsKey(accountId)] != true }

    suspend fun setHideSeparators(accountId: String, hide: Boolean) {
        dataStore.safeEdit { it[showSeparatorsKey(accountId)] = !hide }
    }

    /** Pins [categoryId] to the top (after earlier pins), or unpins it. */
    suspend fun setPinned(accountId: String, type: ContentType, categoryId: String, pinned: Boolean) {
        dataStore.safeEdit { prefs ->
            val current = prefs[pinnedKey(accountId, type)].toIdList()
            val updated = if (pinned) (current - categoryId) + categoryId else current - categoryId
            prefs[pinnedKey(accountId, type)] = updated.joinToString(",")
        }
    }

    // ---- Search and TV guide ----

    fun recentSearches(accountId: String): Flow<List<String>> = dataStore.data.map { prefs ->
        prefs[recentSearchesKey(accountId)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    }

    /** Remembers [query] as the most recent search (newest first, at most [MAX_RECENT]). */
    suspend fun addRecentSearch(accountId: String, query: String) {
        val q = query.trim().replace('\n', ' ')
        if (q.isEmpty()) return
        dataStore.safeEdit { prefs ->
            val current = prefs[recentSearchesKey(accountId)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            val updated = (listOf(q) + current.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_RECENT)
            prefs[recentSearchesKey(accountId)] = updated.joinToString("\n")
        }
    }

    suspend fun clearRecentSearches(accountId: String) {
        dataStore.safeEdit { it.remove(recentSearchesKey(accountId)) }
    }

    /** A profile's Trakt recommendations the provider has (TODO 26), for Movies ([type] MOVIE) or TV Shows. */
    fun forYou(libraryId: String, type: ContentType): Flow<ForYouList> = dataStore.data.map { prefs ->
        ForYouList.parse(prefs[stringPreferencesKey("for_you:${type.name}:$libraryId")])
    }.distinctUntilChanged()

    suspend fun setForYou(libraryId: String, type: ContentType, list: ForYouList) {
        dataStore.safeEdit { it[stringPreferencesKey("for_you:${type.name}:$libraryId")] = list.encode() }
    }

    /** Forgets a profile's recommendations (changes nothing when it has none). */
    suspend fun clearForYou(libraryId: String) {
        val keys = ContentType.entries.map { stringPreferencesKey("for_you:${it.name}:$libraryId") } + longPreferencesKey("for_you_at:$libraryId")
        if (dataStore.data.first().let { prefs -> keys.none { it in prefs } }) return
        dataStore.safeEdit { prefs -> keys.forEach { prefs.remove(it) } }
    }

    /** When a profile's recommendations were last worked out (0: never). */
    fun forYouAt(libraryId: String): Flow<Long> = dataStore.data.map { it[longPreferencesKey("for_you_at:$libraryId")] ?: 0L }

    suspend fun setForYouAt(libraryId: String, atMs: Long) {
        dataStore.safeEdit { it[longPreferencesKey("for_you_at:$libraryId")] = atMs }
    }

    /** The teams a profile follows in Sport (TODO 50): their team keys, in the order picked. */
    fun sportTeams(libraryId: String): Flow<List<String>> = dataStore.data.map { prefs ->
        prefs[sportTeamsKey(libraryId)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    }.distinctUntilChanged()

    /** Follows the team [key] in Sport, or stops following it. */
    suspend fun setSportTeam(libraryId: String, key: String, followed: Boolean) {
        dataStore.safeEdit { prefs ->
            val current = prefs[sportTeamsKey(libraryId)]?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            val updated = if (followed) (current - key) + key else current - key
            if (updated.isEmpty()) prefs.remove(sportTeamsKey(libraryId)) else prefs[sportTeamsKey(libraryId)] = updated.joinToString("\n")
        }
    }

    /** This week's trending films or shows on TMDB (their TMDB ids, most trending first); the same for every account. */
    fun trending(type: ContentType): Flow<List<Long>> = dataStore.data.map { prefs ->
        prefs[stringPreferencesKey("tmdb_trending:${type.name}")]?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty()
    }

    /** When [trending] was last fetched, or null. */
    fun trendingAt(type: ContentType): Flow<Long?> = dataStore.data.map { it[longPreferencesKey("tmdb_trending_at:${type.name}")] }

    suspend fun setTrending(type: ContentType, tmdbIds: List<Long>, atMs: Long) {
        dataStore.safeEdit {
            it[stringPreferencesKey("tmdb_trending:${type.name}")] = tmdbIds.joinToString(",")
            it[longPreferencesKey("tmdb_trending_at:${type.name}")] = atMs
        }
    }

    fun epgImportedAt(accountId: String): Flow<Long?> = dataStore.data.map { it[epgImportedKey(accountId)] }

    suspend fun setEpgImportedAt(accountId: String, epochMs: Long) {
        dataStore.safeEdit { it[epgImportedKey(accountId)] = epochMs }
    }

    /** Shows every category of [type] again. */
    suspend fun showAllCategories(accountId: String, type: ContentType) {
        dataStore.safeEdit { prefs ->
            prefs.remove(hiddenIdsKey(accountId, type))
            prefs.remove(hiddenGroupsKey(accountId, type))
            prefs.remove(onlyGroupsKey(accountId, type))
        }
    }
}

private const val MAX_RECENT = 8

/** How many live channels the recent channels keep (item 18). */
const val RECENT_CHANNELS = 5

private fun String?.toIdList(): List<String> = this?.split(',')?.filter { it.isNotBlank() }.orEmpty()

/** One recommended title: the provider's copies of it ([ids]), and why it's there ("Sam loved this"). */
data class ForYouPick(val ids: List<Long>, val note: String? = null)

/** A profile's recommendations: the list's [title] ("For you", "For both of you") and its [picks], best first. */
data class ForYouList(val title: String, val picks: List<ForYouPick>) {
    /** "title", then one line per pick: "id,id<TAB>note". */
    fun encode(): String = (listOf(title.replace('\n', ' ')) + picks.map { p ->
        p.ids.joinToString(",") + (p.note?.let { "\t" + it.replace('\n', ' ').replace('\t', ' ') } ?: "")
    }).joinToString("\n")

    companion object {
        val EMPTY = ForYouList("For you", emptyList())

        fun parse(stored: String?): ForYouList {
            if (stored.isNullOrBlank()) return EMPTY
            val lines = stored.split('\n')
            val picks = lines.drop(1).mapNotNull { line ->
                val ids = line.substringBefore('\t').split(',').mapNotNull { it.trim().toLongOrNull() }
                if (ids.isEmpty()) null else ForYouPick(ids, line.substringAfter('\t', "").ifBlank { null })
            }
            return ForYouList(lines.first().ifBlank { EMPTY.title }, picks)
        }
    }
}
