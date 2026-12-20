package dev.jbos.tv.ui.series

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.jbos.data.log.JbosLog
import dev.jbos.data.repo.CatalogRepository
import dev.jbos.data.repo.LibraryRepository
import dev.jbos.data.repo.SeriesVersion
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
)

/** What the main button does: carry on where the user left off, or start at the beginning. */
data class PlayTarget(val episode: Episode, val startPositionMs: Long, val label: String)

class SeriesDetailViewModel(
    private val seriesId: Long,
    private val repo: CatalogRepository,
    private val library: LibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SeriesDetailState())
    val state: StateFlow<SeriesDetailState> = _state.asStateFlow()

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
        viewModelScope.launch { library.setEpisodeWatched(episode, nowWatched) }
        return nowWatched
    }

    /** The season whose episodes are listed; null until details arrive. */
    val selectedSeason = MutableStateFlow<Int?>(null)

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, series = it.series ?: repo.seriesItem(seriesId)) }
            if (_state.value.versions.isEmpty()) {
                val versions = runCatching { repo.seriesVersions(seriesId) }.getOrDefault(emptyList())
                _state.update { it.copy(versions = versions) }
            }
            try {
                val details = repo.seriesDetails(seriesId)
                _state.update { it.copy(details = details, series = details.series, loading = false) }
                // Seen now: clears the "New episodes" badge.
                runCatching { repo.markSeriesSeen(details) }.onFailure { JbosLog.w(TAG, "Couldn't record series $seriesId as seen", it) }
                if (selectedSeason.value == null) {
                    selectedSeason.value = progress.value?.season?.takeIf { s -> details.seasons.any { it.number == s } }
                        ?: details.seasons.firstOrNull()?.number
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
        val first = details.episodes.firstOrNull() ?: return null
        if (progress == null) return PlayTarget(first, 0, "▶  Play ${first.code}")
        val current = details.episodes.firstOrNull { it.id == progress.episodeId }
            ?: return PlayTarget(first, 0, "▶  Play ${first.code}")
        val finished = progress.resumePoint.fraction >= 0.95f
        if (!finished) return PlayTarget(current, progress.positionMs, "▶  Continue ${current.code}")
        val next = details.nextAfter(current) ?: return PlayTarget(current, 0, "▶  Watch ${current.code} again")
        return PlayTarget(next, 0, "▶  Play next: ${next.code}")
    }

    fun toggleFavorite(): Boolean {
        val now = !isFavorite.value
        viewModelScope.launch { library.setFavorite(ContentType.SERIES, seriesId, now) }
        return now
    }

    private companion object {
        const val TAG = "Series"
    }
}
