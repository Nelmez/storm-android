package app.storm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class DrivePlansTest {
    private fun file(id: String, name: String, folder: String, stored: String = "s_$id", takenAt: String? = null) =
        DriveFile(id, name, folder, stored, 10, "c", takenAt = takenAt?.let(Instant::parse))

    @Test fun photoFolderUsesLocalMonth() {
        // 23:30 UTC on 31 Dec is already January in Warsaw.
        assertEquals("/Photos/2027/01", DrivePlans.photoFolder(Instant.parse("2026-12-31T23:30:00Z"), ZoneId.of("Europe/Warsaw")))
    }

    @Test fun pinnedFolderCoversSubfolders() {
        val files = listOf(file("a", "a.pdf", "/school"), file("b", "b.pdf", "/school/maths"), file("c", "c.pdf", "/schoolbus"), file("d", "d.pdf", "/"))
        val wanted = DrivePlans.wantedOffline(files, setOf("d"), setOf("/school"))
        assertEquals(setOf("a", "b", "d"), wanted.keys)
    }

    @Test fun filesNotOnServerYetAreNotDownloaded() {
        val wanted = DrivePlans.wantedOffline(listOf(file("a", "a.pdf", "/", stored = "")), setOf("a"), emptySet())
        assertTrue(wanted.isEmpty())
    }

    @Test fun photosAreNewestFirstAndOnlyMedia() {
        val files = listOf(
            file("old", "1.jpg", "/Photos/2025/01", takenAt = "2025-01-01T10:00:00Z"),
            file("new", "2.mp4", "/Photos/2026/12", takenAt = "2026-12-09T10:00:00Z"),
            file("doc", "x.pdf", "/Photos/2026/12"),
            file("else", "3.jpg", "/school"),
        )
        assertEquals(listOf("new", "old"), DrivePlans.photos(files).map { it.id })
    }

    @Test fun dedupeByHashOrByNameInFolder() {
        assertFalse(DrivePlans.needsUpload("h1", "a.jpg", "/Photos/2026/12", setOf("h1"), emptySet()))
        assertFalse(DrivePlans.needsUpload("h2", "a.jpg", "/Photos/2026/12", emptySet(), setOf("/Photos/2026/12/a.jpg")))
        assertTrue(DrivePlans.needsUpload("h3", "a.jpg", "/Photos/2026/11", setOf("h1"), setOf("/Photos/2026/12/a.jpg")))
    }
}
