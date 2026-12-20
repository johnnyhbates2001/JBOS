package dev.jbos.tv.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamInfoTest {
    @Test fun describesAKnownStream() {
        val info = StreamInfo(1920, 1080, 25f, "video/avc", "audio/ac3", 6, 6_200_000, 18_400_000, 3, 1200)
        assertEquals(
            listOf(
                "Resolution" to "1920 × 1080 (Full HD)",
                "Frame rate" to "25 fps",
                "Video" to "H.264",
                "Audio" to "Dolby Digital · 5.1",
                "Bitrate" to "6.2 Mbps",
                "Download speed" to "18.4 Mbps",
                "Dropped frames" to "3 of 1203",
            ),
            info.rows(),
        )
    }

    @Test fun unknownsSayUnknown() {
        assertEquals(List(7) { StreamInfo.UNKNOWN }, StreamInfo().rows().map { it.second })
    }

    @Test fun formats() {
        assertEquals("29.97 fps", StreamInfo.formatFps(29.97f))
        assertEquals("23.98 fps", StreamInfo.formatFps(23.976f))
        assertEquals("50 fps", StreamInfo.formatFps(50f))
        assertEquals("850 kbps", StreamInfo.formatBits(850_000))
        assertEquals("HEVC (H.265)", StreamInfo.videoCodecName("video/hevc"))
        assertEquals("3840 × 2160 (4K)", StreamInfo(3840, 2160).rows().first().second)
        assertEquals("720 × 576 (SD)", StreamInfo(720, 576).rows().first().second)
    }
}
