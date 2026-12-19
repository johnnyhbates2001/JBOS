package dev.jbos.xtream

/** Container used for live channels. TS (MPEG transport stream) is the most widely supported. */
enum class LiveFormat(val extension: String) { TS("ts"), HLS("m3u8") }

/**
 * Builds playable stream URLs. Username and password are added as *encoded* path segments,
 * so special characters in passwords don't break the URL.
 */
class StreamUrlBuilder(private val credentials: XtreamCredentials) {

    fun live(streamId: Long, format: LiveFormat = LiveFormat.TS): String =
        build("live", "$streamId.${format.extension}")

    fun movie(streamId: Long, containerExtension: String?): String =
        build("movie", "$streamId.${containerExtension.orDefault("mp4")}")

    fun episode(episodeId: Long, containerExtension: String?): String =
        build("series", "$episodeId.${containerExtension.orDefault("mp4")}")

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
