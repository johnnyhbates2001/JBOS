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
    }
}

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
) : CatalogItem {
    override val rating: Double? get() = null
    override val year: Int? get() = null
}

data class Movie(
    override val id: Long,
    override val name: String,
    val posterUrl: String?,
    val categoryId: String?,
    override val rating: Double?,
    override val addedEpochSec: Long?,
    override val year: Int?,
    val containerExtension: String?,
    override val providerOrder: Int,
) : CatalogItem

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
