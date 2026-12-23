package dev.jbos.tv.ui.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.SeriesVersion
import dev.jbos.data.repo.EpisodeGuideRepository
import dev.jbos.domain.rules.SeasonGap
import dev.jbos.domain.ContentType
import dev.jbos.domain.Episode
import dev.jbos.domain.ResumePoint
import dev.jbos.domain.Series
import dev.jbos.domain.SeriesDetails
import dev.jbos.domain.SeriesProgress
import dev.jbos.tv.ui.common.Format
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SeriesDetailState(
    val series: Series? = null,
    val details: SeriesDetails? = null,
    val loading: Boolean = true,
    val error: String? = null,
    /** Other copies of this show in the user's languages, this one included (TODO 48). */
    val versions: List<SeriesVersion> = emptyList(),
    /** Seasons with aired episodes this copy lacks, by season number (TODO 49). */
    val gaps: Map<Int, SeasonGap> = emptyMap(),
    /** Per season: another copy that has some of the missing episodes. */
    val gapCopies: Map<Int, GapCopy> = emptyMap(),
)

/** "E6–E10 are in the EN copy": [seriesId] opens it. */
data class GapCopy(val seriesId: Long, val text: String)

/**
 * What the main button does: carry on where the user left off, or start at the beginning.
 * [progress] and [timeLeft] are set when resuming, for the bar beside the button.
 */
data class PlayTarget(
    val episode: Episode,
    val startPositionMs: Long,
    val label: String,
    val progress: Float? = null,
    val timeLeft: String? = null,
    /** What is left of the episode when resuming, for "ends at". */
    val remainingMs: Long? = null,
)

