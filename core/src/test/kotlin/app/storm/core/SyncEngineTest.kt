package app.storm.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SyncEngineTest {
    private val store = InMemoryStore()
    private val server = FakeServer()
    private val engine = SyncEngine(store, { server }, perPage = 3)

    @Test fun offlineCreateIsPushedLater() = runTest {
        server.online = false
        val id = engine.create(Collections.TASKS, jsonOf("title" to "Buy milk", "completed" to false))
        assertTrue(engine.sync() is SyncOutcome.Offline)
        assertEquals(1, store.ops.size)
        assertFalse(store.getRecord(Collections.TASKS, id)!!.serverKnown)

        server.online = true
        val outcome = engine.sync() as SyncOutcome.Done
        assertEquals(1, outcome.pushed)
        assertEquals(listOf("PATCH tasks/$id", "POST tasks/$id"), server.calls.filter { !it.startsWith("LIST") })
        assertTrue(store.getRecord(Collections.TASKS, id)!!.serverKnown)
        assertEquals("Buy milk", server.tables["tasks"]!![id]!!.str("title"))
        assertTrue(store.ops.isEmpty())
    }

    @Test fun editsSendOnlyChangedFields() = runTest {
        val id = engine.create(Collections.TASKS, jsonOf("title" to "A", "notes" to "keep"))
        engine.sync()
        server.writeFromOtherDevice(Collections.TASKS, id, jsonOf("notes" to "changed on Mac"))
        engine.update(Collections.TASKS, id, jsonOf("completed" to true))
        engine.sync()
        val onServer = server.tables["tasks"]!![id]!!
        assertTrue(onServer.bool("completed"))
        assertEquals("changed on Mac", onServer.str("notes"))
        assertEquals("changed on Mac", store.getRecord(Collections.TASKS, id)!!.json.str("notes"))
    }

    @Test fun pullsOtherDevicesChangesAndSoftDeletes() = runTest {
        server.writeFromOtherDevice(Collections.EVENTS, "ev1aaaaaaaaaaaa", jsonOf("title" to "Lecture"))
        engine.sync()
        assertEquals("Lecture", store.getRecord(Collections.EVENTS, "ev1aaaaaaaaaaaa")!!.json.str("title"))
        server.writeFromOtherDevice(Collections.EVENTS, "ev1aaaaaaaaaaaa", jsonOf("deleted" to Instant.now()))
        engine.sync()
        assertTrue(store.getRecord(Collections.EVENTS, "ev1aaaaaaaaaaaa")!!.json.isDeleted())
    }

    @Test fun cursorDoesNotLoopWhenAPageSharesOneTimestamp() = runTest {
        server.sameTimestamp = true
        repeat(7) { server.writeFromOtherDevice(Collections.TASKS, "t${it}aaaaaaaaaaaaa".take(15), jsonOf("title" to "T$it")) }
        val outcome = engine.sync() as SyncOutcome.Done
        assertEquals(7, outcome.pulled)
        assertEquals(7, store.records.keys.count { it.first == Collections.TASKS })
        assertEquals(0, (engine.sync() as SyncOutcome.Done).pulled)
    }

    @Test fun unsentLocalEditWinsOverPulledCopy() = runTest {
        val id = engine.create(Collections.TASKS, jsonOf("title" to "Mine"))
        engine.sync()
        server.writeFromOtherDevice(Collections.TASKS, id, jsonOf("title" to "Theirs"))
        server.online = false
        engine.update(Collections.TASKS, id, jsonOf("title" to "Mine v2"))
        server.online = true
        engine.sync()
        assertEquals("Mine v2", server.tables["tasks"]!![id]!!.str("title"))
        assertEquals("Mine v2", store.getRecord(Collections.TASKS, id)!!.json.str("title"))
    }

    @Test fun deletingANeverSyncedRecordPurgesIt() = runTest {
        server.online = false
        val id = engine.create(Collections.TASKS, jsonOf("title" to "Oops"))
        engine.delete(Collections.TASKS, id)
        assertNull(store.getRecord(Collections.TASKS, id))
        assertTrue(store.ops.isEmpty())
    }

    @Test fun deletingASyncedRecordSendsATombstone() = runTest {
        val id = engine.create(Collections.TASKS, jsonOf("title" to "Done with it"))
        engine.sync()
        engine.delete(Collections.TASKS, id)
        engine.sync()
        assertTrue(server.tables["tasks"]!![id]!!.isDeleted())
    }

    @Test fun unauthorizedKeepsTheOutbox() = runTest {
        engine.create(Collections.TASKS, jsonOf("title" to "x"))
        server.rejectStatus = 401
        assertEquals(SyncOutcome.Unauthorized, engine.sync())
        assertEquals(1, store.ops.size)
    }

    @Test fun refusedChangeIsDroppedAfterFiveAttempts() = runTest {
        engine.create(Collections.TASKS, jsonOf("title" to "bad"))
        server.rejectStatus = 400
        repeat(4) { engine.sync() }
        assertEquals(4, store.ops.single().attempts)
        val outcome = engine.sync()
        // The pull also fails with 400 here, so the round reports offline; the row is gone either way.
        assertTrue(outcome is SyncOutcome.Offline)
        assertTrue(store.ops.isEmpty())
    }

    @Test fun fileUploadSendsBytes() = runTest {
        val tmp = kotlin.io.path.createTempFile(suffix = ".pdf").toFile().apply { writeText("hello") }
        val id = engine.create(Collections.FILES, jsonOf("name" to "notes.pdf", "folderPath" to "/school"), filePath = tmp.path)
        engine.sync()
        assertEquals("stored_" + tmp.name, store.getRecord(Collections.FILES, id)!!.json.str("file"))
    }

    @Test fun serverWithoutTimetableStillSyncsAndKeepsLessonsQueued() = runTest {
        server.missingCollections += setOf(Collections.SUBJECTS, Collections.LESSONS)
        engine.create(Collections.TASKS, jsonOf("title" to "Read", "completed" to false))
        val subject = engine.create(Collections.SUBJECTS, jsonOf("name" to "Maths"))
        repeat(6) { engine.sync() }
        val outcome = engine.sync() as SyncOutcome.Done
        assertEquals(listOf(Collections.SUBJECTS, Collections.LESSONS), outcome.missing)
        assertTrue(store.hasOutbox(Collections.SUBJECTS, subject)) // not dropped after 5 tries
        assertEquals(0, store.ops.single().attempts)

        server.missingCollections.clear() // migration applied
        val after = engine.sync() as SyncOutcome.Done
        assertTrue(after.missing.isEmpty())
        assertTrue(store.ops.isEmpty())
        assertEquals("Maths", server.tables[Collections.SUBJECTS]!![subject]!!.str("name"))
    }
}
