package dev.jbos.xtream

/*
 * Normalised Xtream data. The raw provider JSON is messy (see docs/xtream-api.md). These classes
 * hold the *cleaned* result: correct types, nulls instead of "" and so on. Everything except
 * ids and names is optional, because providers leave fields out freely.
 */

data class XtreamAccount(
    val user: UserInfo,
    val server: ServerInfo?,
)

data class UserInfo(
    val username: String?,
    val authenticated: Boolean,
    /** Raw provider status, e.g. "Active", "Expired", "Banned", "Disabled". */
    val status: String?,
    /** Expiry as unix epoch seconds; null means no expiry (or not reported). */
    val expiresAtEpochSec: Long?,
    val isTrial: Boolean,
    val activeConnections: Int?,
    val maxConnections: Int?,
    val createdAtEpochSec: Long?,
    val allowedOutputFormats: List<String>,
) {
    val isActive: Boolean get() = status.equals("Active", ignoreCase = true)
}

data class ServerInfo(
    val url: String?,
    val port: String?,
    val httpsPort: String?,
    val protocol: String?,
    val timezone: String?,
    val timestampNow: Long?,
)

data class XtreamCategory(
    val id: String,
    val name: String,
    val parentId: String?,
)

data class XtreamLiveStream(
    val streamId: Long,
    val num: Int?,
    val name: String,
    val icon: String?,
    val epgChannelId: String?,
    val addedEpochSec: Long?,
    val categoryId: String?,
    val hasArchive: Boolean,
    val archiveDurationDays: Int?,
)

data class XtreamVodStream(
    val streamId: Long,
    val num: Int?,
    val name: String,
    val icon: String?,
    /** 0..10 scale as the provider reports it. */
    val rating: Double?,
    val addedEpochSec: Long?,
    val categoryId: String?,
    val containerExtension: String?,
    val year: Int?,
)

data class XtreamVodInfo(
    val streamId: Long,
    val name: String?,
    val originalName: String?,
    val posterUrl: String?,
    val backdropUrls: List<String>,
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    val releaseDate: String?,
    val durationSecs: Int?,
    val rating: Double?,
    val country: String?,
    val trailerYoutubeId: String?,
    val containerExtension: String?,
    val categoryId: String?,
)

data class XtreamSeries(
    val seriesId: Long,
    val num: Int?,
    val name: String,
    val coverUrl: String?,
    val plot: String?,
    val cast: String?,
    val genre: String?,
    val releaseDate: String?,
    val rating: Double?,
    val lastModifiedEpochSec: Long?,
    val categoryId: String?,
    val backdropUrls: List<String>,
)

data class XtreamSeriesInfo(
    val name: String?,
    val coverUrl: String?,
    val plot: String?,
    val genre: String?,
    val seasons: List<XtreamSeason>,
    val episodes: List<XtreamEpisode>,
    val cast: String? = null,
    val releaseDate: String? = null,
    val rating: Double? = null,
    val backdropUrls: List<String> = emptyList(),
)

data class XtreamSeason(
    val seasonNumber: Int,
    val name: String?,
    val coverUrl: String?,
    val episodeCount: Int?,
)

data class XtreamEpisode(
    val id: Long,
    val season: Int,
    val episodeNum: Int?,
    val title: String?,
    val containerExtension: String?,
    val durationSecs: Int?,
    val plot: String?,
    val imageUrl: String?,
)

/** One programme from get_short_epg (titles already decoded from base64). */
data class XtreamEpgListing(
    val title: String,
    val description: String?,
    val startEpochMs: Long,
    val stopEpochMs: Long,
    /** XMLTV channel id, when the panel sends it. */
    val channelId: String?,
)
