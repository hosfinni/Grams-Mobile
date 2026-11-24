package app.grams.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.grams.manifest.ManifestItem
import app.grams.manifest.ManifestPart
import kotlinx.serialization.Serializable

/** Lifecycle of a gallery item on this device. */
object LocalState {
    const val PENDING = "PENDING"
    const val UPLOADING = "UPLOADING"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
    const val DOWNLOADING = "DOWNLOADING"
}

object LocalOrigin {
    /** Found in the gallery by the scanner; candidate for upload. */
    const val DEVICE = "DEVICE"
    /** Written into the gallery by reverse sync; never uploaded back. */
    const val CLOUD = "CLOUD"
}

@Entity(
    tableName = "local_media",
    indices = [Index("state"), Index("sha256"), Index("dateTaken")],
)
data class LocalMediaEntity(
    @PrimaryKey val mediaId: Long,
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val size: Long,
    val dateTaken: Long,
    val dateModified: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val relativePath: String?,
    val state: String,
    val origin: String,
    val sha256: String? = null,
    val cloudId: String? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    /** Cloud entry of a previous version of this file (edited in place); retired after upload. */
    val replacesCloudId: String? = null,
)

@Serializable
data class CloudPart(
    val messageId: Long,
    val fileId: String,
    val uniqueId: String,
    val size: Long,
)

@Entity(
    tableName = "cloud_items",
    indices = [Index("takenAt"), Index("localMediaId")],
)
data class CloudItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    val takenAt: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val device: String?,
    val thumbFileId: String?,
    val thumbUniqueId: String?,
    val parts: List<CloudPart>,
    val addedAt: Long,
    val version: Long,
    val deletedAt: Long?,
    /** Local-only: MediaStore id of the copy on this device, if any. */
    val localMediaId: Long? = null,
    /** Local-only: the user asked for the original on this device. */
    val downloadRequested: Boolean = false,
    /** Local-only: the copy on this device was deleted, so "download all" leaves it alone. */
    val skipAutoDownload: Boolean = false,
) {
    val isVideo: Boolean get() = mime.startsWith("video/")

    fun toManifestItem() = ManifestItem(
        id = id,
        name = name,
        mime = mime,
        size = size,
        takenAt = takenAt,
        width = width,
        height = height,
        durationMs = durationMs,
        device = device,
        thumbFileId = thumbFileId,
        thumbUniqueId = thumbUniqueId,
        parts = parts.map { ManifestPart(it.messageId, it.fileId, it.uniqueId, it.size) },
        addedAt = addedAt,
        version = version,
        deletedAt = deletedAt,
    )

    companion object {
        fun from(
            item: ManifestItem,
            localMediaId: Long?,
            downloadRequested: Boolean,
            skipAutoDownload: Boolean = false,
        ) = CloudItemEntity(
            id = item.id,
            name = item.name,
            mime = item.mime,
            size = item.size,
            takenAt = item.takenAt,
            width = item.width,
            height = item.height,
            durationMs = item.durationMs,
            device = item.device,
            thumbFileId = item.thumbFileId,
            thumbUniqueId = item.thumbUniqueId,
            parts = item.parts.map { CloudPart(it.messageId, it.fileId, it.uniqueId, it.size) },
            addedAt = item.addedAt,
            version = item.version,
            deletedAt = item.deletedAt,
            localMediaId = localMediaId,
            downloadRequested = downloadRequested,
            skipAutoDownload = skipAutoDownload,
        )
    }
}

/** Parts of a split upload that already reached Telegram, so an interrupted upload resumes. */
@Entity(tableName = "upload_parts", primaryKeys = ["sha256", "idx"])
data class UploadPartEntity(
    val sha256: String,
    val idx: Int,
    val count: Int,
    val messageId: Long,
    val fileId: String,
    val uniqueId: String,
    val size: Long,
    val thumbFileId: String?,
    val thumbUniqueId: String?,
)

@Entity(tableName = "sync_log")
data class LogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val level: String,
    val message: String,
)

/** One row of the main gallery: either a cloud item or a local item still on its way up. */
data class GalleryRow(
    val rowKey: String,
    val cloudId: String?,
    val mediaId: Long?,
    val localUri: String?,
    val name: String,
    val mime: String,
    val size: Long,
    val takenAt: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val thumbFileId: String?,
    val thumbUniqueId: String?,
    val status: String,
    val downloadRequested: Boolean,
    /** Keep this phone's cloud copy reachable after local deletion, even with reverse sync off. */
    val wasOnDevice: Boolean = false,
) {
    val isVideo: Boolean get() = mime.startsWith("video/")
    val isInCloud: Boolean get() = cloudId != null
    val isOnDevice: Boolean get() = localUri != null
}

object GalleryStatus {
    const val CLOUD = "CLOUD"
    const val SYNCED = "SYNCED"
}

data class CloudStats(
    val items: Int,
    val videos: Int,
    val bytes: Long,
    val onDevice: Int,
)

data class StateCount(val state: String, val count: Int)

