package app.softfog.tbdm.api

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Runs the client against canned responses: no network, no MockWebServer dependency. */
class TorBoxApiTest {

    private class Fake(private val answer: (Request) -> Pair<Int, String>) : Interceptor {
        val requests = mutableListOf<Request>()
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            requests += request
            val (code, body) = answer(request)
            return Response.Builder()
                .request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("x")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private fun api(fake: Interceptor) =
        TorBoxApi(OkHttpClient.Builder().addInterceptor(fake).build(), apiKey = KEY)

    // Shape taken from the user's real response of 2026-11-27 (values invented).
    private val torrentJson = """
        {"id": 7, "auth_id": "a", "server": 1, "hash": "abc", "name": "The Show (2026)",
         "magnet": null, "size": 152421, "active": false, "created_at": "2026-11-20T10:00:00Z",
         "updated_at": "2026-11-21T10:00:00Z", "download_state": "cached", "progress": 1,
         "download_finished": true, "download_present": true, "cached": true, "tags": [],
         "files": [{"id": 0, "md5": null, "hash": "h", "name": "The Show (2026)/Subs/Brazilian.por.srt",
                    "size": 152421, "zipped": false, "s3_path": "s", "infected": false,
                    "mimetype": "application/x-subrip", "short_name": "Brazilian.por.srt",
                    "absolute_path": "p", "opensubtitles_hash": null}]}
    """.trimIndent()

    @Test fun `parses mylist with unknown fields and folder-prefixed names`() = runBlocking {
        val fake = Fake { 200 to """{"success": true, "detail": "ok", "data": [$torrentJson]}""" }
        val list = api(fake).torrentsPage(0, 1000, bypassCache = false)
        assertEquals(1, list.size)
        val file = list[0].files.single()
        assertEquals("The Show (2026)/Subs/Brazilian.por.srt", file.name)
        assertEquals("Brazilian.por.srt", file.shortName)
        assertEquals(152421L, file.size)
        assertNotNull(parseTorBoxTime(list[0].createdAt))
        val sent = fake.requests.single()
        assertEquals("Bearer $KEY", sent.header("Authorization"))
        assertEquals("0", sent.url.queryParameter("offset"))
    }

    @Test fun `pages until a short page`() = runBlocking {
        val fake = Fake { req ->
            val offset = req.url.queryParameter("offset")!!.toInt()
            val count = if (offset < 4) 2 else 1
            val items = (0 until count).joinToString(",") { """{"id": ${offset + it}, "name": "t${offset + it}"}""" }
            200 to """{"success": true, "data": [$items]}"""
        }
        val seen = mutableListOf<Pair<Int, Int>>()
        val all = api(fake).allTorrents(pageSize = 2) { p, t -> seen += p to t }
        assertEquals(5, all.size)
        assertEquals(listOf(1 to 2, 2 to 4, 3 to 5), seen)
    }

    @Test fun `401 is Unauthorized`() = runBlocking {
        val fake = Fake { 401 to """{"success": false, "error": "AUTH_ERROR"}""" }
        try { api(fake).me(); fail() } catch (e: TorBoxException.Unauthorized) { }
    }

    @Test fun `success false carries code and detail`() = runBlocking {
        val fake = Fake { 200 to """{"success": false, "error": "ACTIVE_LIMIT", "detail": "Too many active", "data": null}""" }
        try { api(fake).addMagnet("magnet:?xt=urn:btih:x"); fail() } catch (e: TorBoxException.Api) {
            assertEquals("ACTIVE_LIMIT", e.code)
            assertEquals("Too many active", e.message)
        }
    }

    @Test fun `requestdl returns the URL and network errors never leak the key`() = runBlocking {
        val ok = Fake { 200 to """{"success": true, "data": "https://cdn.example/file?sig=1"}""" }
        assertEquals("https://cdn.example/file?sig=1", api(ok).downloadUrl(7, 0))
        assertEquals(KEY, ok.requests.single().url.queryParameter("token"))

        val failing = Interceptor { chain -> throw IOException("failed to connect to ${chain.request().url}") }
        try { api(failing).downloadUrl(7, 0); fail() } catch (e: TorBoxException.Network) {
            assertFalse(e.message!!.contains(KEY))
            assertTrue(e.message!!.contains("token=REDACTED"))
        }
    }

    @Test fun `createtorrent sends seed and returns TorBox's detail`() = runBlocking {
        val fake = Fake { 200 to """{"success": true, "detail": "Found Cached Torrent. Using Cached Torrent.", "data": {"torrent_id": 9, "name": "N", "hash": "abc"}}""" }
        val r = api(fake).addMagnet("magnet:?xt=urn:btih:abc", seed = 3)
        assertEquals(9L, r.created.torrentId)
        assertTrue(r.cached)
        val body = okio.Buffer().also { fake.requests.single().body!!.writeTo(it) }.readUtf8()
        assertTrue(body.contains("name=\"seed\""))
    }

    @Test fun `exportdata returns the magnet`() = runBlocking {
        val fake = Fake { 200 to """{"success": true, "data": "magnet:?xt=urn:btih:abc&tr=x"}""" }
        assertEquals("magnet:?xt=urn:btih:abc&tr=x", api(fake).exportMagnet(9))
        assertEquals("magnet", fake.requests.single().url.queryParameter("type"))
    }

    @Test fun `delete accepts null data`() = runBlocking {
        val fake = Fake { 200 to """{"success": true, "detail": "deleted", "data": null}""" }
        api(fake).deleteTorrent(7)
        assertEquals("POST", fake.requests.single().method)
    }

    @Test fun `redaction covers token params and bearer headers`() {
        assertEquals("GET /x?token=REDACTED&file_id=1", Redact.text("GET /x?token=$KEY&file_id=1"))
        assertEquals("Authorization: Bearer REDACTED", Redact.text("Authorization: Bearer $KEY"))
    }

    @Test fun `lenient time parsing`() {
        assertNotNull(parseTorBoxTime("2026-11-20T10:00:00Z"))
        assertNotNull(parseTorBoxTime("2026-11-20T10:00:00+00:00"))
        assertNotNull(parseTorBoxTime("2026-11-20T10:00:00.123456"))
        assertNull(parseTorBoxTime("yesterday"))
    }

    private companion object { const val KEY = "secret-key-123" }
}
