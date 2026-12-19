package dev.jbos.data.db

import dev.jbos.domain.Category
import dev.jbos.domain.Channel
import dev.jbos.domain.ContentType
import dev.jbos.domain.Movie
import dev.jbos.domain.rules.TitleNormalizer
import dev.jbos.xtream.XtreamCategory
import dev.jbos.xtream.XtreamLiveStream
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
