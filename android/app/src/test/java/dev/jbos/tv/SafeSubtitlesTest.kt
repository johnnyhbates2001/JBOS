package dev.jbos.tv

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.upstream.Loader
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import dev.jbos.tv.ui.player.PlaybackErrors
import dev.jbos.tv.ui.player.SafeSubtitleParserFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafeSubtitlesTest {
    private val ssa = Format.Builder().setSampleMimeType(MimeTypes.TEXT_SSA).build()

    /** A parser that throws on lines containing "BAD", like Media3's SSA parser on some files. */
    private object Fussy : SubtitleParser.Factory {
        override fun supportsFormat(format: Format) = true
        override fun getCueReplacementBehavior(format: Format) = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE
        override fun create(format: Format) = object : SubtitleParser {
            override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions, output: Consumer<CuesWithTiming>) {
                val text = String(data, offset, length)
                check(!text.contains("BAD"))
                output.accept(CuesWithTiming(emptyList(), 0, 1_000_000))
            }
            override fun getCueReplacementBehavior() = Format.CUE_REPLACEMENT_BEHAVIOR_MERGE
        }
    }

    @Test
    fun aBrokenSubtitleLine_isSkipped_andTheRestStillParse() {
        val parser = SafeSubtitleParserFactory(Fussy).create(ssa)
        val out = mutableListOf<CuesWithTiming>()
        for (line in listOf("fine", "BAD line", "fine again")) {
            parser.parse(line.toByteArray(), SubtitleParser.OutputOptions.allCues(), out::add)
        }
        assertEquals(2, out.size)
    }

    @Test
    fun realSsaSubtitles_stillParse() {
        val factory = SafeSubtitleParserFactory()
        assertTrue(factory.supportsFormat(ssa))
        val parser = factory.create(ssa)
        val sample = "Dialogue: 0:00:01.00,0:00:02.50,Default,,0,0,0,,Hello there"
        // Passes straight through to the real parser, and doesn't throw.
        parser.parse(sample.toByteArray(), SubtitleParser.OutputOptions.allCues()) {}
    }

    @Test
    fun aCrashWhileReading_isAReadingFault_notAConnectionProblem() {
        val crash = PlaybackException("Source error", Loader.UnexpectedLoaderException(IllegalStateException()), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        assertTrue(PlaybackErrors.isReadingFault(crash))

        val dropped = PlaybackException("Source error", HttpDataSource.HttpDataSourceException(DataSpec.Builder().setUri("http://example.invalid/").build(), PlaybackException.ERROR_CODE_IO_UNSPECIFIED, HttpDataSource.HttpDataSourceException.TYPE_READ), PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        assertFalse(PlaybackErrors.isReadingFault(dropped))
        assertFalse(PlaybackErrors.isReadingFault(ParserException.createForMalformedContainer("bad", null)))
    }
}
