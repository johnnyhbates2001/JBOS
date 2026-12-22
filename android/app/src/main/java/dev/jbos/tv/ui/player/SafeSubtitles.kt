package dev.jbos.tv.ui.player

import androidx.media3.common.Format
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import dev.jbos.data.log.JbosLog

/**
 * Subtitle parsers that skip a line they can't read instead of failing. Subtitles inside an MKV
 * are parsed while the video is read, so one broken line (Media3's SSA parser throws on some)
 * stopped the whole film or episode from that point on.
 */
@UnstableApi
class SafeSubtitleParserFactory(
    private val delegate: SubtitleParser.Factory = DefaultSubtitleParserFactory(),
) : SubtitleParser.Factory {
    override fun supportsFormat(format: Format): Boolean = delegate.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int = delegate.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser = SafeSubtitleParser(delegate.create(format), format.sampleMimeType)
}

@UnstableApi
internal class SafeSubtitleParser(private val delegate: SubtitleParser, private val mimeType: String?) : SubtitleParser {
    private var skipped = 0

    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) {
        try {
            delegate.parse(data, offset, length, outputOptions, output)
        } catch (e: RuntimeException) {
            skipped++
            // Once, then every 50th: a file can have many broken lines.
            if (skipped == 1 || skipped % 50 == 0) JbosLog.w("Player", "Skipped $skipped unreadable subtitle line(s) ($mimeType)", e)
        }
    }

    override fun getCueReplacementBehavior(): Int = delegate.cueReplacementBehavior

    override fun reset() = delegate.reset()
}
