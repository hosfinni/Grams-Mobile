package app.grams.manifest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestMergeTest {

    private fun item(id: String, version: Long = 1, deletedAt: Long? = null, messageId: Long = 1) = ManifestItem(
        id = id,
        name = "$id.jpg",
        mime = "image/jpeg",
        size = 100,
        takenAt = 10,
        parts = listOf(ManifestPart(messageId, "file-$id", "u-$id", 100)),
        addedAt = version,
        version = version,
        deletedAt = deletedAt,
    )

    @Test
    fun `local additions are pushed to remote`() {
        val result = ManifestMerge.merge(remote = listOf(item("a")), local = listOf(item("a"), item("b")))
        assertTrue(result.remoteChanged)
        assertEquals(setOf("a", "b"), result.items.map { it.id }.toSet())
        assertTrue(result.localUpdates.isEmpty())
    }

    @Test
    fun `remote additions flow to local without rewriting remote`() {
        val result = ManifestMerge.merge(remote = listOf(item("a"), item("c")), local = listOf(item("a")))
        assertFalse(result.remoteChanged)
        assertEquals(listOf("c"), result.localUpdates.map { it.id })
    }

    @Test
    fun `newer version wins in both directions`() {
        val remoteNewer = ManifestMerge.merge(listOf(item("a", version = 5, deletedAt = 5)), listOf(item("a", version = 1)))
        assertFalse(remoteNewer.remoteChanged)
        assertNotNull(remoteNewer.items.single().deletedAt)
        assertEquals(1, remoteNewer.localUpdates.size)

        val localNewer = ManifestMerge.merge(listOf(item("a", version = 1)), listOf(item("a", version = 9, deletedAt = 9)))
        assertTrue(localNewer.remoteChanged)
        assertNotNull(localNewer.items.single().deletedAt)
    }

    @Test
    fun `ties are resolved the same way regardless of argument order`() {
        val x = item("a", version = 3, messageId = 10)
        val y = item("a", version = 3, messageId = 20)
        assertEquals(ManifestMerge.winner(x, y), ManifestMerge.winner(y, x))
        assertEquals(10L, ManifestMerge.winner(x, y).parts.first().messageId)
    }

    @Test
    fun `concurrent writers converge on the union`() {
        val base = listOf(item("shared"))
        val deviceA = base + item("fromA")
        val deviceB = base + item("fromB")
        // B overwrote A's write; A notices its entry is missing and merges again.
        val afterB = ManifestMerge.merge(base, deviceB).items
        val repair = ManifestMerge.merge(afterB, deviceA)
        assertTrue(repair.remoteChanged)
        assertEquals(setOf("shared", "fromA", "fromB"), repair.items.map { it.id }.toSet())
        assertEquals(listOf("fromB"), repair.localUpdates.map { it.id })
    }

    @Test
    fun `codec preserves every entry in a 5000 photo index`() {
        val items = List(5_000) { i ->
            item(i.toString().padStart(64, '0'), messageId = i.toLong()).copy(
                name = "Foto_🌄_$i.jpg",
                thumbFileId = "thumb-file-$i",
                thumbUniqueId = "thumb-$i",
            )
        }
        val manifest = Manifest(rev = 42, items = items)
        assertEquals(manifest, ManifestCodec.decode(ManifestCodec.encode(manifest)))
    }

    @Test
    fun `codec round trips through gzip and keeps short keys`() {
        val manifest = Manifest(rev = 7, updatedAt = 99, updatedBy = "Pixel", items = listOf(item("a"), item("b", deletedAt = 4)))
        val bytes = ManifestCodec.encode(manifest)
        assertEquals(0x1f.toByte(), bytes[0])
        assertEquals(manifest, ManifestCodec.decode(bytes))
        val plain = """{"format":"grams/1","rev":1,"items":[{"id":"z","n":"z.jpg","m":"image/jpeg","s":5,"t":1}]}"""
        assertEquals("z.jpg", ManifestCodec.decode(plain.toByteArray()).items.single().name)
    }
}
