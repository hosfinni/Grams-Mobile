package app.grams.media

import app.grams.data.db.CloudItemEntity
import app.grams.data.db.CloudPart
import app.grams.telegram.TelegramApi
import app.grams.telegram.TelegramEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class OriginalCacheTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var cache: OriginalCache
    private lateinit var directory: File

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        directory = temporary.newFolder()
        val api = TelegramApi(OkHttpClient()) { TelegramEndpoint(server.url("/").toString(), "123:abc") }
        cache = OriginalCache(directory, api)
    }

    @After fun tearDown() { server.shutdown() }

    private fun item(bytes: String, parts: List<CloudPart> = listOf(CloudPart(1, "F", "U", bytes.length.toLong()))) = CloudItemEntity(
        id = MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()).toHex(),
        name = "photo.jpg", mime = "image/jpeg", size = bytes.length.toLong(), takenAt = 1,
        width = 1, height = 1, durationMs = 0, device = null, thumbFileId = null, thumbUniqueId = null,
        parts = parts, addedAt = 1, version = 1, deletedAt = null,
    )

    private fun enqueue(bytes: String) {
        server.enqueue(MockResponse().setBody("""{"ok":true,"result":{"file_id":"F","file_unique_id":"U","file_path":"photos/original"}}"""))
        server.enqueue(MockResponse().setBody(bytes))
    }

    @Test fun `assembles parts reports progress and reuses verified original without a thumbnail`() = runTest {
        val photo = item("abcdef", listOf(CloudPart(1, "A", "A", 3), CloudPart(2, "B", "B", 3)))
        enqueue("abc")
        enqueue("def")
        val progress = mutableListOf<Float>()
        val result = cache.get(photo) { progress += it }
        assertEquals("abcdef", result.readText())
        assertEquals(0f, progress.first(), 0.0001f)
        assertEquals(1f, progress.last(), 0.0001f)
        assertTrue(progress.zipWithNext().all { (a, b) -> a <= b })
        assertEquals(result, cache.get(photo) {})
        assertEquals(4, server.requestCount)
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test fun `checksum mismatch never exposes a partial original and can be retried`() = runTest {
        val photo = item("abc")
        enqueue("xyz")
        try {
            cache.get(photo) {}
            fail("Corrupt file was accepted")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("corrupted"))
        }
        assertTrue(directory.listFiles()!!.isEmpty())
        enqueue("abc")
        assertEquals("abc", cache.get(photo) {}.readText())
    }

    @Test fun `truncated parts are rejected even for legacy ids without a checksum`() = runTest {
        enqueue("ab")
        try {
            cache.get(item("abc").copy(id = "legacy")) {}
            fail("Short file was accepted")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("Incomplete"))
        }
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun `leaving the page cancels the download and removes the temporary file`() = runTest {
        enqueue("abc")
        try {
            cache.get(item("abc")) { if (it > 0f) throw CancellationException("Page left") }
            fail("Cancellation was swallowed")
        } catch (expected: CancellationException) { }
        assertTrue(directory.listFiles()!!.isEmpty())
    }

    @Test fun `deleting a viewed photo evicts its original`() = runTest {
        val photo = item("abc")
        enqueue("abc")
        val file = cache.get(photo) {}
        cache.remove(photo.id)
        assertFalse(file.exists())
    }
}
