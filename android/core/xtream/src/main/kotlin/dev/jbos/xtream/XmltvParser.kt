package dev.jbos.xtream

import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class XmltvChannel(val id: String, val displayName: String?, val iconUrl: String?)

data class XmltvProgramme(
    val channelId: String,
    val startEpochMs: Long,
    val stopEpochMs: Long,
    val title: String,
    val description: String?,
)

/**
 * Streaming XMLTV parser. XMLTV feeds can be hundreds of MB, so this never builds a DOM. It walks
 * the document with a pull parser and hands each channel and programme to a callback, so the caller
 * can write them to the database in batches.
 *
 * The [XmlPullParser] is passed in: on Android use `Xml.newPullParser()`; in JVM tests use kxml2.
 */
class XmltvParser(private val parserFactory: () -> XmlPullParser) {

    /** Optionally restrict programmes to these channel ids (e.g. only channels in the catalog). */
    fun parse(
        input: InputStream,
        channelFilter: ((String) -> Boolean)? = null,
        onChannel: (XmltvChannel) -> Unit = {},
        onProgramme: (XmltvProgramme) -> Unit,
    ) {
        val p = parserFactory()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)

        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (p.name) {
                    "channel" -> readChannel(p)?.let(onChannel)
                    "programme" -> {
                        val channel = p.getAttributeValue(null, "channel")
                        if (channel != null && (channelFilter == null || channelFilter(channel))) {
                            readProgramme(p, channel)?.let(onProgramme)
                        } else {
                            skip(p)
                        }
                    }
                }
            }
            event = p.next()
        }
    }

    private fun readChannel(p: XmlPullParser): XmltvChannel? {
        val id = p.getAttributeValue(null, "id")
        var name: String? = null
        var icon: String? = null
        val depth = p.depth
        while (!(p.next() == XmlPullParser.END_TAG && p.depth == depth)) {
            if (p.eventType == XmlPullParser.END_DOCUMENT) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.name) {
                "display-name" -> if (name == null) name = readText(p) else skip(p)
                "icon" -> icon = icon ?: p.getAttributeValue(null, "src")
            }
        }
        return id?.let { XmltvChannel(it, name, icon) }
    }

    private fun readProgramme(p: XmlPullParser, channel: String): XmltvProgramme? {
        val start = parseTime(p.getAttributeValue(null, "start"))
        val stop = parseTime(p.getAttributeValue(null, "stop"))
        var title: String? = null
        var desc: String? = null
        val depth = p.depth
        while (!(p.next() == XmlPullParser.END_TAG && p.depth == depth)) {
            if (p.eventType == XmlPullParser.END_DOCUMENT) break
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.name) {
                "title" -> if (title == null) title = readText(p) else skip(p)
                "desc" -> if (desc == null) desc = readText(p) else skip(p)
                else -> skip(p)
            }
        }
        if (start == null || stop == null || title.isNullOrBlank()) return null
        return XmltvProgramme(channel, start, stop, title, desc?.takeIf { it.isNotBlank() })
    }

    private fun readText(p: XmlPullParser): String {
        val sb = StringBuilder()
        val depth = p.depth
        while (!(p.next() == XmlPullParser.END_TAG && p.depth == depth)) {
            if (p.eventType == XmlPullParser.END_DOCUMENT) break
            if (p.eventType == XmlPullParser.TEXT) sb.append(p.text)
        }
        return sb.toString().trim()
    }

    /** Skips the current element and all its children. */
    private fun skip(p: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    companion object {
        private val BASE = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

        /** XMLTV time: "20241219090000 +0100" (offset optional, defaults to UTC). Returns epoch ms. */
        fun parseTime(raw: String?): Long? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val digits = trimmed.takeWhile { it.isDigit() }.padEnd(14, '0').take(14)
            val local = runCatching { LocalDateTime.parse(digits, BASE) }.getOrNull() ?: return null
            val offsetText = trimmed.drop(trimmed.takeWhile { it.isDigit() }.length).trim()
            val offset = Regex("""^([+-])(\d{2}):?(\d{2})$""").find(offsetText)?.let { m ->
                val sign = if (m.groupValues[1] == "-") -1 else 1
                ZoneOffset.ofHoursMinutes(sign * m.groupValues[2].toInt(), sign * m.groupValues[3].toInt())
            } ?: ZoneOffset.UTC
            return local.toInstant(offset).toEpochMilli()
        }
    }
}
