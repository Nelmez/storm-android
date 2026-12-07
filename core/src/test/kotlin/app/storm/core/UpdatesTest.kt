package app.storm.core

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdatesTest {
    private val body = """{"tag_name":"v0.1.12","body":"notes","assets":[
        {"name":"other.txt","url":"https://api/x/1","size":1},
        {"name":"storm-debug.apk","url":"https://api/x/2","size":15240331}]}"""

    @Test fun parsesLatestRelease() {
        val r = GitHubReleases("a/b", { null }).parse(body)!!
        assertEquals(12, r.version)
        assertEquals("https://api/x/2", r.assetUrl)
        assertEquals(15240331L, r.sizeBytes)
    }

    @Test fun releaseWithoutTheApkIsIgnored() {
        assertNull(GitHubReleases("a/b", { null }).parse("""{"tag_name":"v0.1.3","assets":[]}"""))
    }

    @Test fun sendsTheTokenAsBearer() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse.Builder().body(body).build())
        val r = GitHubReleases("a/b", { "ghp_secret" }, apiBase = server.url("/").toString().trimEnd('/')).latest()!!
        assertEquals("v0.1.12", r.tag)
        val req = server.takeRequest()
        assertEquals("/repos/a/b/releases/latest", req.url.encodedPath)
        assertEquals("Bearer ghp_secret", req.headers["Authorization"])
        server.close()
    }

    @Test fun missingTokenOnPrivateRepoGivesAHelpfulError() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse.Builder().code(404).body("""{"message":"Not Found"}""").build())
        val e = runCatching { GitHubReleases("a/b", { null }, apiBase = server.url("/").toString().trimEnd('/')).latest() }.exceptionOrNull()
        assertEquals(true, e?.message?.contains("add a GitHub token"))
        server.close()
    }
}
