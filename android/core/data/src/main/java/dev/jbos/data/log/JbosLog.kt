package dev.jbos.data.log

import android.util.Log

/**
 * The app's diagnostic log. Read it with `adb logcat -s JBOS-App JBOS-Sync JBOS-Catalog JBOS-Player JBOS-HTTP`.
 *
 * Two rules:
 * - **INFO or higher only.** Fire OS drops DEBUG and VERBOSE by default (`persist.log.tag=I`),
 *   so lower levels would never show up on a real Fire TV.
 * - **No credentials.** Xtream URLs carry the username and password in their path or query,
 *   so never log a URL, an account id or credentials. Use [describe] for exceptions: it strips
 *   anything that looks like a URL or a password parameter from the message.
 */
object JbosLog {
    fun i(tag: String, message: String) {
        Log.i("JBOS-$tag", message)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        Log.w("JBOS-$tag", if (error == null) message else "$message: ${describe(error)}")
    }

    /** Exception class and a redacted message, e.g. `Network: Could not reach the server: timeout`. */
    fun describe(error: Throwable): String {
        val name = error.javaClass.simpleName.ifEmpty { error.javaClass.name }
        val message = error.message?.let(::redact)?.takeIf { it.isNotBlank() }
        return if (message == null) name else "$name: $message"
    }

    /** Replaces URLs and `username=`/`password=` values, which may contain credentials. */
    fun redact(text: String): String = text
        .replace(URL, "<url>")
        .replace(SECRET_PARAM, "$1=<redacted>")

    /** Milliseconds since [startNanos] (from [System.nanoTime]). */
    fun msSince(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000

    private val URL = Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://\S+""")
    private val SECRET_PARAM = Regex("""(?i)\b(username|password)=[^&\s]*""")
}
