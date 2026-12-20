package dev.jbos.xtream

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Container used for live channels. TS (MPEG transport stream) is the most widely supported. */
enum class LiveFormat(val extension: String) { TS("ts"), HLS("m3u8") }

/**
 * Builds playable stream URLs. Username and password are added as *encoded* path segments,
 * so special characters in passwords don't break the URL.
 */
private val TIMESHIFT_START: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm")

class StreamUrlBuilder(private val credentials: XtreamCredentials) {

    fun live(streamId: Long, format: LiveFormat = LiveFormat.TS): String =
        build("live", "$streamId.${format.extension}")

    fun movie(streamId: Long, containerExtension: String?): String =
        build("movie", "$streamId.${containerExtension.orDefault("mp4")}")

    fun episode(episodeId: Long, containerExtension: String?): String =
        build("series", "$episodeId.${containerExtension.orDefault("mp4")}")

    /**
     * A recorded programme on a catch-up channel (item 1), in the usual Xtream form:
     * `/timeshift/{user}/{pass}/{minutes}/{YYYY-MM-DD:HH-MM}/{streamId}.ts`. The start is
     * written in [serverZone], the provider's time zone (`server_info.timezone`). The length is
     * rounded up to whole minutes. Not yet checked against the owner's provider: never log it.
     */
    fun timeshift(streamId: Long, startEpochMs: Long, durationMs: Long, serverZone: ZoneId): String =
        credentials.baseUrl.newBuilder()
            .addPathSegment("timeshift")
            .addPathSegment(credentials.username)
            .addPathSegment(credentials.password)
            .addPathSegment(minutes(durationMs).toString())
            .addPathSegment(TIMESHIFT_START.format(Instant.ofEpochMilli(startEpochMs).atZone(serverZone)))
            .addPathSegment("$streamId.ts")
            .build()
            .toString()

    /** The same as [timeshift] in the `streaming/timeshift.php` form some panels use instead. */
    fun timeshiftPhp(streamId: Long, startEpochMs: Long, durationMs: Long, serverZone: ZoneId): String =
        credentials.baseUrl.newBuilder()
            .addPathSegment("streaming")
            .addPathSegment("timeshift.php")
            .addQueryParameter("username", credentials.username)
            .addQueryParameter("password", credentials.password)
            .addQueryParameter("stream", streamId.toString())
            .addQueryParameter("start", TIMESHIFT_START.format(Instant.ofEpochMilli(startEpochMs).atZone(serverZone)))
            .addQueryParameter("duration", minutes(durationMs).toString())
            .build()
            .toString()

    private fun minutes(durationMs: Long): Long = ((durationMs + 59_999) / 60_000).coerceAtLeast(1)

    private fun build(kind: String, file: String): String =
        credentials.baseUrl.newBuilder()
            .addPathSegment(kind)
            .addPathSegment(credentials.username)
            .addPathSegment(credentials.password)
            .addPathSegment(file)
            .build()
            .toString()

    private fun String?.orDefault(default: String) =
        this?.trim()?.trimStart('.')?.takeIf { it.isNotEmpty() } ?: default
}
