package dev.jbos.xtream.opensubtitles

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * OpenSubtitles' file hash: the file's size plus the sum of its first and last 64 KiB read as
 * little-endian 64-bit numbers, as 16 hex digits. It finds subtitles timed to this very copy.
 * Read with two range requests; only the hash is ever sent on, never the stream's address.
 */
object MovieHash {
    const val CHUNK = 65_536

    fun of(size: Long, head: ByteArray, tail: ByteArray): String? {
        if (size < CHUNK || head.size < CHUNK || tail.size < CHUNK) return null
        var hash = size
        hash += sum(head, 0)
        hash += sum(tail, tail.size - CHUNK)
        return "%016x".format(hash)
    }

    private fun sum(bytes: ByteArray, from: Int): Long {
        var total = 0L
        var i = from
        val end = from + CHUNK
        while (i < end) {
            var word = 0L
            for (b in 7 downTo 0) word = (word shl 8) or (bytes[i + b].toLong() and 0xff)
            total += word
            i += 8
        }
        return total
    }

    /** The hash of the file at [url], or null when the server won't serve byte ranges (live or HLS streams). */
    suspend fun fetch(http: OkHttpClient, url: String): String? = withContext(Dispatchers.IO) {
        val (head, size) = range(http, url, "bytes=0-${CHUNK - 1}") ?: return@withContext null
        if (size == null || size < CHUNK) return@withContext null
        val (tail, _) = range(http, url, "bytes=${size - CHUNK}-${size - 1}") ?: return@withContext null
        of(size, head, tail)
    }

    /** The bytes of one range and the file's full size (from Content-Range); null unless it is a 206. */
    private fun range(http: OkHttpClient, url: String, range: String): Pair<ByteArray, Long?>? =
        http.newCall(Request.Builder().url(url).header("Range", range).build()).execute().use { response ->
            if (response.code != 206) return null
            val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            val bytes = response.body?.source()?.let { source ->
                source.request(CHUNK.toLong())
                source.buffer.readByteArray(minOf(CHUNK.toLong(), source.buffer.size))
            } ?: return null
            bytes to total
        }
}
