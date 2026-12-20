package dev.jbos.xtream.internal

/**
 * Xtream's short EPG sends titles and descriptions base64-encoded, but some panels send plain
 * text. java.util.Base64 needs API 26 and Fire TV Sticks run API 25, hence this small decoder.
 */
internal object Base64Text {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val looksEncoded = Regex("^[A-Za-z0-9+/\\s]+={0,2}$")

    /** Decodes [text] if it is valid base64 of UTF-8 text, else returns it unchanged. */
    fun decodeOrSelf(text: String): String {
        val compact = text.filterNot { it.isWhitespace() }
        if (compact.length < 4 || compact.length % 4 != 0 || !looksEncoded.matches(compact)) return text
        val bytes = decode(compact) ?: return text
        val decoded = runCatching {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull() ?: return text
        return if (decoded.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) text else decoded
    }

    private fun decode(s: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream(s.length * 3 / 4)
        var buffer = 0
        var bits = 0
        for (c in s) {
            if (c == '=') break
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }
}
