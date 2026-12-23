package dev.jbos.domain

/*
 * What the UI works with. These are independent of both the Xtream JSON (core:xtream) and the
 * Room tables (core:data). Mapping between them happens in core:data, so the UI never sees either.
 */

enum class ContentType { LIVE, MOVIE, SERIES }

data class Category(
    val id: String,
    val type: ContentType,
    /** Name exactly as the provider sent it. */
    val rawName: String,
    /** Name after clean-up rules; what the UI shows. */
    val name: String = rawName,
) {
    /** Built by JBOS (Favourites, Continue watching), not from the provider. */
    val isVirtual: Boolean get() = id.startsWith(VIRTUAL_PREFIX)

    companion object {
        private const val VIRTUAL_PREFIX = "jbos:"
        const val FAVORITES_ID = "${VIRTUAL_PREFIX}favorites"
        const val CONTINUE_WATCHING_ID = "${VIRTUAL_PREFIX}continue"
        /** This week's trending films or shows (TMDB) that the provider has. */
        const val TRENDING_ID = "${VIRTUAL_PREFIX}trending"
        /** The profile's Trakt recommendations the provider has (TODO 26). */
        const val FOR_YOU_ID = "${VIRTUAL_PREFIX}foryou"
        private const val LIST_PREFIX = "${VIRTUAL_PREFIX}list:"

        /** The category id of the user's own channel list [listId]. */
        fun channelListId(listId: Long): String = "$LIST_PREFIX$listId"

        /** The channel list behind [categoryId], or null when it isn't one. */
        fun channelListOf(categoryId: String?): Long? = categoryId?.removePrefix(LIST_PREFIX)?.takeIf { categoryId.startsWith(LIST_PREFIX) }?.toLongOrNull()
    }
}

/** One of the user's own channel lists ("Football", "Kids"), shown under Favourites in the guide. */
data class ChannelList(val id: Long, val name: String, val channelCount: Int = 0)

/** Where to resume a movie. */
data class ResumePoint(val positionMs: Long, val durationMs: Long) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Common shape for anything the rules engine can sort or dedupe. */
interface CatalogItem {
    val id: Long
    val name: String
    val addedEpochSec: Long?
    val rating: Double?
    val year: Int?
    /** Position in the provider's own ordering. */
    val providerOrder: Int
}

data class Channel(
    override val id: Long,
    val number: Int?,
    override val name: String,
    val logoUrl: String?,
    val categoryId: String?,
    val epgChannelId: String?,
    override val addedEpochSec: Long?,
    val hasArchive: Boolean,
    override val providerOrder: Int,
    /** Catch-up: days of recordings the provider keeps, 0 if none. */
    val archiveDays: Int = 0,
) : CatalogItem {
    override val rating: Double? get() = null
    override val year: Int? get() = null
}

/** Anything shown as a poster in a grid: movies and series. */
interface PosterItem {
    val id: Long
    val name: String
    val posterUrl: String?
    val categoryId: String?
}

data class Movie(
    override val id: Long,
    override val name: String,
    override val posterUrl: String?,
    override val categoryId: String?,
    override val rating: Double?,
    override val addedEpochSec: Long?,
    override val year: Int?,
    val containerExtension: String?,
    override val providerOrder: Int,
) : CatalogItem, PosterItem

data class Series(
    override val id: Long,
    override val name: String,
    override val posterUrl: String?,
    override val categoryId: String?,
    override val rating: Double?,
    /** When the provider last changed it (new episodes), epoch seconds. */
    override val addedEpochSec: Long?,
    override val year: Int?,
    val plot: String?,
    val genre: String?,
    override val providerOrder: Int,
) : CatalogItem, PosterItem

data class Season(val number: Int, val name: String, val coverUrl: String?)

data class Episode(
    val id: Long,
    val seriesId: Long,
    val season: Int,
    /** Episode number within the season, when the provider gives one. */
    val number: Int?,
    val title: String,
    val containerExtension: String?,
    val durationSecs: Int?,
    val plot: String?,
    val imageUrl: String?,
) {
    /** "S2 E5" */
    val code: String get() = "S$season" + (number?.let { " E$it" } ?: "")
}

