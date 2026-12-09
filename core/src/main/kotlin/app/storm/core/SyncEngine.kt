package app.storm.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.time.Instant

/** How a sync round ended. */
sealed interface SyncOutcome {
    /**
     * Pushed and pulled everything. [dropped] lists changes the server refused 5 times and that were discarded.
     * [missing] lists optional collections the server doesn't have yet (its migration wasn't applied).
     */
    data class Done(val pushed: Int, val pulled: Int, val dropped: List<String>, val missing: List<String> = emptyList()) : SyncOutcome
    /** The server could not be reached (Mac asleep, no Tailscale). Local data and outbox are kept. */
    data class Offline(val reason: String) : SyncOutcome
    /** The token was refused. The app should drop it and ask to sign in; local data and outbox are kept. */
    data object Unauthorized : SyncOutcome
    data object SignedOut : SyncOutcome
}

/**
 * Local-first sync, following storm-spec/SYNC-SPEC.md (shared with the Mac app).
 * The UI writes through [create], [update] and [delete]; they only touch the local store.
 * [sync] pushes the outbox in order, then pulls each collection from its (updated, id) cursor.
 */
class SyncEngine(
    private val store: LocalStore,
    private val api: () -> PocketBaseApi?,
    private val now: () -> Instant = Instant::now,
    private val perPage: Int = 500,
) {
    private val roundLock = Mutex()

    // ---------- Local edits ----------

    /** Creates a record locally. Returns its new id. For drive files pass the bytes' [filePath]. */
    suspend fun create(collection: String, fields: JsonObject, filePath: String? = null, id: String = StormId.make()): String {
        store.transaction {
            val stamp = JsonPrimitive(PbDate.format(now()))
            val json = fields + jsonOf("id" to id, "collectionName" to collection) +
                JsonObject(mapOf("created" to stamp, "updated" to stamp))
            store.putRecord(StoredRecord(collection, id, json, serverKnown = false))
            store.appendOutbox(OutboxOp(collection = collection, recordId = id, payload = fields, filePath = filePath))
        }
        return id
    }

    /** Merges [changes] into the local record and queues only those fields for the server. */
    suspend fun update(collection: String, id: String, changes: JsonObject) {
        store.transaction {
            val current = store.getRecord(collection, id) ?: return@transaction
            store.putRecord(current.copy(json = current.json + changes))
            store.appendOutbox(OutboxOp(collection = collection, recordId = id, payload = changes))
        }
    }

    /** Soft delete. A record the server never saw is simply removed with its queued changes. */
    suspend fun delete(collection: String, id: String) {
        store.transaction {
            val current = store.getRecord(collection, id) ?: return@transaction
            if (!current.serverKnown) {
                store.removeRecord(collection, id)
                store.removeOutboxFor(collection, id)
            } else {
                update(collection, id, jsonOf("deleted" to now()))
            }
        }
    }

    /** "Download everything again": forget the cursors so the next pull fetches every record. */
    suspend fun resetCursors() {
        for (c in Collections.SYNCED) {
            store.setMeta(cursorKey(c, "updated"), null)
            store.setMeta(cursorKey(c, "id"), null)
        }
    }

    // ---------- Sync round ----------

    /** One push-then-pull round. Concurrent calls wait for the running round and then run their own. */
    suspend fun sync(): SyncOutcome = roundLock.withLock {
        val api = api() ?: return SyncOutcome.SignedOut
        val dropped = mutableListOf<String>()
        var pushed = 0
        var pulled = 0
        val missing = mutableListOf<String>()
        try {
            pushed = push(api, dropped)
            for (c in Collections.SYNCED) {
                try {
                    pulled += pull(api, c)
                } catch (e: ApiException) {
                    // Collection not on the server yet (migration not applied): skip it, keep everything else working.
                    if (c in Collections.OPTIONAL && (e.status == 404 || e.status == 400)) missing += c else throw e
                }
            }
        } catch (e: UnauthorizedError) {
            return SyncOutcome.Unauthorized
        } catch (e: IOException) {
            return SyncOutcome.Offline(e.message ?: e.javaClass.simpleName)
        } catch (e: ApiException) {
            // 5xx or a refused pull: treat like being offline; everything is retried next round.
            return SyncOutcome.Offline(e.message ?: "Server error")
        }
        SyncOutcome.Done(pushed, pulled, dropped, missing)
    }

    private class UnauthorizedError : Exception()

    private suspend fun push(api: PocketBaseApi, dropped: MutableList<String>): Int {
        var sent = 0
        for (op in store.outbox()) {
            // The row may have been purged by a local delete since we listed the outbox.
            if (!store.outboxExists(op.seq)) continue
            val file = op.filePath?.let { path ->
                val f = java.io.File(path)
                FilePart(f, f.name, guessMime(f.name))
            }
            val reply = try {
                try {
                    api.update(op.collection, op.recordId, op.payload, file)
                } catch (e: ApiException) {
                    if (e.status != 404) throw e
                    api.create(op.collection, op.payload + jsonOf("id" to op.recordId), file)
                }
            } catch (e: ApiException) {
                when {
                    e.status == 401 || e.status == 403 -> throw UnauthorizedError()
                    // The server doesn't have this collection yet: keep the change queued until it's migrated.
                    e.status == 404 && op.collection in Collections.OPTIONAL -> continue
                    e.status in 400..499 -> {
                        val attempts = op.attempts + 1
                        if (attempts >= MAX_ATTEMPTS) {
                            store.removeOutbox(op.seq)
                            dropped += "${op.collection}/${op.recordId}: ${e.message}"
                        } else {
                            store.markAttempt(op.seq, attempts, e.message)
                        }
                        continue
                    }
                    else -> throw e
                }
            }
            store.transaction {
                if (!store.outboxExists(op.seq)) return@transaction // deleted locally while in flight
                store.removeOutbox(op.seq)
                if (!store.hasOutbox(op.collection, op.recordId)) {
                    store.putRecord(StoredRecord(op.collection, op.recordId, reply, serverKnown = true))
                } else {
                    // Later edits are still queued: keep local JSON, but remember the server has the record.
                    store.getRecord(op.collection, op.recordId)?.let { store.putRecord(it.copy(serverKnown = true)) }
                }
            }
            sent++
        }
        return sent
    }

    private suspend fun pull(api: PocketBaseApi, collection: String): Int {
        var count = 0
        while (true) {
            val u = store.getMeta(cursorKey(collection, "updated"))
            val i = store.getMeta(cursorKey(collection, "id")) ?: ""
            val filter = u?.let { "(updated > '$it' || (updated = '$it' && id > '$i'))" }
            val page = try {
                api.list(collection, filter, "updated,id", perPage)
            } catch (e: ApiException) {
                if (e.status == 401 || e.status == 403) throw UnauthorizedError()
                throw e
            }
            if (page.isEmpty()) break
            store.transaction {
                for (item in page) {
                    val id = item.str("id")
                    if (store.hasOutbox(collection, id)) continue // our unsent edit wins locally
                    store.putRecord(StoredRecord(collection, id, item, serverKnown = true))
                }
                val last = page.last()
                store.setMeta(cursorKey(collection, "updated"), last.str("updated"))
                store.setMeta(cursorKey(collection, "id"), last.str("id"))
            }
            count += page.size
            if (page.size < perPage) break
        }
        return count
    }

    companion object {
        const val MAX_ATTEMPTS = 5
        fun cursorKey(collection: String, part: String) = "cursor.$collection.$part"

        fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "txt", "md" -> "text/plain"
            "csv" -> "text/csv"
            "zip" -> "application/zip"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> "application/octet-stream"
        }
    }
}
