package app.grams.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import app.grams.telegram.UploadSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlin.math.max

fun ByteArray.toHex(): String {
    val chars = CharArray(size * 2)
    forEachIndexed { i, b ->
        val v = b.toInt() and 0xff
        chars[i * 2] = HEX[v ushr 4]
        chars[i * 2 + 1] = HEX[v and 0x0f]
    }
    return String(chars)
}

private val HEX = "0123456789abcdef".toCharArray()

/** Content hashing. The SHA-256 of the original bytes is the identity of a photo everywhere. */
class MediaHasher(private val context: Context) {

    suspend fun sha256(uri: Uri, onProgress: (Long) -> Unit = {}): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val source = MediaAccess.originalUri(context, uri)
        val input = context.contentResolver.openInputStream(source)
            ?: throw FileNotFoundException("Cannot open $uri")
        input.use { stream ->
            val buffer = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                ensureActive()
                val read = stream.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
                total += read
                onProgress(total)
            }
        }
        digest.digest().toHex()
    }
}

/**
 * Streams one byte range of a gallery file. Large videos are uploaded as several ranges so each
 * part stays under the Bot API download limit and can be fetched back later.
 */
class MediaRangeSource(
    private val context: Context,
    private val uri: Uri,
    override val fileName: String,
    override val mimeType: String,
    private val offset: Long,
    override val length: Long,
) : UploadSource {
    override fun open(): InputStream {
        val source = MediaAccess.originalUri(context, uri)
        if (offset == 0L) {
            return context.contentResolver.openInputStream(source) ?: throw FileNotFoundException("Cannot open $uri")
        }
        val pfd = context.contentResolver.openFileDescriptor(source, "r") ?: throw FileNotFoundException("Cannot open $uri")
        val stream = FileInputStream(pfd.fileDescriptor)
        stream.channel.position(offset)
        return object : InputStream() {
            override fun read(): Int = stream.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = stream.read(b, off, len)
            override fun close() {
                stream.close()
                pfd.close()
            }
        }
    }
}

class Thumbnailer(private val context: Context) {

    /**
     * Telegram accepts document thumbnails up to 320×320 px and 200 kB, JPEG only. These become
     * the previews other devices browse without downloading originals.
     */
    suspend fun telegramThumbnail(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        val bitmap = runCatching { context.contentResolver.loadThumbnail(uri, Size(640, 640), null) }.getOrNull()
            ?: return@withContext null
        try {
            val scaled = bitmap.fitWithin(320)
            var quality = 88
            var bytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                bytes = out.toByteArray()
                quality -= 10
            } while (bytes.size > 190_000 && quality > 30)
            if (scaled !== bitmap) scaled.recycle()
            bytes
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun localThumbnail(uri: Uri, sizePx: Int): Bitmap = withContext(Dispatchers.IO) {
        context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
    }

    private fun Bitmap.fitWithin(maxSide: Int): Bitmap {
        val longest = max(width, height)
        if (longest <= maxSide) return this
        val scale = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)
    }
}

/** Writes originals pulled from the cloud into the gallery, under Pictures/Grams. */
class MediaWriter(private val context: Context) {

    data class PendingMedia(val uri: Uri, val id: Long)

    suspend fun create(displayName: String, mimeType: String, takenAt: Long): PendingMedia = withContext(Dispatchers.IO) {
        val isVideo = mimeType.startsWith("video/")
        val collection = if (isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$FOLDER/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            if (takenAt > 0) put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
        }
        val uri = context.contentResolver.insert(collection, values)
            ?: throw FileNotFoundException("MediaStore refused to create $displayName")
        PendingMedia(uri, uri.lastPathSegment?.toLongOrNull() ?: throw FileNotFoundException("Bad uri $uri"))
    }

    fun openOutput(uri: Uri): OutputStream =
        context.contentResolver.openOutputStream(uri, "w") ?: throw FileNotFoundException("Cannot write $uri")

    suspend fun publish(uri: Uri, takenAt: Long) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
            if (takenAt > 0) put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
        }
        context.contentResolver.update(uri, values, null, null)
    }

    suspend fun delete(uri: Uri) = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    companion object {
        const val FOLDER = "Grams"
        val RELATIVE_PATH = "${Environment.DIRECTORY_PICTURES}/$FOLDER/"
    }
}
