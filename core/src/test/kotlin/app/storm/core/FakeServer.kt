package app.storm.core

import kotlinx.serialization.json.JsonObject
import java.io.IOException

/** In-memory stand-in for PocketBase with the behaviour the sync engine relies on. */
class FakeServer : PocketBaseApi {
    val tables = mutableMapOf<String, MutableMap<String, JsonObject>>()
    var online = true
    var rejectStatus: Int? = null
    private var clockMs = 1_765_000_000_000L
    var sameTimestamp = false // make every write share one `updated`, to test the (updated, id) cursor
    val calls = mutableListOf<String>()
    /** Collections this server doesn't have (its migration wasn't applied): every call on them is a 404. */
    val missingCollections = mutableSetOf<String>()

    private fun stamp(): String {
        if (!sameTimestamp) clockMs += 1
        return PbDate.format(java.time.Instant.ofEpochMilli(clockMs))
    }

    private fun check(collection: String? = null) {
        if (!online) throw IOException("unreachable")
        rejectStatus?.let { throw ApiException(it, "rejected") }
        if (collection in missingCollections) throw ApiException(404, "Missing collection context.")
    }

    override suspend fun update(collection: String, id: String, body: JsonObject, file: FilePart?): JsonObject {
        check(collection); calls += "PATCH $collection/$id"
        val table = tables.getOrPut(collection) { linkedMapOf() }
        val current = table[id] ?: throw ApiException(404, "not found")
        val next = current + body + jsonOf("updated" to stamp()) + fileField(file)
        table[id] = next
        return next
    }

    override suspend fun create(collection: String, body: JsonObject, file: FilePart?): JsonObject {
        check(collection); calls += "POST $collection/${body.str("id")}"
        val table = tables.getOrPut(collection) { linkedMapOf() }
        val t = stamp()
        val rec = body + jsonOf("collectionId" to "col_$collection", "collectionName" to collection, "created" to t, "updated" to t) + fileField(file)
        table[rec.str("id")] = rec
        return rec
    }

    private fun fileField(file: FilePart?) = if (file == null) JsonObject(emptyMap()) else jsonOf("file" to "stored_" + file.fileName)

    /** Understands only the cursor filter the engine sends. */
    override suspend fun list(collection: String, filter: String?, sort: String, perPage: Int): List<JsonObject> {
        check(collection); calls += "LIST $collection"
        val all = tables[collection]?.values?.sortedWith(compareBy({ it.str("updated") }, { it.str("id") })) ?: return emptyList()
        val after = if (filter == null) all else {
            val m = Regex("updated > '([^']*)' \\|\\| \\(updated = '[^']*' && id > '([^']*)'\\)").find(filter)!!
            val (u, i) = m.destructured
            all.filter { it.str("updated") > u || (it.str("updated") == u && it.str("id") > i) }
        }
        return after.take(perPage)
    }

    /** Simulates another device (the Mac) writing straight to the server. */
    fun writeFromOtherDevice(collection: String, id: String, fields: JsonObject) {
        val table = tables.getOrPut(collection) { linkedMapOf() }
        val t = stamp()
        table[id] = (table[id] ?: jsonOf("id" to id, "created" to t)) + fields + jsonOf("updated" to t)
    }
}
