package app.grams.ui.gallery

import app.grams.data.db.FolderDao
import app.grams.data.db.FolderItem
import app.grams.data.db.GalleryRow
import app.grams.data.db.GalleryStatus
import app.grams.data.db.LocalIdentity
import app.grams.data.db.PhotoFolder
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class GalleryTest {
    private val synced = GalleryRow(
        rowKey = "cabc", cloudId = "abc", mediaId = 17, localUri = "content://media/17",
        name = "photo.jpg", mime = "image/jpeg", size = 10, takenAt = 1, durationMs = 0,
        width = 1, height = 1, thumbFileId = "thumb", thumbUniqueId = "unique",
        status = GalleryStatus.SYNCED, downloadRequested = false, wasOnDevice = true,
    )

    @Test fun `stale URI fallback retains the viewer key and Telegram preview`() {
        val row = synced.asCloudOnly()
        assertFalse(row.isOnDevice)
        assertNull(row.mediaId)
        assertEquals(GalleryStatus.CLOUD, row.status)
        assertEquals(synced.rowKey, row.rowKey)
        assertEquals(synced.cloudId, row.cloudId)
        assertEquals(synced.thumbFileId, row.thumbFileId)
        assertEquals(synced.thumbUniqueId, row.thumbUniqueId)
    }

    @Test fun `pending selection follows completed upload and cannot pull another folders photo into Library`() = runTest {
        val dao = TestFolders()
        val pending = synced.copy(rowKey = "l17", cloudId = null, status = "PENDING")
        assertEquals(1, dao.move(listOf(pending, synced), null, 1L))
        assertEquals(mapOf("cabc" to 1L), dao.assignments)
        assertEquals(0, dao.move(listOf(synced), null, 2L))
        assertEquals(0, dao.move(listOf(synced), 2L, null))
        assertEquals(1, dao.move(listOf(synced.asCloudOnly()), 1L, null))
        assertEquals(0, dao.assignments.size)
    }

    @Test fun `pending items use local identity and edits inherit the prior identity until hashed`() {
        assertEquals("l17", LocalIdentity(17, null, null).key)
        assertEquals("cold", LocalIdentity(17, null, "old").key)
        assertEquals("cnew", LocalIdentity(17, "new", "old").key)
    }

    @Test fun `moving more than one SQLite batch keeps each item in just one destination`() = runTest {
        val dao = TestFolders()
        val rows = (1..1200).map { synced.copy(rowKey = "c$it", cloudId = it.toString()) }
        assertEquals(1200, dao.move(rows, null, 1L))
        assertEquals(1200, dao.move(rows, 1L, 2L))
        assertEquals(1200, dao.assignments.size)
        assertEquals(setOf(2L), dao.assignments.values.toSet())
    }

    private class TestFolders : FolderDao {
        val assignments = mutableMapOf<String, Long>()
        override fun observe() = flowOf(emptyList<PhotoFolder>())
        override suspend fun hasLockedFolders() = true
        override suspend fun create(folder: PhotoFolder): Long = error("unused")
        override suspend fun deleteEmpty(id: Long): Int = error("unused")
        override suspend fun identities(ids: List<Long>) = ids.map { LocalIdentity(it, "abc", null) }
        override suspend fun memberships(keys: List<String>): List<FolderItem> {
            check(keys.size <= 400)
            return keys.mapNotNull { key -> assignments[key]?.let { FolderItem(key, it) } }
        }
        override suspend fun assign(items: List<FolderItem>) {
            items.forEach { assignments[it.rowKey] = it.folderId }
        }
        override suspend fun unassign(keys: List<String>) {
            keys.forEach { assignments.remove(it) }
        }
    }
}
