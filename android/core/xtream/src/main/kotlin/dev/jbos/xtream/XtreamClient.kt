package dev.jbos.xtream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.QueryMap
import retrofit2.http.Streaming
import java.io.IOException
import java.io.InputStream

/** Retrofit describes the HTTP shape; parsing is done by [XtreamParser] on the raw body. */
internal interface XtreamService {
    @Streaming
    @GET("player_api.php")
    suspend fun playerApi(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String? = null,
        @QueryMap extra: Map<String, String> = emptyMap(),
    ): Response<ResponseBody>

    @Streaming
    @GET("xmltv.php")
    suspend fun xmltv(
        @Query("username") username: String,
        @Query("password") password: String,
    ): Response<ResponseBody>
}

/**
 * Xtream Codes API client for one account. Create one per credentials set; it is cheap.
 *
 * Bulk endpoints are exposed in a "use" style: `liveStreams { seq -> ... }` hands you a lazy
 * sequence that is valid only inside the block (the HTTP body is closed afterwards). That lets the
 * caller write items to the database as they are parsed.
 */
class XtreamClient(
    val credentials: XtreamCredentials,
    okHttpClient: OkHttpClient,
) {
    private val service: XtreamService = Retrofit.Builder()
        // Retrofit requires a trailing slash; base URLs may contain a sub-path.
        .baseUrl(credentials.baseUrl.toString().trimEnd('/') + "/")
        .client(okHttpClient)
        .build()
        .create(XtreamService::class.java)

    val urls = StreamUrlBuilder(credentials)

    // ---------- Account ----------

    /** Validates the credentials. Throws [XtreamException.InvalidCredentials] when rejected. */
    suspend fun account(): XtreamAccount = text(null).let(XtreamParser::parseAccount)

    // ---------- Categories (small; returned as lists) ----------

    suspend fun liveCategories(): List<XtreamCategory> = list("get_live_categories", mapper = XtreamParser::category)
    suspend fun vodCategories(): List<XtreamCategory> = list("get_vod_categories", mapper = XtreamParser::category)
    suspend fun seriesCategories(): List<XtreamCategory> = list("get_series_categories", mapper = XtreamParser::category)

    // ---------- Streams (potentially huge; streamed) ----------

    suspend fun <R> liveStreams(categoryId: String? = null, block: suspend (Sequence<XtreamLiveStream>) -> R): R =
        stream("get_live_streams", categoryParam(categoryId), XtreamParser::liveStream, block)

    suspend fun <R> vodStreams(categoryId: String? = null, block: suspend (Sequence<XtreamVodStream>) -> R): R =
        stream("get_vod_streams", categoryParam(categoryId), XtreamParser::vodStream, block)

    suspend fun <R> series(categoryId: String? = null, block: suspend (Sequence<XtreamSeries>) -> R): R =
        stream("get_series", categoryParam(categoryId), XtreamParser::series, block)

    // ---------- Details ----------

    suspend fun vodInfo(vodId: Long): XtreamVodInfo =
        XtreamParser.parseVodInfo(text("get_vod_info", mapOf("vod_id" to vodId.toString())), vodId)

    suspend fun seriesInfo(seriesId: Long): XtreamSeriesInfo =
        XtreamParser.parseSeriesInfo(text("get_series_info", mapOf("series_id" to seriesId.toString())))

    // ---------- EPG ----------

    /** The next [limit] programmes for one live stream (get_short_epg). */
    suspend fun shortEpg(streamId: Long, limit: Int = 10): List<XtreamEpgListing> =
        XtreamParser.parseShortEpg(text("get_short_epg", mapOf("stream_id" to streamId.toString(), "limit" to limit.toString())))

    /** Opens the XMLTV feed as a stream. Pass it to [XmltvParser]; it is closed after [block]. */
    suspend fun <R> xmltv(block: suspend (InputStream) -> R): R = withContext(Dispatchers.IO) {
        val body = execute { service.xmltv(credentials.username, credentials.password) }
        body.use { block(it.byteStream()) }
    }

    // ---------- Internals ----------

    private fun categoryParam(categoryId: String?) =
        if (categoryId != null) mapOf("category_id" to categoryId) else emptyMap()

    private suspend fun text(action: String?, extra: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            execute { service.playerApi(credentials.username, credentials.password, action, extra) }
                .use { body ->
                    try {
                        body.string()
                    } catch (e: IOException) {
                        throw XtreamException.Network(e)
                    }
                }
        }

    private suspend fun <T : Any> list(
        action: String,
        extra: Map<String, String> = emptyMap(),
        mapper: (kotlinx.serialization.json.JsonObject) -> T?,
    ): List<T> = stream(action, extra, mapper) { it.toList() }

    private suspend fun <T : Any, R> stream(
        action: String,
        extra: Map<String, String>,
        mapper: (kotlinx.serialization.json.JsonObject) -> T?,
        block: suspend (Sequence<T>) -> R,
    ): R = withContext(Dispatchers.IO) {
        val body = execute { service.playerApi(credentials.username, credentials.password, action, extra) }
        body.use {
            try {
                block(XtreamParser.parseList(it.byteStream(), mapper))
            } catch (e: XtreamException) {
                throw e
            } catch (e: IOException) {
                throw XtreamException.Network(e)
            } catch (e: kotlinx.serialization.SerializationException) {
                throw XtreamException.Parse("The server sent malformed data for $action", e)
            } catch (e: IllegalArgumentException) {
                // kotlinx.serialization reports some malformed input as IllegalArgumentException.
                throw XtreamException.Parse("The server sent malformed data for $action", e)
            }
        }
    }

    /** Runs the call and maps transport/HTTP failures to [XtreamException]. */
    private suspend fun execute(call: suspend () -> Response<ResponseBody>): ResponseBody {
        val response = try {
            call()
        } catch (e: IOException) {
            throw XtreamException.Network(e)
        }
        if (response.code() == 401 || response.code() == 403) {
            response.errorBody()?.close()
            throw XtreamException.InvalidCredentials()
        }
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw XtreamException.Http(response.code())
        }
        return response.body() ?: throw XtreamException.Parse("Empty response from server")
    }
}
