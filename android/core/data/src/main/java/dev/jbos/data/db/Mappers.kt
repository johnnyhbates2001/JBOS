package dev.jbos.data.db

import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.EpgProgramme
import dev.jbos.domain.Episode
import dev.jbos.domain.Movie
import dev.jbos.domain.Season
import dev.jbos.domain.Series
import dev.jbos.domain.SeriesDetails
import dev.jbos.domain.SeriesProgress
import dev.jbos.domain.rules.TitleDedupe
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.xtream.XtreamCategory
import dev.jbos.xtream.XtreamLiveStream
import dev.jbos.xtream.XtreamSeries
import dev.jbos.xtream.XtreamSeriesInfo
import dev.jbos.xtream.XtreamVodStream

// Xtream DTO -> Room entity (sync) and Room entity -> domain model (UI).

fun XtreamCategory.toEntity(accountId: String, type: ContentType, index: Int, gen: Long) = CategoryEntity(
    accountId = accountId,
    type = type.name,
    categoryId = id,
    name = name,
    parentId = parentId,
    sortIndex = index,
    syncGen = gen,
)

fun XtreamLiveStream.toEntity(accountId: String, index: Int, gen: Long) = LiveStreamEntity(
    accountId = accountId,
    streamId = streamId,
    num = num,
    name = name,
    normalizedName = TitleNormalizer.normalize(name),
    iconUrl = icon,
    categoryId = categoryId,
    epgChannelId = epgChannelId,
    addedEpochSec = addedEpochSec,
    hasArchive = hasArchive,
    sortIndex = index,
    syncGen = gen,
    archiveDays = if (hasArchive) archiveDurationDays?.coerceAtLeast(0) ?: 0 else 0,
)

fun XtreamVodStream.toEntity(accountId: String, index: Int, gen: Long) = VodStreamEntity(
    accountId = accountId,
    streamId = streamId,
    name = name,
    normalizedName = TitleNormalizer.normalize(name),
    iconUrl = icon,
    categoryId = categoryId,
    rating = rating,
    addedEpochSec = addedEpochSec,
    year = year ?: TitleNormalizer.extractYear(name),
    containerExtension = containerExtension,
    sortIndex = index,
    syncGen = gen,
    titleKey = TitleDedupe.key(name),
)

fun CategoryEntity.toDomain() = Category(
    id = categoryId,
    type = ContentType.valueOf(type),
    rawName = name,
)

fun LiveStreamEntity.toDomain() = Channel(
    id = streamId,
    number = num,
    name = name,
    logoUrl = iconUrl,
    categoryId = categoryId,
    epgChannelId = epgChannelId,
    addedEpochSec = addedEpochSec,
    hasArchive = hasArchive,
    providerOrder = sortIndex,
    archiveDays = archiveDays,
)

fun VodStreamEntity.toDomain() = Movie(
    id = streamId,
    name = name,
    posterUrl = iconUrl,
    categoryId = categoryId,
    rating = rating,
    addedEpochSec = addedEpochSec,
    year = year,
    containerExtension = containerExtension,
    providerOrder = sortIndex,
)

fun XtreamSeries.toEntity(accountId: String, index: Int, gen: Long) = SeriesEntity(
    accountId = accountId,
    seriesId = seriesId,
    name = name,
    normalizedName = TitleNormalizer.normalize(name),
    coverUrl = coverUrl,
    categoryId = categoryId,
    rating = rating,
    lastModifiedEpochSec = lastModifiedEpochSec,
    year = TitleNormalizer.extractYear(releaseDate ?: "") ?: TitleNormalizer.extractYear(name),
    plot = plot,
    genre = genre,
    sortIndex = index,
    syncGen = gen,
    titleKey = TitleDedupe.key(name),
)

fun SeriesEntity.toDomain() = Series(
    id = seriesId,
    name = name,
    posterUrl = coverUrl,
    categoryId = categoryId,
    rating = rating,
    addedEpochSec = lastModifiedEpochSec,
    year = year,
    plot = plot,
    genre = genre,
    providerOrder = sortIndex,
)

/** Builds series details from get_series_info. Seasons without a listing get one from their episodes. */
fun XtreamSeriesInfo.toDomain(series: Series): SeriesDetails {
    val episodes = episodes.map {
        Episode(
            id = it.id,
            seriesId = series.id,
            season = it.season,
            number = it.episodeNum,
            title = it.title?.takeIf { t -> t.isNotBlank() } ?: "Episode ${it.episodeNum ?: ""}".trim(),
            containerExtension = it.containerExtension,
            durationSecs = it.durationSecs,
            plot = it.plot,
            imageUrl = it.imageUrl,
        )
    }
    val listed = seasons.associateBy { it.seasonNumber }
    // Only seasons that actually have episodes: providers often list empty "Specials".
    val seasonNumbers = episodes.map { it.season }.distinct().sorted()
    return SeriesDetails(
        series = series,
        plot = plot ?: series.plot,
        genre = genre ?: series.genre,
        cast = cast,
        releaseDate = releaseDate,
        backdropUrl = backdropUrls.firstOrNull(),
        seasons = seasonNumbers.map { n ->
            val s = listed[n]
            Season(n, s?.name?.takeIf { it.isNotBlank() } ?: "Season $n", s?.coverUrl)
        },
        episodes = episodes,
    )
}

fun SeriesProgressEntity.toDomain() = SeriesProgress(
    seriesId = seriesId,
    episodeId = episodeId,
    season = season,
    episodeNumber = episodeNum,
    episodeTitle = episodeTitle,
    containerExtension = containerExtension,
    positionMs = positionMs,
    durationMs = durationMs,
)

fun EpgProgrammeEntity.toDomain() = EpgProgramme(
    channelId = channelId,
    startMs = startEpochMs,
    stopMs = stopEpochMs,
    title = title,
    description = description,
)
