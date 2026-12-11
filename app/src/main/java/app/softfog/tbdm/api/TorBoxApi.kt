package app.softfog.tbdm.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * TorBox API client (spec 02-torbox-api.md). One instance per API key.
 *
 * The key is passed in, never stored here, and never logged: no logging interceptor is
 * installed, and every error message goes through [Redact].
 */
class TorBoxApi(
    private val client: OkHttpClient,
    private val apiKey: String,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL.toHttpUrl(),
) {
    /** `GET user/me`: checks the key and returns the account behind it. */
    suspend fun me(): UserMe = get(url("user/me"), UserMe.serializer())

    /** One page of `GET torrents/mylist`. */
    suspend fun torrentsPage(offset: Int, limit: Int, bypassCache: Boolean): List<TorrentDto> {
        val url = url("torrents/mylist").newBuilder()
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("bypass_cache", bypassCache.toString())
            .build()
        return get(url, ListSerializer(TorrentDto.serializer()))
    }

    /**
     * The whole library, page by page until a short page. [onPage] reports progress
     * (pages so far, torrents so far) so the UI is never silent.
     */
    suspend fun allTorrents(
        bypassCache: Boolean = false,
        pageSize: Int = PAGE_SIZE,
        onPage: (pages: Int, torrents: Int) -> Unit = { _, _ -> },
    ): List<TorrentDto> {
        val all = ArrayList<TorrentDto>()
        var pages = 0
        while (true) {
            val page = torrentsPage(all.size, pageSize, bypassCache)
            all += page
            pages++
            onPage(pages, all.size)
            if (page.size < pageSize || pages >= MAX_PAGES) return all
        }
    }

    /** `GET torrents/requestdl`: a fresh download URL for one file, resolved right before its turn. */
    suspend fun downloadUrl(torrentId: Long, fileId: Long): String {
        val url = url("torrents/requestdl").newBuilder()
            .addQueryParameter("token", apiKey)
            .addQueryParameter("torrent_id", torrentId.toString())
            .addQueryParameter("file_id", fileId.toString())
            .addQueryParameter("redirect", "false")
            .build()
        return get(url, String.serializer())
    }

    /**
     * `POST torrents/createtorrent` with a magnet link. [seed]: 1 auto, 2 yes, 3 no (null leaves
     * TorBox's default). The result carries TorBox's `detail`, e.g. "Found Cached Torrent".
     */
    suspend fun addMagnet(magnet: String, name: String? = null, seed: Int? = null): AddResult {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("magnet", magnet)
            .apply { if (!name.isNullOrBlank()) addFormDataPart("name", name) }
            .apply { if (seed != null) addFormDataPart("seed", seed.toString()) }
            .build()
        return create(body)
    }

    /** `POST torrents/createtorrent` with a `.torrent` file's bytes. */
    suspend fun addTorrentFile(fileName: String, bytes: ByteArray, name: String? = null, seed: Int? = null): AddResult {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, bytes.toRequestBody(TORRENT_TYPE))
            .apply { if (!name.isNullOrBlank()) addFormDataPart("name", name) }
            .apply { if (seed != null) addFormDataPart("seed", seed.toString()) }
            .build()
        return create(body)
    }

    private suspend fun create(body: RequestBody): AddResult {
        val (created, detail) = callWithDetail(Request.Builder().url(url("torrents/createtorrent")).post(body), CreatedTorrent.serializer(), allowNullData = true)
        return AddResult(created ?: CreatedTorrent(), detail)
    }

    /**
     * `GET torrents/exportdata?type=magnet`: the magnet TorBox holds for a torrent, with its
     * trackers. Its docs say it doesn't work for cached torrents (UNVERIFIED), so callers treat
     * any failure as "not available".
     */
    suspend fun exportMagnet(torrentId: Long): String {
        val url = url("torrents/exportdata").newBuilder()
            .addQueryParameter("torrent_id", torrentId.toString())
            .addQueryParameter("type", "magnet")
            .build()
        return get(url, String.serializer())
    }

    /** `POST torrents/controltorrent` with `operation: delete`. */
    suspend fun deleteTorrent(torrentId: Long) {
        val json = buildJsonObject {
            put("torrent_id", torrentId)
            put("operation", "delete")
        }
        post(url("torrents/controltorrent"), json.toString().toRequestBody(JSON_TYPE), JsonElement.serializer(), allowNullData = true)
    }

    private fun url(path: String): HttpUrl = baseUrl.newBuilder().addPathSegments(path).build()

    private suspend fun <T> get(url: HttpUrl, serializer: KSerializer<T>): T =
        call(Request.Builder().url(url).get(), serializer, allowNullData = false)

    private suspend fun <T> post(
        url: HttpUrl,
        body: RequestBody,
        serializer: KSerializer<T>,
        allowNullData: Boolean = false,
    ): T = call(Request.Builder().url(url).post(body), serializer, allowNullData)

    private suspend fun <T> call(builder: Request.Builder, serializer: KSerializer<T>, allowNullData: Boolean): T =
        callWithDetail(builder, serializer, allowNullData).first

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> callWithDetail(builder: Request.Builder, serializer: KSerializer<T>, allowNullData: Boolean): Pair<T, String?> =
        withContext(Dispatchers.IO) {
            val request = builder.header("Authorization", "Bearer $apiKey").build()
            val (status, text) = try {
                client.newCall(request).execute().use { it.code to it.body.string() }
            } catch (e: IOException) {
                throw TorBoxException.Network(e)
            }
            if (status == 401 || status == 403) throw TorBoxException.Unauthorized()
            val envelope = try {
                JSON.decodeFromString(ApiEnvelope.serializer(serializer), text)
            } catch (e: SerializationException) {
                if (status !in 200..299) throw TorBoxException.Http(status, null)
                throw TorBoxException.BadResponse(Redact.text(e.message ?: "unreadable JSON"))
            } catch (e: IllegalArgumentException) {
                if (status !in 200..299) throw TorBoxException.Http(status, null)
                throw TorBoxException.BadResponse(Redact.text(e.message ?: "unreadable JSON"))
            }
            if (!envelope.success) throw TorBoxException.Api(envelope.error, envelope.detail)
            if (status !in 200..299) throw TorBoxException.Http(status, envelope.detail)
            (envelope.data ?: if (allowNullData) (null as T) else throw TorBoxException.BadResponse("no data")) to envelope.detail
        }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.torbox.app/v1/api/"
        const val PAGE_SIZE = 1000
        /** Guards against a server that never returns a short page. */
        const val MAX_PAGES = 1000

        private val JSON_TYPE = "application/json".toMediaType()
        private val TORRENT_TYPE = "application/x-bittorrent".toMediaType()

        val JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        }
    }
}
