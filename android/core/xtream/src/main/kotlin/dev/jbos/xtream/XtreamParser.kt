package dev.jbos.xtream

import dev.jbos.xtream.internal.Base64Text
import dev.jbos.xtream.internal.booleanOrFalse
import dev.jbos.xtream.internal.categoryId
import dev.jbos.xtream.internal.doubleOrNull
import dev.jbos.xtream.internal.firstString
import dev.jbos.xtream.internal.intOrNull
import dev.jbos.xtream.internal.itemsOrEmpty
import dev.jbos.xtream.internal.longOrNull
import dev.jbos.xtream.internal.objectOrNull
import dev.jbos.xtream.internal.stringList
import dev.jbos.xtream.internal.stringOrNull
import dev.jbos.xtream.internal.yearFrom
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.decodeToSequence
import java.io.BufferedInputStream
import java.io.InputStream

/**
 * Turns raw provider JSON into [XtreamModels]. It is pure (no network), so the unit tests drive
 * it directly with fixture files.
 *
 * List endpoints are parsed as a *stream* ([parseList] returns a lazy Sequence), so a 50k-item
 * `get_live_streams` response never sits in memory as one tree.
 */
object XtreamParser {

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // ---------- Account ----------

    fun parseAccount(text: String): XtreamAccount {
        if (text.isBlank()) throw XtreamException.InvalidCredentials()
        val root = runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw XtreamException.Parse("Server did not return JSON. Is the URL correct?", it) }
        return parseAccount(root)
    }

    fun parseAccount(root: JsonElement): XtreamAccount {
        val obj = root.objectOrNull() ?: throw XtreamException.InvalidCredentials()
        val user = obj["user_info"].objectOrNull() ?: throw XtreamException.InvalidCredentials()
        val userInfo = UserInfo(
            username = user["username"].stringOrNull(),
            authenticated = user["auth"].booleanOrFalse(),
            status = user["status"].stringOrNull(),
            expiresAtEpochSec = user["exp_date"].longOrNull()?.takeIf { it > 0 },
            isTrial = user["is_trial"].booleanOrFalse(),
            activeConnections = user["active_cons"].intOrNull(),
            maxConnections = user["max_connections"].intOrNull(),
            createdAtEpochSec = user["created_at"].longOrNull(),
            allowedOutputFormats = user["allowed_output_formats"].stringList(),
        )
        if (!userInfo.authenticated) throw XtreamException.InvalidCredentials()
        val server = obj["server_info"].objectOrNull()?.let { s ->
            ServerInfo(
                url = s["url"].stringOrNull(),
                port = s["port"].stringOrNull(),
                httpsPort = s["https_port"].stringOrNull(),
                protocol = s["server_protocol"].stringOrNull(),
                timezone = s["timezone"].stringOrNull(),
                timestampNow = s["timestamp_now"].longOrNull(),
            )
        }
        return XtreamAccount(userInfo, server)
    }

    // ---------- Generic list streaming ----------

    /**
     * Lazily parses a top-level JSON list from [input], mapping each object with [mapper] and
     * skipping items the mapper rejects (returns null). Copes with:
     *  - a normal array,
     *  - an object keyed by index (`{"0": {...}}`),
     *  - an error object (returns empty, or throws InvalidCredentials if it reports auth = 0),
     *  - an empty body or a UTF-8 BOM.
     *
     * The returned sequence reads from [input] as it is iterated: consume it before closing the stream.
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun <T : Any> parseList(input: InputStream, mapper: (JsonObject) -> T?): Sequence<T> {
        val buffered = if (input is BufferedInputStream) input else BufferedInputStream(input, 64 * 1024)
        return when (peekFirstChar(buffered)) {
            '[' -> json.decodeToSequence<JsonElement>(buffered, DecodeSequenceMode.ARRAY_WRAPPED)
                .mapNotNull { el -> el.objectOrNull()?.let { safeMap(it, mapper) } }

            '{' -> {
                val obj = json.decodeFromStream<JsonElement>(buffered).objectOrNull() ?: return emptySequence()
                val user = obj["user_info"].objectOrNull()
                if (user != null && !user["auth"].booleanOrFalse()) throw XtreamException.InvalidCredentials()
                // Only treat it as a list if the values look like items (objects); otherwise it is an error/info object.
                obj.values.asSequence()
                    .mapNotNull { it.objectOrNull() }
                    .mapNotNull { safeMap(it, mapper) }
            }

            else -> emptySequence()
        }
    }

    fun <T : Any> parseList(text: String, mapper: (JsonObject) -> T?): List<T> =
        parseList(text.byteInputStream(), mapper).toList()

    private inline fun <T : Any> safeMap(obj: JsonObject, mapper: (JsonObject) -> T?): T? =
        try {
            mapper(obj)
        } catch (_: RuntimeException) {
            null // one malformed item must not fail the whole sync
        }

    /** Reads ahead to the first meaningful character without consuming it. */
    private fun peekFirstChar(input: BufferedInputStream): Char? {
        input.mark(64)
        try {
            repeat(64) {
                val b = input.read()
                if (b == -1) return null
                // Skip whitespace and the UTF-8 BOM bytes (EF BB BF).
                if (b == 0xEF || b == 0xBB || b == 0xBF || b.toChar().isWhitespace()) return@repeat
                return b.toChar()
            }
            return null
        } finally {
            input.reset()
            // Drop a leading BOM so the JSON decoder never sees it.
            input.mark(3)
            val b0 = input.read()
            val b1 = input.read()
            val b2 = input.read()
            if (!(b0 == 0xEF && b1 == 0xBB && b2 == 0xBF)) input.reset()
        }
    }

    // ---------- Item mappers ----------

    fun category(o: JsonObject): XtreamCategory? {
        val id = o["category_id"].stringOrNull() ?: return null
        return XtreamCategory(
            id = id,
            name = o["category_name"].stringOrNull() ?: "Unnamed",
            parentId = o["parent_id"].stringOrNull()?.takeUnless { it == "0" },
        )
    }

    fun liveStream(o: JsonObject): XtreamLiveStream? {
        val id = o["stream_id"].longOrNull() ?: return null
        return XtreamLiveStream(
            streamId = id,
            num = o["num"].intOrNull(),
            name = o["name"].stringOrNull() ?: return null,
            icon = o["stream_icon"].stringOrNull(),
            epgChannelId = o["epg_channel_id"].stringOrNull(),
            addedEpochSec = o["added"].longOrNull(),
            categoryId = o.categoryId(),
            hasArchive = o["tv_archive"].booleanOrFalse(),
            archiveDurationDays = o["tv_archive_duration"].intOrNull(),
        )
    }

    fun vodStream(o: JsonObject): XtreamVodStream? {
        val id = o["stream_id"].longOrNull() ?: return null
        val name = o["name"].stringOrNull() ?: o["title"].stringOrNull() ?: return null
        return XtreamVodStream(
            streamId = id,
            num = o["num"].intOrNull(),
            name = name,
            icon = o["stream_icon"].stringOrNull(),
            rating = o["rating"].doubleOrNull(),
            addedEpochSec = o["added"].longOrNull(),
            categoryId = o.categoryId(),
            containerExtension = o["container_extension"].stringOrNull(),
            year = o["year"].intOrNull()?.takeIf { it in 1900..2100 } ?: yearFrom(o.firstString("release_date", "releasedate")),
        )
    }

    fun series(o: JsonObject): XtreamSeries? {
        val id = o["series_id"].longOrNull() ?: return null
        return XtreamSeries(
            seriesId = id,
            num = o["num"].intOrNull(),
            name = o["name"].stringOrNull() ?: return null,
            coverUrl = o["cover"].stringOrNull(),
            plot = o["plot"].stringOrNull(),
            cast = o["cast"].stringOrNull(),
            genre = o["genre"].stringOrNull(),
            releaseDate = o.firstString("releaseDate", "release_date", "releasedate"),
            rating = o["rating"].doubleOrNull(),
            lastModifiedEpochSec = o["last_modified"].longOrNull(),
            categoryId = o.categoryId(),
            backdropUrls = o["backdrop_path"].stringList(),
        )
    }

    // ---------- EPG ----------

    /**
     * get_short_epg: `{"epg_listings": [{"title": base64, "description": base64,
     * "start_timestamp": "1704103200", "stop_timestamp": "...", "channel_id": "bbc1.uk"}]}`.
     * Listings without usable times are dropped; the result is sorted by start time.
     */
    fun parseShortEpg(text: String): List<XtreamEpgListing> {
        val root = runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw XtreamException.Parse("Could not read the programme guide", it) }
        if (root is kotlinx.serialization.json.JsonPrimitive) throw XtreamException.Parse("Could not read the programme guide")
        val listings = root.objectOrNull()?.get("epg_listings").itemsOrEmpty()
        return listings.mapNotNull { el ->
            val o = el.objectOrNull() ?: return@mapNotNull null
            val start = o["start_timestamp"].longOrNull()?.times(1000) ?: return@mapNotNull null
            val stop = (o["stop_timestamp"] ?: o["end_timestamp"]).longOrNull()?.times(1000) ?: return@mapNotNull null
            if (stop <= start) return@mapNotNull null
            XtreamEpgListing(
                title = o["title"].stringOrNull()?.let(Base64Text::decodeOrSelf)?.trim().orEmpty().ifEmpty { "Untitled" },
                description = o["description"].stringOrNull()?.let(Base64Text::decodeOrSelf)?.trim()?.ifEmpty { null },
                startEpochMs = start,
                stopEpochMs = stop,
                channelId = o["channel_id"].stringOrNull(),
            )
        }.sortedBy { it.startEpochMs }
    }

    // ---------- Detail endpoints ----------

    fun parseVodInfo(text: String, requestedId: Long): XtreamVodInfo {
        val root = runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw XtreamException.Parse("Could not read movie details", it) }
        val obj = root.objectOrNull() ?: throw XtreamException.NotFound("Movie $requestedId not found")
        val info = obj["info"].objectOrNull() ?: JsonObject(emptyMap()) // "info": [] when empty
        val data = obj["movie_data"].objectOrNull() ?: JsonObject(emptyMap())
        if (info.isEmpty() && data.isEmpty()) throw XtreamException.NotFound("Movie $requestedId not found")
        return XtreamVodInfo(
            streamId = data["stream_id"].longOrNull() ?: requestedId,
            name = info.firstString("name", "title") ?: data["name"].stringOrNull(),
            originalName = info["o_name"].stringOrNull(),
            posterUrl = info.firstString("movie_image", "cover_big", "cover"),
            backdropUrls = info["backdrop_path"].stringList(),
            plot = info.firstString("plot", "description"),
            cast = info.firstString("cast", "actors"),
            director = info["director"].stringOrNull(),
            genre = info["genre"].stringOrNull(),
            releaseDate = info.firstString("releasedate", "release_date", "releaseDate"),
            durationSecs = info["duration_secs"].intOrNull() ?: parseDuration(info["duration"].stringOrNull()),
            rating = info["rating"].doubleOrNull(),
            country = info["country"].stringOrNull(),
            trailerYoutubeId = info["youtube_trailer"].stringOrNull(),
            containerExtension = data["container_extension"].stringOrNull(),
            categoryId = data.categoryId(),
        )
    }

    fun parseSeriesInfo(text: String): XtreamSeriesInfo {
        val root = runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw XtreamException.Parse("Could not read series details", it) }
        val obj = root.objectOrNull() ?: throw XtreamException.NotFound("Series not found")
        val info = obj["info"].objectOrNull() ?: JsonObject(emptyMap())

        val seasons = obj["seasons"].itemsOrEmpty().mapNotNull { el ->
            val s = el.objectOrNull() ?: return@mapNotNull null
            XtreamSeason(
                seasonNumber = s["season_number"].intOrNull() ?: return@mapNotNull null,
                name = s["name"].stringOrNull(),
                coverUrl = s.firstString("cover_big", "cover"),
                episodeCount = s["episode_count"].intOrNull(),
            )
        }

        // "episodes" is usually {"1": [...], "2": [...]} but some panels send [[...], [...]].
        val episodes = obj["episodes"].itemsOrEmpty()
            .flatMap { it.itemsOrEmpty() }
            .mapNotNull { el ->
                val e = el.objectOrNull() ?: return@mapNotNull null
                val epInfo = e["info"].objectOrNull() ?: JsonObject(emptyMap())
                XtreamEpisode(
                    id = e["id"].longOrNull() ?: return@mapNotNull null,
                    season = e["season"].intOrNull() ?: 0,
                    episodeNum = e["episode_num"].intOrNull(),
                    title = e["title"].stringOrNull(),
                    containerExtension = e["container_extension"].stringOrNull(),
                    durationSecs = epInfo["duration_secs"].intOrNull() ?: parseDuration(epInfo["duration"].stringOrNull()),
                    plot = epInfo["plot"].stringOrNull(),
                    imageUrl = epInfo["movie_image"].stringOrNull(),
                )
            }
            .sortedWith(compareBy({ it.season }, { it.episodeNum ?: Int.MAX_VALUE }))

        return XtreamSeriesInfo(
            name = info["name"].stringOrNull(),
            coverUrl = info["cover"].stringOrNull(),
            plot = info["plot"].stringOrNull(),
            genre = info["genre"].stringOrNull(),
            seasons = seasons,
            episodes = episodes,
            cast = info.firstString("cast", "actors"),
            releaseDate = info.firstString("releaseDate", "release_date", "releasedate"),
            rating = info["rating"].doubleOrNull(),
            backdropUrls = info["backdrop_path"].stringList(),
        )
    }

    /** "01:58:00" / "58:00" / "118 min" → seconds. */
    internal fun parseDuration(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split(':')
        if (parts.size in 2..3 && parts.all { it.trim().toIntOrNull() != null }) {
            return parts.fold(0) { acc, p -> acc * 60 + p.trim().toInt() }
        }
        return Regex("""(\d+)\s*min""").find(text)?.groupValues?.get(1)?.toIntOrNull()?.times(60)
    }
}
