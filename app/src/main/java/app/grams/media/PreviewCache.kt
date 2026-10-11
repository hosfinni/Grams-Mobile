package app.grams.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.grams.telegram.TelegramApi
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Small JPEG previews of cloud items, stored on disk so the gallery works offline.
 * Keyed by Telegram's file_unique_id, which is stable across bots and time.
 */
class PreviewCache(context: Context, private val api: TelegramApi) {

    private val dir = File(context.noBackupFilesDir, "previews").apply { mkdirs() }
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val network = Semaphore(6)

    fun fileFor(uniqueId: String): File = File(dir, "${uniqueId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}.jpg")

    fun isCached(uniqueId: String): Boolean = fileFor(uniqueId).let { it.exists() && it.length() > 0 }

    suspend fun get(fileId: String, uniqueId: String): File {
        val target = fileFor(uniqueId)
        if (target.exists() && target.length() > 0) return target
        val lock = locks.getOrPut(uniqueId) { Mutex() }
        return lock.withLock {
            if (target.exists() && target.length() > 0) return@withLock target
            val bytes = network.withPermit { api.downloadBytes(fileId) }
            withContext(Dispatchers.IO) {
                val tmp = File(dir, "${target.name}.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    error("Could not store preview")
                }
            }
            locks.remove(uniqueId)
            target
        }
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) { dir.listFiles()?.sumOf { it.length() } ?: 0L }

    suspend fun count(): Int = withContext(Dispatchers.IO) { dir.listFiles()?.size ?: 0 }

    suspend fun clear() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { it.delete() }
        Unit
    }
}

/** Coil model for a cloud preview. */
data class CloudThumb(val fileId: String, val uniqueId: String)

/** Coil model for a gallery thumbnail produced by MediaStore (fast, handles videos too). */
data class LocalThumb(val uri: Uri, val mediaId: Long, val sizePx: Int = 384)

class CloudThumbFetcher(private val data: CloudThumb, private val cache: PreviewCache) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val file = cache.get(data.fileId, data.uniqueId)
        return SourceFetchResult(
            source = ImageSource(file = file.toOkioPath(), fileSystem = FileSystem.SYSTEM),
            mimeType = "image/jpeg",
            dataSource = DataSource.DISK,
        )
    }

    class Factory(private val cache: PreviewCache) : Fetcher.Factory<CloudThumb> {
        override fun create(data: CloudThumb, options: Options, imageLoader: ImageLoader): Fetcher =
            CloudThumbFetcher(data, cache)
    }
}

class CloudThumbKeyer : Keyer<CloudThumb> {
    override fun key(data: CloudThumb, options: Options): String = "cloud:${data.uniqueId}"
}

class LocalThumbFetcher(private val data: LocalThumb, private val thumbnailer: Thumbnailer) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bitmap: Bitmap = thumbnailer.localThumbnail(data.uri, data.sizePx)
        return ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory(private val thumbnailer: Thumbnailer) : Fetcher.Factory<LocalThumb> {
        override fun create(data: LocalThumb, options: Options, imageLoader: ImageLoader): Fetcher =
            LocalThumbFetcher(data, thumbnailer)
    }
}

class LocalThumbKeyer : Keyer<LocalThumb> {
    override fun key(data: LocalThumb, options: Options): String = "local:${data.mediaId}:${data.sizePx}"
}
