package dev.jbos.tv.ui.player

import java.util.Locale

/**
 * What the player knows about the stream, for the Info panel: helps tell which copy of a channel
 * (HD, FHD, 4K, HEVC) looks best, and why one stutters. Every field may be unknown.
 */
data class StreamInfo(
    val width: Int? = null,
    val height: Int? = null,
    val frameRate: Float? = null,
    val videoMime: String? = null,
    val audioMime: String? = null,
    val audioChannels: Int? = null,
    /** The stream's own declared bitrate, bits per second. */
    val bitrateBps: Int? = null,
    /** The player's estimate of the download speed, bits per second. */
    val bandwidthBps: Long? = null,
    val droppedFrames: Int? = null,
    val renderedFrames: Int? = null,
) {
    /** Label and value rows, in display order. Unknown values read "Unknown". */
    fun rows(): List<Pair<String, String>> = listOf(
        "Resolution" to (if (width != null && height != null && width > 0 && height > 0) "$width × $height${qualityName()?.let { " ($it)" }.orEmpty()}" else UNKNOWN),
        "Frame rate" to (frameRate?.takeIf { it > 0 }?.let { formatFps(it) } ?: UNKNOWN),
        "Video" to (videoCodecName(videoMime) ?: UNKNOWN),
        "Audio" to (listOfNotNull(audioCodecName(audioMime), channelsName(audioChannels)).joinToString(" · ").ifEmpty { UNKNOWN }),
        "Bitrate" to (bitrateBps?.takeIf { it > 0 }?.let { formatBits(it.toLong()) } ?: UNKNOWN),
        "Download speed" to (bandwidthBps?.takeIf { it > 0 }?.let { formatBits(it) } ?: UNKNOWN),
        "Dropped frames" to (droppedFrames?.let { dropped ->
            val rendered = renderedFrames ?: 0
            if (rendered > 0) "$dropped of ${rendered + dropped}" else "$dropped"
        } ?: UNKNOWN),
    )

    private fun qualityName(): String? {
        val h = height ?: return null
        return when {
            h >= 2000 -> "4K"
            h >= 1000 -> "Full HD"
            h >= 700 -> "HD"
            else -> "SD"
        }
    }

    companion object {
        const val UNKNOWN = "Unknown"

        fun videoCodecName(mime: String?): String? = when (mime) {
            null -> null
            "video/avc" -> "H.264"
            "video/hevc" -> "HEVC (H.265)"
            "video/mpeg2" -> "MPEG-2"
            "video/av01" -> "AV1"
            "video/x-vnd.on2.vp9" -> "VP9"
            "video/mp4v-es" -> "MPEG-4"
            else -> mime.removePrefix("video/")
        }

        fun audioCodecName(mime: String?): String? = when (mime) {
            null -> null
            "audio/ac3" -> "Dolby Digital"
            "audio/eac3", "audio/eac3-joc" -> "Dolby Digital+"
            "audio/mp4a-latm" -> "AAC"
            "audio/mpeg", "audio/mpeg-L2" -> "MPEG"
            "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"
            "audio/opus" -> "Opus"
            else -> mime.removePrefix("audio/")
        }

        fun channelsName(count: Int?): String? = when (count) {
            null -> null
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> if (count > 0) "$count ch" else null
        }

        /** "25 fps", "29.97 fps". */
        fun formatFps(fps: Float): String =
            if (fps % 1f == 0f) "${fps.toInt()} fps" else String.format(Locale.ROOT, "%.2f fps", fps).replace(Regex("0+ fps$"), " fps")

        /** "850 kbps", "6.2 Mbps". */
        fun formatBits(bps: Long): String =
            if (bps >= 1_000_000) String.format(Locale.ROOT, "%.1f Mbps", bps / 1_000_000.0) else "${bps / 1000} kbps"
    }
}
