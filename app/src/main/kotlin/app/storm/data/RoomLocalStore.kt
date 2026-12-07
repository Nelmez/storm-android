package app.storm.data

import androidx.room.withTransaction
import app.storm.core.LocalStore
import app.storm.core.OutboxOp
import app.storm.core.StoredRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Room-backed [LocalStore]; same behaviour as core's InMemoryStore. */
class RoomLocalStore(private val db: StormDatabase) : LocalStore {
    private val dao = db.dao()

    override suspend fun <T> transaction(block: suspend () -> T): T = db.withTransaction { block() }

    override suspend fun getRecord(collection: String, id: String): StoredRecord? =
        dao.record(collection, id)?.toStored()

    override suspend fun putRecord(record: StoredRecord) =
        dao.putRecord(RecordEntity(record.collection, record.id, record.json.toString(), record.serverKnown))

    override suspend fun removeRecord(collection: String, id: String) = dao.removeRecord(collection, id)

    override suspend fun appendOutbox(op: OutboxOp): Long = dao.insertOutbox(
        OutboxEntity(
            collection = op.collection, recordId = op.recordId, payload = op.payload.toString(),
            filePath = op.filePath, attempts = op.attempts, lastError = op.lastError,
        )
    )

    override suspend fun outbox(): List<OutboxOp> = dao.outbox().map { it.toOp() }
    override suspend fun outboxExists(seq: Long) = dao.outboxExists(seq)
    override suspend fun hasOutbox(collection: String, id: String) = dao.hasOutbox(collection, id)
    override suspend fun removeOutbox(seq: Long) = dao.removeOutbox(seq)
    override suspend fun removeOutboxFor(collection: String, id: String) = dao.removeOutboxFor(collection, id)
    override suspend fun markAttempt(seq: Long, attempts: Int, error: String?) = dao.markAttempt(seq, attempts, error)

    override suspend fun getMeta(key: String): String? = dao.meta(key)
    override suspend fun setMeta(key: String, value: String?) {
        if (value == null) dao.removeMeta(key) else dao.putMeta(MetaEntity(key, value))
    }

    companion object {
        fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
    }
}

fun RecordEntity.toStored() = StoredRecord(collection, id, RoomLocalStore.parse(json), serverKnown)

fun OutboxEntity.toOp() = OutboxOp(seq, collection, recordId, RoomLocalStore.parse(payload), filePath, attempts, lastError)
