package dev.jbos.data.repo

import android.util.Xml
import androidx.room.withTransaction
import dev.jbos.data.db.EpgProgrammeEntity
import dev.jbos.data.db.GuideMatchEntity
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.db.toDomain
import dev.jbos.data.log.JbosLog
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.ContentType
import dev.jbos.domain.rules.GuideMatcher
import dev.jbos.domain.EpgProgramme
import dev.jbos.domain.NowNext
import dev.jbos.xtream.XmltvParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface GuideState {
    data object Idle : GuideState
    data object Updating : GuideState
    data class Ready(val programmes: Int, val updatedAtMs: Long?) : GuideState
    data class Failed(val error: Throwable) : GuideState
}

/**
 * The TV guide. The provider's XMLTV feed covers every channel it carries (often 100+ MB), so it is
 * streamed and filtered on the fly: only channels in categories the user can see, plus favourites,
 * and only from an hour ago to [WINDOW_AHEAD_MS] ahead. That keeps the database small on a Fire TV
 * Stick. The new programmes replace the old ones in one transaction, so the guide never goes blank
 * while it updates.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EpgRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val settings: SettingsStore,
    private val catalog: CatalogRepository,
    private val appScope: CoroutineScope,
) {
    private val _state = MutableStateFlow<GuideState>(GuideState.Idle)
    val state: StateFlow<GuideState> = _state.asStateFlow()

    private var job: Job? = null

    private fun <T> perAccount(empty: T, block: (String) -> Flow<T>): Flow<T> =
        accounts.credentials.map { it?.accountId }.distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(empty) else block(id) }

    /** When the guide was last downloaded, or null if never. */
    fun updatedAt(): Flow<Long?> = perAccount(null) { settings.epgImportedAt(it) }

    /** Downloads the guide unless it is newer than [maxAgeMs]. */
    fun refreshIfStale(maxAgeMs: Long = MAX_AGE_MS) {
        appScope.launch {
            val accountId = accounts.credentials.first()?.accountId ?: return@launch
            val last = settings.epgImportedAt(accountId).first()
            if (last == null || System.currentTimeMillis() - last > maxAgeMs) {
                refresh()
            } else if (_state.value == GuideState.Idle) {
                _state.value = GuideState.Ready(db.epgDao().count(accountId), last)
            }
        }
    }

    /** Waits for a guide download that is running, if any, and returns the guide's state. */
    suspend fun awaitRefresh(): GuideState {
        job?.join()
        return _state.value
    }

    /** Downloads the guide now, unless a download is already running. */
    fun refresh() {
        if (job?.isActive == true) return
        job = appScope.launch {
            _state.value = GuideState.Updating
            val started = System.nanoTime()
            _state.value = try {
                import().also { JbosLog.i(TAG, "Guide updated in ${JbosLog.msSince(started)} ms: ${it.programmes} programmes") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                JbosLog.w(TAG, "Guide update failed after ${JbosLog.msSince(started)} ms", e)
                GuideState.Failed(e)
            }
        }
    }

    private suspend fun import(): GuideState.Ready {
        val client = accounts.client()
        return importFeed(client.credentials.accountId) { block -> client.xmltv(block) }
    }

    /** Imports a guide feed given as a stream, as [import] does with the provider's. For tests. */
    suspend fun importFeedForTest(accountId: String, xml: java.io.InputStream): GuideState.Ready =
        importFeed(accountId) { block -> block(xml) }

    private suspend fun importFeed(
        accountId: String,
        openFeed: suspend (suspend (java.io.InputStream) -> Unit) -> Unit,
    ): GuideState.Ready = withContext(Dispatchers.IO) {
        val matchDao = db.guideMatchDao()
        val linkDao = db.epgDao() // guide links live in the guide DAO
        // A sync rewrites the channels without their matched guide ids: put them back first.
        val stored = matchDao.getAll(accountId)
        stored.forEach { linkDao.setMatchedGuideId(accountId, it.streamId, it.guideId, previous = it.guideId) }
        val wanted = wantedChannelIds(accountId).toHashSet()
        // Visible channels the provider didn't link to the guide: matched by name below.
        val unlinked = visibleLiveCategoryIds().chunked(SQL_CHUNK).flatMap { linkDao.withoutGuideId(accountId, it) }
            .map { GuideMatcher.Channel(it.streamId, it.name) }
        val now = System.currentTimeMillis()
        if (wanted.isEmpty() && unlinked.isEmpty()) {
            JbosLog.i(TAG, "No visible channels have guide ids; nothing to download")
            settings.setEpgImportedAt(accountId, now)
            return@withContext GuideState.Ready(0, now)
        }
        val from = now - WINDOW_BEHIND_MS
        val to = now + WINDOW_AHEAD_MS
        val kept = ArrayList<EpgProgrammeEntity>()
        var seen = 0
        val feedChannels = ArrayList<GuideMatcher.FeedChannel>()
        var matches: Map<Long, String>? = null
        fun matchOnce(): Map<Long, String> = matches ?: GuideMatcher.match(unlinked, feedChannels).also {
            matches = it
            wanted += it.values
        }
        openFeed { input ->
            XmltvParser { Xml.newPullParser() }.parse(
                input,
                // Feeds list their channels before the programmes: match when the first programme
                // arrives, so the matched channels' programmes are kept too.
                channelFilter = { id -> matchOnce(); id in wanted },
                onChannel = { feedChannels += GuideMatcher.FeedChannel(it.id, it.displayName) },
            ) { p ->
                seen++
                if (p.stopEpochMs > from && p.startEpochMs < to) {
                    kept += EpgProgrammeEntity(
                        accountId = accountId,
                        channelId = p.channelId,
                        startEpochMs = p.startEpochMs,
                        stopEpochMs = p.stopEpochMs,
                        title = p.title,
                        description = p.description,
                    )
                }
            }
        }
        val newMatches = matchOnce().filterKeys { id -> stored.none { it.manual && it.streamId == id } }
        JbosLog.i(TAG, "Guide: matched ${newMatches.size} of ${unlinked.size} channels without guide ids, by name (${feedChannels.size} channels in the feed)")
        JbosLog.i(TAG, "Guide feed: ${wanted.size} wanted channels, $seen programmes for them, ${kept.size} in the time window")
        val dao = db.epgDao()
        db.withTransaction {
            dao.clear(accountId)
            kept.chunked(BATCH).forEach { dao.insertAll(it) }
            // Replace the automatic matches; manual ones stay.
            val oldAuto = stored.filterNot { it.manual }.associate { it.streamId to it.guideId }
            oldAuto.forEach { (streamId, guideId) -> if (newMatches[streamId] != guideId) linkDao.clearMatchedGuideId(accountId, streamId, guideId) }
            matchDao.deleteAutomatic(accountId)
            matchDao.upsertAll(newMatches.map { (streamId, guideId) -> GuideMatchEntity(accountId, streamId, guideId, manual = false) })
            newMatches.forEach { (streamId, guideId) -> linkDao.setMatchedGuideId(accountId, streamId, guideId, previous = oldAuto[streamId].orEmpty()) }
        }
        settings.setEpgImportedAt(accountId, now)
        GuideState.Ready(kept.size, now)
    }

    private suspend fun visibleLiveCategoryIds(): List<String> =
        catalog.categories(ContentType.LIVE).first().filterNot { it.isVirtual }.map { it.id }

    /** Guide ids of channels in visible live categories and of favourite channels. */
    private suspend fun wantedChannelIds(accountId: String): Set<String> {
        val categoryIds = visibleLiveCategoryIds()
        val ids = HashSet<String>()
        categoryIds.chunked(SQL_CHUNK).forEach { ids += db.epgDao().epgIdsInCategories(accountId, it) }
        db.favoriteDao().getChannels(accountId).mapNotNullTo(ids) { it.epgChannelId?.takeIf { id -> id.isNotBlank() } }
        return ids
    }

    /** Now/next per guide id, refreshed every minute. Channels with no data are left out. */
    fun nowNext(epgIds: Collection<String>): Flow<Map<String, NowNext>> {
        val ids = epgIds.distinct().take(SQL_CHUNK)
        if (ids.isEmpty()) return flowOf(emptyMap())
        return perAccount(emptyMap()) { accountId ->
            minuteTicker().flatMapLatest { now ->
                db.epgDao().observeForChannels(accountId, ids, now, now + NOW_NEXT_AHEAD_MS).map { rows ->
                    rows.groupBy { it.channelId }.mapValues { (_, list) -> NowNext.from(list.map { it.toDomain() }, now) }
                }
            }
        }.flowOn(Dispatchers.Default)
    }

    /** Programmes per guide id overlapping [fromMs, toMs), sorted by start time. */
    fun programmes(epgIds: Collection<String>, fromMs: Long, toMs: Long): Flow<Map<String, List<EpgProgramme>>> {
        val ids = epgIds.distinct().take(SQL_CHUNK)
        if (ids.isEmpty()) return flowOf(emptyMap())
        return perAccount(emptyMap()) { accountId ->
            db.epgDao().observeForChannels(accountId, ids, fromMs, toMs).map { rows ->
                rows.groupBy({ it.channelId }, { it.toDomain() })
            }
        }.flowOn(Dispatchers.Default)
    }

    /** Emits the current time now and then at the start of every minute. */
    private fun minuteTicker(): Flow<Long> = flow {
        while (true) {
            val now = System.currentTimeMillis()
            emit(now)
            delay(60_000 - now % 60_000)
        }
    }

    /** The guide is usable when it has been downloaded at least once. */
    fun hasGuide(): Flow<Boolean> = combine(updatedAt(), state) { at, s -> at != null || s is GuideState.Ready }

    private companion object {
        const val TAG = "Guide"
        const val BATCH = 500
        const val SQL_CHUNK = 900
        const val MAX_AGE_MS = 12 * 60 * 60 * 1000L
        const val WINDOW_BEHIND_MS = 60 * 60 * 1000L
        const val WINDOW_AHEAD_MS = 30 * 60 * 60 * 1000L
        const val NOW_NEXT_AHEAD_MS = 12 * 60 * 60 * 1000L
    }
}

/** Guide ids of [channels], for [EpgRepository.nowNext]. */
fun List<dev.jbos.domain.Channel>.epgIds(): List<String> = mapNotNull { it.epgChannelId?.takeIf { id -> id.isNotBlank() } }
