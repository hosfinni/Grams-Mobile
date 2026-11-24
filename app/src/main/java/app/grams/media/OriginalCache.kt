package app.grams.media

import app.grams.data.db.CloudItemEntity
import app.grams.telegram.TelegramApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Full images for the viewer. Only completed, verified downloads become visible to Coil. */
class OriginalCache(private val dir: File, private val api: TelegramApi) {
    // Serializing cache access also prevents eviction/deletion while a file is being written.
    private val lock = Mutex()

    suspend fun get(item: CloudItemEntity, onProgress: (Float) -> Unit): File = lock.withLock {
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val target = fileFor(item.id)
            if (target.isFile && target.length() == item.size && item.size > 0) {
                target.setLastModified(System.currentTimeMillis())
                onProgress(1f)
                return@withContext target
            }
            val temp = File.createTempFile("original-", ".part", dir)
            try {
                onProgress(0f)
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                DigestOutputStream(temp.outputStream().buffered(), digest).use { out ->
                    for (part in item.parts) {
                        val path = api.getFile(part.fileId).filePath ?: error("This original is unavailable")
                        val before = total
                        var received = 0L
                        api.download(path, out) { bytes ->
                            received = bytes
                            onProgress(((before + bytes).toFloat() / item.size.coerceAtLeast(1)).coerceIn(0f, 1f))
                        }
                        check(received == part.size) { "Incomplete download. Please retry." }
                        total += received
                    }
                }
                check(total == item.size && total > 0) { "Incomplete download. Please retry." }
                if (item.id.matches(Regex("[0-9a-fA-F]{64}"))) {
                    check(digest.digest().toHex().equals(item.id, ignoreCase = true)) { "Download was corrupted. Please retry." }
                }
                check(temp.renameTo(target)) { "Couldn't save the original" }
                // Keep a bounded viewer cache; never evict the image being returned.
                val older = dir.listFiles().orEmpty().filter { it != target }.sortedBy { it.lastModified() }
                var size = older.sumOf { it.length() } + target.length()
                for (file in older) {
                    if (size <= MAX_BYTES) break
                    val bytes = file.length()
                    if (file.delete()) size -= bytes
                }
                target
            } finally {
                temp.delete()
            }
        }
    }

    suspend fun remove(id: String) = lock.withLock {
        withContext(Dispatchers.IO) { fileFor(id).delete(); Unit }
    }

    suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) { dir.deleteRecursively(); Unit }
    }

    private fun fileFor(id: String): File {
        val key = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).toHex()
        return File(dir, key)
    }

    companion object { private const val MAX_BYTES = 128L * 1024 * 1024 }
}
