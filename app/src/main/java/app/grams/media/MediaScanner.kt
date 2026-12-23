package app.grams.media

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MediaRow(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val size: Long,
    val dateTaken: Long,
    val dateModified: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val relativePath: String?,
    val bucketName: String?,
    val isVideo: Boolean,
    val generation: Long,
)

data class MediaFolder(
    val relativePath: String,
    val name: String,
    val count: Int,
    val coverUri: Uri,
    val coverId: Long,
    val latest: Long,
)

/**
 * Reads the gallery through MediaStore. Change detection uses MediaStore generations, which
 * increase monotonically on every insert or edit, so incremental scans are cheap and exact.
 */
class MediaScanner(private val context: Context) {

    private val resolver get() = context.contentResolver
    private val volume = MediaStore.VOLUME_EXTERNAL_PRIMARY
    private val files: Uri = MediaStore.Files.getContentUri(volume)

    fun version(): String = MediaStore.getVersion(context, volume)

    fun generation(): Long = MediaStore.getGeneration(context, volume)

    suspend fun changedSince(generation: Long): List<MediaRow> = withContext(Dispatchers.IO) {
        val selection = "${FileColumns.MEDIA_TYPE} IN (?, ?) AND ${FileColumns.GENERATION_MODIFIED} > ?"
        val args = arrayOf(
            FileColumns.MEDIA_TYPE_IMAGE.toString(),
            FileColumns.MEDIA_TYPE_VIDEO.toString(),
            generation.toString(),
        )
        query(selection, args, "${FileColumns.GENERATION_MODIFIED} ASC")
    }

    suspend fun allIds(): Set<Long>? = withContext(Dispatchers.IO) {
        val ids = HashSet<Long>()
        resolver.query(
            files,
            arrayOf(FileColumns._ID),
            "${FileColumns.MEDIA_TYPE} IN (?, ?)",
            arrayOf(FileColumns.MEDIA_TYPE_IMAGE.toString(), FileColumns.MEDIA_TYPE_VIDEO.toString()),
            null,
        )?.use { c -> while (c.moveToNext()) ids += c.getLong(0) } ?: return@withContext null
        ids
    }

    /** A failed query or limited photo access is not evidence of deletion. */
    suspend fun confirmedMissing(uri: Uri, video: Boolean): Boolean = withContext(Dispatchers.IO) {
        val access = MediaAccess.state(context)
        if (!(if (video) access.videos else access.photos)) return@withContext false
        try {
            resolver.query(uri, arrayOf(FileColumns._ID), null, null, null)?.use { !it.moveToFirst() } == true
        } catch (_: RuntimeException) {
            false
        }
    }

    suspend fun folders(): List<MediaFolder> = withContext(Dispatchers.IO) {
        data class Acc(var count: Int, var name: String, var coverId: Long, var coverUri: Uri, var latest: Long)
        val byPath = LinkedHashMap<String, Acc>()
        resolver.query(
            files,
            arrayOf(
                FileColumns._ID,
                FileColumns.RELATIVE_PATH,
                FileColumns.BUCKET_DISPLAY_NAME,
                FileColumns.MEDIA_TYPE,
                FileColumns.DATE_MODIFIED,
            ),
            "${FileColumns.MEDIA_TYPE} IN (?, ?)",
            arrayOf(FileColumns.MEDIA_TYPE_IMAGE.toString(), FileColumns.MEDIA_TYPE_VIDEO.toString()),
            "${FileColumns.DATE_MODIFIED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val path = c.getString(1) ?: continue
                val name = c.getString(2) ?: path.trimEnd('/').substringAfterLast('/')
                val isVideo = c.getInt(3) == FileColumns.MEDIA_TYPE_VIDEO
                val modified = c.getLong(4) * 1000
                val acc = byPath[path]
                if (acc == null) {
                    byPath[path] = Acc(1, name, id, contentUri(id, isVideo), modified)
                } else {
                    acc.count++
                }
            }
        }
        byPath.map { (path, a) -> MediaFolder(path, a.name, a.count, a.coverUri, a.coverId, a.latest) }
            .sortedWith(compareByDescending<MediaFolder> { it.relativePath.startsWith("DCIM/") }.thenByDescending { it.count })
    }

    fun contentUri(id: Long, isVideo: Boolean): Uri = ContentUris.withAppendedId(
        if (isVideo) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume),
        id,
    )

    private fun query(selection: String, args: Array<String>, sort: String): List<MediaRow> {
        val projection = arrayOf(
            FileColumns._ID,
            FileColumns.DISPLAY_NAME,
            FileColumns.MIME_TYPE,
            FileColumns.SIZE,
            FileColumns.DATE_TAKEN,
            FileColumns.DATE_ADDED,
            FileColumns.DATE_MODIFIED,
            FileColumns.WIDTH,
            FileColumns.HEIGHT,
            FileColumns.DURATION,
            FileColumns.RELATIVE_PATH,
            FileColumns.BUCKET_DISPLAY_NAME,
            FileColumns.MEDIA_TYPE,
            FileColumns.GENERATION_MODIFIED,
            FileColumns.ORIENTATION,
        )
        val queryArgs = Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sort)
            // Items still being written (IS_PENDING = 1) are excluded by default, which is what we want.
        }
        val rows = ArrayList<MediaRow>()
        resolver.query(files, projection, queryArgs, null)?.use { c ->
            while (c.moveToNext()) rows += c.toRow()
        }
        return rows
    }

    private fun Cursor.toRow(): MediaRow {
        val id = getLong(0)
        val isVideo = getInt(12) == FileColumns.MEDIA_TYPE_VIDEO
        val added = getLong(5) * 1000
        val modified = getLong(6) * 1000
        val taken = if (isNull(4)) 0L else getLong(4)
        val orientation = if (isNull(14)) 0 else getInt(14)
        val w = getInt(7)
        val h = getInt(8)
        val rotated = orientation == 90 || orientation == 270
        return MediaRow(
            id = id,
            uri = contentUri(id, isVideo),
            displayName = getString(1) ?: "IMG_$id",
            mimeType = getString(2) ?: if (isVideo) "video/mp4" else "image/jpeg",
            size = getLong(3),
            dateTaken = when {
                taken > 0 -> taken
                added > 0 -> added
                else -> modified
            },
            dateModified = modified,
            width = if (rotated) h else w,
            height = if (rotated) w else h,
            durationMs = if (isNull(9)) 0L else getLong(9),
            relativePath = getString(10),
            bucketName = getString(11),
            isVideo = isVideo,
            generation = getLong(13),
        )
    }
}
