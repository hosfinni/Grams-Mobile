package app.grams.manifest

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The library index. It lives in the group as a pinned, gzipped JSON document and is the only
 * way devices can discover each other's uploads: bots cannot read chat history, but they can
 * always read the pinned message of a chat.
 *
 * Keys are kept short because the index has one entry per photo.
 */
@Serializable
data class Manifest(
    val format: String = FORMAT,
    val rev: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("updated_by") val updatedBy: String? = null,
    val items: List<ManifestItem> = emptyList(),
) {
    companion object {
        const val FORMAT = "grams/1"
        const val FILE_NAME = "grams-library.json.gz"
        const val MIME = "application/gzip"
    }
}

@Serializable
data class ManifestItem(
    /** SHA-256 of the original bytes, lowercase hex. Content addressing makes dedup free. */
    val id: String,
    /** Original file name. */
    @SerialName("n") val name: String,
    @SerialName("m") val mime: String,
    @SerialName("s") val size: Long,
    /** Capture time, epoch millis. */
    @SerialName("t") val takenAt: Long,
    @SerialName("w") val width: Int = 0,
    @SerialName("h") val height: Int = 0,
    /** Video duration in millis, 0 for photos. */
    @SerialName("d") val durationMs: Long = 0,
    /** Device that uploaded it. */
    @SerialName("dev") val device: String? = null,
    @SerialName("th") val thumbFileId: String? = null,
    @SerialName("thu") val thumbUniqueId: String? = null,
    /** One entry per Telegram message. Files above the download limit are split in order. */
    @SerialName("p") val parts: List<ManifestPart> = emptyList(),
    @SerialName("a") val addedAt: Long = 0,
    /** Last-writer-wins version stamp, epoch millis. */
    @SerialName("v") val version: Long = 0,
    /** Tombstone: set when removed from the cloud. */
    @SerialName("x") val deletedAt: Long? = null,
) {
    val isDeleted: Boolean get() = deletedAt != null
    val isVideo: Boolean get() = mime.startsWith("video/")
}

@Serializable
data class ManifestPart(
    @SerialName("m") val messageId: Long,
    @SerialName("f") val fileId: String,
    @SerialName("u") val uniqueId: String,
    @SerialName("s") val size: Long,
)

@OptIn(ExperimentalSerializationApi::class)
object ManifestCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    fun encode(manifest: Manifest): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { json.encodeToStream(Manifest.serializer(), manifest, it) }
        return out.toByteArray()
    }

    fun decode(bytes: ByteArray): Manifest {
        val isGzip = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
        val input = if (isGzip) GZIPInputStream(bytes.inputStream()) else bytes.inputStream()
        val manifest = input.use { json.decodeFromStream(Manifest.serializer(), it) }
        require(manifest.format.startsWith("grams/")) { "Not a Grams library index" }
        return manifest
    }
}

object ManifestMerge {

    /**
     * Picks the surviving copy of one entry. Higher version wins; ties prefer the tombstone,
     * then the earliest upload so every device converges on the same answer.
     */
    fun winner(a: ManifestItem, b: ManifestItem): ManifestItem {
        if (a == b) return a
        if (a.version != b.version) return if (a.version > b.version) a else b
        if (a.isDeleted != b.isDeleted) return if (a.isDeleted) a else b
        val am = a.parts.firstOrNull()?.messageId ?: Long.MAX_VALUE
        val bm = b.parts.firstOrNull()?.messageId ?: Long.MAX_VALUE
        if (am != bm) return if (am < bm) a else b
        return if (a.hashCode() <= b.hashCode()) a else b
    }

    data class Result(
        val items: List<ManifestItem>,
        /** True when [items] differs from the remote list, so the index must be rewritten. */
        val remoteChanged: Boolean,
        /** Entries where the remote copy beats (or is missing from) the local copy. */
        val localUpdates: List<ManifestItem>,
    )

    fun merge(remote: Collection<ManifestItem>, local: Collection<ManifestItem>): Result {
        val merged = LinkedHashMap<String, ManifestItem>(remote.size + local.size)
        var remoteChanged = false
        for (r in remote) {
            val existing = merged[r.id]
            if (existing == null) {
                merged[r.id] = r
            } else {
                // Duplicate ids inside one index (shouldn't happen) are collapsed and rewritten.
                merged[r.id] = winner(existing, r)
                remoteChanged = true
            }
        }
        val localById = HashMap<String, ManifestItem>(local.size)
        for (l in local) {
            localById[l.id] = l
            val r = merged[l.id]
            if (r == null) {
                merged[l.id] = l
                remoteChanged = true
            } else {
                val w = winner(r, l)
                if (w != r) {
                    merged[l.id] = w
                    remoteChanged = true
                }
            }
        }
        val localUpdates = merged.values.filter { m ->
            val l = localById[m.id]
            l == null || (l != m && winner(l, m) == m)
        }
        return Result(merged.values.toList(), remoteChanged, localUpdates)
    }
}