class SeriesDetailViewModel(
    private val seriesId: Long,
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
    private val episodeGuide: EpisodeGuideRepository? = null,
    /** The profile's Trakt (TODO 26): ticks to and from it, and 👍 / 👎. Null in tests and without Trakt. */
    private val trakt: dev.jbos.data.repo.TraktRepository? = null,
    private val traktImport: dev.jbos.data.repo.TraktPlaybackImport? = null,
    /** Cast, logo, backdrop and "More like this" from TMDB; null in tests and without a key. */
    private val titleExtras: dev.jbos.data.repo.TitleExtrasRepository? = null,
) : ViewModel() {

    private val _extras = MutableStateFlow(dev.jbos.data.repo.TitleExtras())
    /** TMDB's extras: empty until (and unless) they arrive. */
    val extras: StateFlow<dev.jbos.data.repo.TitleExtras> = _extras.asStateFlow()
    private var extrasAsked = false

    private val _state = MutableStateFlow(SeriesDetailState())
    val state: StateFlow<SeriesDetailState> = _state.asStateFlow()

    /** The show as Trakt is asked about it. */
    private suspend fun ratedTitle(): dev.jbos.tv.ui.common.RatedTitle? =
        (_state.value.series ?: repo.seriesItem(seriesId))?.let { s ->
            dev.jbos.tv.ui.common.RatedTitle(s.name, s.year ?: dev.jbos.domain.rules.TitleNormalizer.extractYear(s.name), repo.showTmdbId(seriesId))
        }

    /** The profile's 👍 / 👎 for this show on Trakt. */
    val rating = dev.jbos.tv.ui.common.TraktRating(trakt, viewModelScope, "show", seriesId) { ratedTitle() }

    val isFavorite: StateFlow<Boolean> = library.favoriteIds(ContentType.SERIES)
        .map { seriesId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val progress: StateFlow<SeriesProgress?> = library.seriesProgress(seriesId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val episodeResume: StateFlow<Map<Long, ResumePoint>> = library.episodeResumePoints()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Episodes watched to the end or ticked by hand. */
    val watchedIds: StateFlow<Set<Long>> = library.watchedEpisodeIds()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Hold OK (or ☰) on an episode: ticks or unticks it. Returns whether it is now watched. */
    fun toggleWatched(episode: Episode): Boolean {
        val nowWatched = episode.id !in watchedIds.value
        viewModelScope.launch {
            library.setEpisodeWatched(episode, nowWatched)
            // And on Trakt, when the profile is signed in.
            val number = episode.number ?: return@launch
            val t = ratedTitle() ?: return@launch
            trakt?.setEpisodeWatched(dev.jbos.data.repo.WatchItem.Episode(t.name, t.year, episode.season, number, t.tmdbId), nowWatched)
        }
        return nowWatched
    }

    /** Ticks or unticks several episodes at once (a season, or everything up to one), here and on Trakt. */
    fun setWatched(episodes: List<Episode>, watched: Boolean) {
        if (episodes.isEmpty()) return
        viewModelScope.launch {
            try {
                library.setEpisodesWatched(episodes, watched)
                val t = ratedTitle() ?: return@launch
                // One request for them all (see TraktRepository.setEpisodesWatched).
                trakt?.setEpisodesWatched(
                    episodes.mapNotNull { e -> e.number?.let { dev.jbos.data.repo.WatchItem.Episode(t.name, t.year, e.season, it, t.tmdbId) } },
                    watched,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                dev.jbos.data.log.JbosLog.w("Series", "Couldn't mark the episodes", e)
            }
        }
    }

    /** The season whose episodes are listed; null until details arrive. */
    val selectedSeason = MutableStateFlow<Int?>(null)

    init {
        load()
        rating.refresh()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, series = it.series ?: repo.seriesItem(seriesId)) }
            val shown = _state.value.series
            if (shown != null && titleExtras != null && !extrasAsked) {
                extrasAsked = true
                launch { titleExtras.series(shown)?.let { _extras.value = it } }
            }
            // The other copies load beside the details, so the episodes don't wait for them.
            if (_state.value.versions.isEmpty()) launch {
                val versions = runCatching { repo.seriesVersions(seriesId) }.getOrDefault(emptyList())
                _state.update { it.copy(versions = versions) }
            }
            try {
                val details = repo.seriesDetails(seriesId)
                _state.update { it.copy(details = details, series = details.series, loading = false) }
                checkMissingEpisodes(details)
                // Episodes watched in other apps get their ticks.
                traktImport?.let { im -> launch { im.tickFromTrakt(details) } }
                // Seen now: clears the "New episodes" badge.
                runCatching { repo.markSeriesSeen(details) }.onFailure { JbosLog.w(TAG, "Couldn't record series $seriesId as seen", it) }
                if (selectedSeason.value == null) {
                    selectedSeason.value = progress.value?.season?.takeIf { s -> details.seasons.any { it.number == s } }
                        ?: details.firstSeason
                }
            } catch (e: Exception) {
                JbosLog.w(TAG, "Couldn't load series $seriesId", e)
                _state.update { it.copy(loading = false, error = Format.error(e)) }
            }
        }
    }

    /**
     * Continue: the episode in progress, or the one after a finished episode. Without any progress:
     * the first episode.
     */
    fun playTarget(details: SeriesDetails, progress: SeriesProgress?): PlayTarget? {
        val first = details.firstEpisode ?: return null
        if (progress == null) return PlayTarget(first, 0, "Play ${first.code}")
        val current = details.episodes.firstOrNull { it.id == progress.episodeId }
            ?: return PlayTarget(first, 0, "Play ${first.code}")
        // The length saved with the place, else the provider's: with neither, no bar or time left
        // (from a length of 0 they'd read "Less than a minute left").
        val point = progress.resumePoint.let { p ->
            if (p.durationMs > 0) p else current.durationSecs?.takeIf { it > 0 }?.let { p.copy(durationMs = it * 1000L) }
        }
        val finished = (point?.fraction ?: 0f) >= 0.95f
        if (!finished) {
            return PlayTarget(
                current, progress.positionMs, "Resume ${current.code}",
                point?.fraction,
                point?.let { dev.jbos.tv.ui.common.Format.timeLeft(it.positionMs, it.durationMs) },
                point?.let { (it.durationMs - it.positionMs).coerceAtLeast(0) },
            )
        }
        val next = details.nextAfter(current) ?: return PlayTarget(current, 0, "Watch ${current.code} again")
        return PlayTarget(next, 0, "Play ${next.code}")
    }

    /** Compares the seasons with an outside list, then looks for the missing ones in other copies. */
    private fun checkMissingEpisodes(details: dev.jbos.domain.SeriesDetails) {
        val guide = episodeGuide ?: return
        viewModelScope.launch {
            val gaps = guide.gaps(details)
            _state.update { it.copy(gaps = gaps) }
            if (gaps.isEmpty()) return@launch
            val found = HashMap<Int, GapCopy>()
            for (version in _state.value.versions.filter { it.series.id != seriesId }.take(MAX_COPIES_CHECKED)) {
                val other = runCatching { repo.seriesDetails(version.series.id) }.getOrNull() ?: continue
                gaps.forEach { (season, gap) ->
                    if (season in found) return@forEach
                    val numbers = other.episodesIn(season).mapNotNull { it.number }.toSet()
                    val there = gap.missing.map { it.number }.filter { it in numbers }
                    if (there.isNotEmpty()) {
                        val verb = if (there.size == 1) "is" else "are"
                        found[season] = GapCopy(version.series.id, "${SeasonGap.ranges(there)} $verb in the ${version.label} copy")
                    }
                }
                if (found.size == gaps.size) break
            }
            if (found.isNotEmpty()) _state.update { it.copy(gapCopies = found) }
        }
    }

    fun toggleFavorite(): Boolean {
        val now = !isFavorite.value
        viewModelScope.launch {
            runCatching { library.setFavorite(ContentType.SERIES, seriesId, now) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; JbosLog.w(TAG, "Couldn't save the favourite", it) }
        }
        return now
    }

    private companion object {
        const val TAG = "Series"
        /** Other copies fetched to find missing episodes: each is a get_series_info call. */
        const val MAX_COPIES_CHECKED = 3
    }
}
