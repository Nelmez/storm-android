package app.storm.core

import kotlinx.serialization.json.JsonObject

/** One row of the `records` table: the JSON exactly as PocketBase returns it (plus local edits). */
data class StoredRecord(
    val collection: String,
    val id: String,
    val json: JsonObject,
    /** True once the server has acknowledged this record at least once. */
    val serverKnown: Boolean,
)

/** One unsent change. [payload] holds only the changed fields. [filePath] is set for drive uploads. */
data class OutboxOp(
    val seq: Long = 0,
    val collection: String,
    val recordId: String,
    val payload: JsonObject,
    val filePath: String? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
)

/**
 * The device's own database (SYNC-SPEC.md "Local store"). Android implements it with Room;
 * tests use [InMemoryStore]. All methods are called from coroutines.
 */
interface LocalStore {
    /** Runs [block] atomically. Implementations must allow nested calls. */
    suspend fun <T> transaction(block: suspend () -> T): T

    suspend fun getRecord(collection: String, id: String): StoredRecord?
    suspend fun putRecord(record: StoredRecord)
    suspend fun removeRecord(collection: String, id: String)

    suspend fun appendOutbox(op: OutboxOp): Long
    /** All unsent changes in `seq` order. */
    suspend fun outbox(): List<OutboxOp>
    suspend fun outboxExists(seq: Long): Boolean
    suspend fun hasOutbox(collection: String, id: String): Boolean
    suspend fun removeOutbox(seq: Long)
    suspend fun removeOutboxFor(collection: String, id: String)
    suspend fun markAttempt(seq: Long, attempts: Int, error: String?)

    suspend fun getMeta(key: String): String?
    suspend fun setMeta(key: String, value: String?)
}

/** Reference implementation, used by tests and as a readable spec for the Room version. */
class InMemoryStore : LocalStore {
    val records = linkedMapOf<Pair<String, String>, StoredRecord>()
    val ops = mutableListOf<OutboxOp>()
    val meta = mutableMapOf<String, String>()
    private var nextSeq = 1L

    // Tests drive the store from one coroutine at a time, so no locking is needed here.
    override suspend fun <T> transaction(block: suspend () -> T): T = block()

    override suspend fun getRecord(collection: String, id: String) = records[collection to id]
    override suspend fun putRecord(record: StoredRecord) { records[record.collection to record.id] = record }
    override suspend fun removeRecord(collection: String, id: String) { records.remove(collection to id) }

    override suspend fun appendOutbox(op: OutboxOp): Long {
        val seq = nextSeq++
        ops += op.copy(seq = seq)
        return seq
    }
    override suspend fun outbox() = ops.sortedBy { it.seq }
    override suspend fun outboxExists(seq: Long) = ops.any { it.seq == seq }
    override suspend fun hasOutbox(collection: String, id: String) = ops.any { it.collection == collection && it.recordId == id }
    override suspend fun removeOutbox(seq: Long) { ops.removeAll { it.seq == seq } }
    override suspend fun removeOutboxFor(collection: String, id: String) { ops.removeAll { it.collection == collection && it.recordId == id } }
    override suspend fun markAttempt(seq: Long, attempts: Int, error: String?) {
        val i = ops.indexOfFirst { it.seq == seq }
        if (i >= 0) ops[i] = ops[i].copy(attempts = attempts, lastError = error)
    }

    override suspend fun getMeta(key: String) = meta[key]
    override suspend fun setMeta(key: String, value: String?) { if (value == null) meta.remove(key) else meta[key] = value }
}