data class SeriesDetails(
    val series: Series,
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val releaseDate: String?,
    val backdropUrl: String?,
    val seasons: List<Season>,
    val episodes: List<Episode>,
) {
    fun episodesIn(season: Int): List<Episode> = episodes.filter { it.season == season }

    /** Where a series starts: season 1 (or the first real season), not the specials in season 0. */
    val firstSeason: Int? get() = seasons.map { it.number }.let { n -> n.filter { it > 0 }.minOrNull() ?: n.minOrNull() }

    /** The first episode of [firstSeason]. */
    val firstEpisode: Episode? get() = firstSeason?.let { s -> episodesIn(s).minByOrNull { it.number ?: Int.MAX_VALUE } } ?: episodes.firstOrNull()

    /** The episode after [episode] (next in its season, else the first of the next season). */
    fun nextAfter(episode: Episode): Episode? {
        val ordered = episodes.sortedWith(compareBy({ it.season }, { it.number ?: Int.MAX_VALUE }))
        val index = ordered.indexOfFirst { it.id == episode.id }
        return if (index >= 0) ordered.getOrNull(index + 1) else null
    }
}

/** The episode to carry on with in a series, and how far into it playback got. */
data class SeriesProgress(
    val seriesId: Long,
    val episodeId: Long,
    val season: Int,
    val episodeNumber: Int?,
    val episodeTitle: String,
    val containerExtension: String?,
    val positionMs: Long,
    val durationMs: Long,
) {
    val resumePoint: ResumePoint get() = ResumePoint(positionMs, durationMs)
}

/** Something to pick up again from the home page, newest first by [updatedAtMs]. */
sealed interface ContinueItem {
    val updatedAtMs: Long
    /** Unique across kinds, for lists and focus. */
    val key: String

    /** The last live channel watched. */
    data class LiveChannel(val channel: Channel, override val updatedAtMs: Long) : ContinueItem {
        override val key get() = "live:${channel.id}"
    }

    /** [olderCopies]: other copies of the film (other languages, qualities) with an older saved place, folded into this one. */
    data class MovieItem(val movie: Movie, val resume: ResumePoint, override val updatedAtMs: Long, val olderCopies: List<Long> = emptyList()) : ContinueItem {
        override val key get() = "movie:${movie.id}"
    }

    /** [olderCopies]: other copies of the show with older progress, folded into this one. */
    data class SeriesItem(val series: Series, val progress: SeriesProgress, override val updatedAtMs: Long, val olderCopies: List<Long> = emptyList()) : ContinueItem {
        override val key get() = "series:${series.id}"
    }
}

/** One TV guide entry. Times are epoch milliseconds. */
data class EpgProgramme(
    val channelId: String,
    val startMs: Long,
    val stopMs: Long,
    val title: String,
    val description: String?,
) {
    fun isOnAt(timeMs: Long): Boolean = timeMs in startMs until stopMs

    /** How far through the programme [timeMs] is, 0..1. */
    fun progressAt(timeMs: Long): Float =
        if (stopMs <= startMs) 0f else ((timeMs - startMs).toFloat() / (stopMs - startMs)).coerceIn(0f, 1f)
}

/** What's on a channel now and next. */
data class NowNext(val now: EpgProgramme?, val next: EpgProgramme?) {
    companion object {
        /** Picks now/next from one channel's programmes (any order). */
        fun from(programmes: List<EpgProgramme>, timeMs: Long): NowNext {
            val sorted = programmes.sortedBy { it.startMs }
            val now = sorted.firstOrNull { it.isOnAt(timeMs) }
            val next = sorted.firstOrNull { it.startMs >= (now?.stopMs ?: timeMs) }
            return NowNext(now, next)
        }
    }
}

data class MovieDetails(
    val movie: Movie,
    val title: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val releaseDate: String?,
    val year: Int?,
    val durationSecs: Int?,
    val rating: Double?,
    val containerExtension: String?,
)

data class AccountStatus(
    val username: String?,
    val status: String?,
    val isActive: Boolean,
    /** Epoch seconds, or null for "never expires". */
    val expiresAtEpochSec: Long?,
    val isTrial: Boolean,
    val activeConnections: Int?,
    val maxConnections: Int?,
    val serverTimezone: String?,
)
