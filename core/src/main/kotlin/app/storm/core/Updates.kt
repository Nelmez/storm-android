package app.storm.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** The newest GitHub release. [version] is the number at the end of the tag (v0.1.7 -> 7), matching the app's versionCode. */
data class ReleaseInfo(val tag: String, val version: Int, val assetUrl: String, val sizeBytes: Long, val notes: String)

/**
 * Looks up and downloads the latest release of a (possibly private) GitHub repo.
 * Private repos need [token]: a fine-grained personal access token with read-only "Contents" on the repo.
 */
class GitHubReleases(
    private val repo: String,
    private val token: () -> String?,
    private val assetName: String = "storm-debug.apk",
    private val apiBase: String = "https://api.github.com",
    private val client: OkHttpClient = OkHttpClient.Builder().followRedirects(true).build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Null when the repo has no release with the expected asset. */
    suspend fun latest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val request = base("$apiBase/repos/$repo/releases/latest").header("Accept", "application/vnd.github+json").build()
        client.newCall(request).execute().use { r ->
            val text = r.body.string()
            if (r.code == 404 && token().isNullOrBlank()) throw IOException("GitHub says not found. If the repo is private, add a GitHub token in Settings.")
            if (r.code == 404) return@use null
            if (!r.isSuccessful) throw IOException("GitHub answered ${r.code}" + if (r.code == 401) ": the token was refused" else "")
            parse(text)
        }
    }

    /** Streams the APK to [target]. */
    suspend fun download(release: ReleaseInfo, target: File) = withContext(Dispatchers.IO) {
        val request = base(release.assetUrl).header("Accept", "application/octet-stream").build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Download failed: HTTP ${r.code}")
            target.parentFile?.mkdirs()
            val tmp = File(target.path + ".part")
            r.body.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(target)) throw IOException("Could not save the update")
        }
    }

    private fun base(url: String): Request.Builder = Request.Builder().url(url).apply {
        token()?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer ${it.trim()}") }
        header("X-GitHub-Api-Version", "2022-11-28")
    }

    internal fun parse(text: String): ReleaseInfo? {
        val o = json.parseToJsonElement(text).jsonObject
        val tag = o.str("tag_name")
        val version = Regex("(\\d+)$").find(tag)?.value?.toIntOrNull() ?: return null
        val asset = o.arr("assets")?.map { it.jsonObject }?.firstOrNull { it.str("name") == assetName } ?: return null
        return ReleaseInfo(tag, version, asset.str("url"), asset.long("size") ?: 0, o.str("body"))
    }
}
