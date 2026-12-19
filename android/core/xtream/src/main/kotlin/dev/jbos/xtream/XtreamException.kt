package dev.jbos.xtream

/**
 * Every failure the client can produce. A sealed class means `when` over it must handle every case,
 * which keeps the UI's error messages complete.
 */
sealed class XtreamException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidCredentials : XtreamException("The server rejected the username or password.")
    class Http(val code: Int) : XtreamException("The server returned HTTP $code.")
    class Network(cause: Throwable) : XtreamException("Could not reach the server: ${cause.message ?: cause.javaClass.simpleName}", cause)
    class Parse(message: String, cause: Throwable? = null) : XtreamException(message, cause)
    class NotFound(message: String) : XtreamException(message)
    class InvalidUrl(input: String) : XtreamException("\"$input\" is not a valid server URL.")
}
