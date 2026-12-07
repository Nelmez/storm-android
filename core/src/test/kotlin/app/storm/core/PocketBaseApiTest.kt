package app.storm.core

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PocketBaseApiTest {
    private val server = MockWebServer()
    private lateinit var api: OkHttpPocketBase

    @Before fun setUp() { server.start(); api = OkHttpPocketBase(server.url("/").toString(), { "tok123" }) }
    @After fun tearDown() { server.close() }

    @Test fun listSendsCursorFilterAndToken() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"items":[{"id":"a"}]}""").build())
        val items = api.list("tasks", "(updated > 'U' || (updated = 'U' && id > 'I'))", "updated,id", 500)
        assertEquals("a", items.single().str("id"))
        val req = server.takeRequest()
        assertEquals("/api/collections/tasks/records", req.url.encodedPath)
        assertEquals("updated,id", req.url.queryParameter("sort"))
        assertEquals("(updated > 'U' || (updated = 'U' && id > 'I'))", req.url.queryParameter("filter"))
        assertEquals("tok123", req.headers["Authorization"])
    }

    @Test fun errorsCarryTheStatus() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("""{"message":"The requested resource wasn't found."}""").build())
        val e = runCatching { api.update("tasks", "x", jsonOf("title" to "t")) }.exceptionOrNull() as ApiException
        assertEquals(404, e.status)
        assertEquals("PATCH", server.takeRequest().method)
    }

    @Test fun fileUploadIsMultipart() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"id":"f"}""").build())
        val tmp = kotlin.io.path.createTempFile(suffix = ".txt").toFile().apply { writeText("bytes") }
        api.create("files", jsonOf("id" to "f", "name" to "a.txt", "folderPath" to "/"), FilePart(tmp, "a.txt", "text/plain"))
        val req = server.takeRequest()
        assertTrue(req.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        val body = req.body!!.utf8()
        assertTrue(body.contains("name=\"file\"; filename=\"a.txt\""))
        assertTrue(body.contains("bytes"))
    }

    @Test fun normalizesUrls() {
        assertEquals("http://mac.tail1234.ts.net:8090", OkHttpPocketBase.normalizeUrl(" mac.tail1234.ts.net:8090/ "))
    }
}
