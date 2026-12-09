package app.storm.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.source
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The server answered with an HTTP error. A network failure is an [IOException] instead. */
class ApiException(val status: Int, message: String) : Exception("HTTP $status: $message")

data class FilePart(val file: File, val fileName: String, val mimeType: String = "application/octet-stream")

/** The part of the PocketBase REST API that Storm uses. */
interface PocketBaseApi {
    suspend fun update(collection: String, id: String, body: JsonObject, file: FilePart? = null): JsonObject
    suspend fun create(collection: String, body: JsonObject, file: FilePart? = null): JsonObject
    suspend fun list(collection: String, filter: String?, sort: String, perPage: Int): List<JsonObject>
}

data class AuthSession(val token: String, val userId: String, val email: String)

/**
 * OkHttp implementation. [baseUrl] is the Mac's Tailscale address, e.g. "http://storm-mac.tailnet.ts.net:8090".
 * [tokenProvider] returns the current auth token (or null when signed out).
 */
class OkHttpPocketBase(
    baseUrl: String,
    private val tokenProvider: () -> String?,
    private val client: OkHttpClient = defaultClient(),
) : PocketBaseApi {
    private val base: HttpUrl = normalizeUrl(baseUrl).toHttpUrl()
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun update(collection: String, id: String, body: JsonObject, file: FilePart?): JsonObject =
        send(Request.Builder().url(recordsUrl(collection).newBuilder().addPathSegment(id).build()).patch(bodyOf(body, file)))

    override suspend fun create(collection: String, body: JsonObject, file: FilePart?): JsonObject =
        send(Request.Builder().url(recordsUrl(collection)).post(bodyOf(body, file)))

    override suspend fun list(collection: String, filter: String?, sort: String, perPage: Int): List<JsonObject> {
        val url = recordsUrl(collection).newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("perPage", perPage.toString())
            .addQueryParameter("skipTotal", "1")
            .apply { if (filter != null) addQueryParameter("filter", filter) }
            .build()
        val reply = send(Request.Builder().url(url).get())
        return reply["items"]?.jsonArray?.map { it.jsonObject } ?: emptyList()
    }

    suspend fun signIn(email: String, password: String): AuthSession {
        val url = base.newBuilder().addPathSegments("api/collections/users/auth-with-password").build()
        val reply = send(Request.Builder().url(url).post(jsonOf("identity" to email, "password" to password).toBody()), auth = false)
        return reply.toSession()
    }

    /** Swaps a still-valid token for a fresh one. Throws [ApiException] 401 when it has expired. */
    suspend fun refresh(): AuthSession {
        val url = base.newBuilder().addPathSegments("api/collections/users/auth-refresh").build()
        return send(Request.Builder().url(url).post("{}".toRequestBody(JSON))).toSession()
    }

    suspend fun health(): Boolean = runCatching {
        send(Request.Builder().url(base.newBuilder().addPathSegments("api/health").build()).get(), auth = false)
        true
    }.getOrDefault(false)

    /** URL to download a stored file. PocketBase accepts the auth token as a `token` query only for protected files; ours are not protected. */
    fun fileUrl(collectionId: String, recordId: String, storedName: String): String =
        base.newBuilder().addPathSegments("api/files").addPathSegment(collectionId).addPathSegment(recordId)
            .addPathSegment(storedName).build().toString()

    /** URL of PocketBase's 320x320 thumbnail (needs the drive-extras migration; without it the full image comes back). */
    fun thumbUrl(collectionId: String, recordId: String, storedName: String): String =
        fileUrl(collectionId, recordId, storedName).toHttpUrl().newBuilder().addQueryParameter("thumb", "320x320").build().toString()

    /**
     * Creates a record whose file bytes are streamed from [open] (photo backup: straight from the phone's
     * gallery, without a temporary copy). [length] must be the exact byte count.
     */
    suspend fun createStreaming(
        collection: String,
        body: JsonObject,
        fileName: String,
        mimeType: String,
        length: Long,
        open: () -> java.io.InputStream,
    ): JsonObject {
        val stream = object : RequestBody() {
            override fun contentType() = mimeType.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: okio.BufferedSink) {
                open().use { input -> sink.writeAll(input.source()) }
            }
        }
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((key, value) in body) {
            multipart.addFormDataPart(key, if (value is JsonPrimitive && value.isString) value.content else value.toString())
        }
        multipart.addFormDataPart("file", fileName, stream)
        return send(Request.Builder().url(recordsUrl(collection)).post(multipart.build()))
    }

    /** Streams a stored file to [target]. */
    suspend fun download(url: String, target: File) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).withAuth().get().build()
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw ApiException(response.code, response.message)
            target.parentFile?.mkdirs()
            val tmp = File(target.path + ".part")
            response.body.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(target)) throw IOException("Could not save ${target.name}")
        }
    }

    private fun recordsUrl(collection: String) =
        base.newBuilder().addPathSegments("api/collections").addPathSegment(collection).addPathSegment("records").build()

    private fun bodyOf(body: JsonObject, file: FilePart?): RequestBody {
        if (file == null) return body.toBody()
        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((key, value) in body) {
            // Multipart fields are strings; JSON values (objects, arrays) go as their JSON text.
            val text = if (value is JsonPrimitive && value.isString) value.content else value.toString()
            multipart.addFormDataPart(key, text)
        }
        multipart.addFormDataPart("file", file.fileName, file.file.asRequestBody(file.mimeType.toMediaType()))
        return multipart.build()
    }

    private fun JsonObject.toBody() = toString().toRequestBody(JSON)

    private fun Request.Builder.withAuth(): Request.Builder {
        tokenProvider()?.let { header("Authorization", it) }
        return this
    }

    private suspend fun send(builder: Request.Builder, auth: Boolean = true): JsonObject = withContext(Dispatchers.IO) {
        if (auth) builder.withAuth()
        client.newCall(builder.build()).await().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) {
                val message = runCatching { json.parseToJsonElement(text).jsonObject.str("message") }.getOrNull()
                throw ApiException(response.code, message?.ifEmpty { null } ?: response.message)
            }
            if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text).jsonObject
        }
    }

    private fun JsonObject.toSession(): AuthSession {
        val record = obj("record") ?: JsonObject(emptyMap())
        return AuthSession(str("token"), record.str("id"), record.str("email"))
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.MINUTES) // large drive uploads
            .build()

        /** Same rules as Hub's normalizeUrl: add http:// when missing, drop trailing slashes. */
        fun normalizeUrl(url: String): String {
            var cleaned = url.trim()
            if (cleaned.isEmpty()) cleaned = "http://127.0.0.1:8090"
            if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)) cleaned = "http://$cleaned"
            return cleaned.trimEnd('/')
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response)
        override fun onFailure(call: Call, e: IOException) { if (!cont.isCancelled) cont.resumeWithException(e) }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
