package app.grams.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "photo_folders", indices = [Index("name", unique = true)])
data class PhotoFolder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val locked: Boolean,
)

/** Independent of cloud_items so a remote catalogue REPLACE cannot reset visibility. */
@Entity(
    tableName = "folder_items",
    foreignKeys = [ForeignKey(
        entity = PhotoFolder::class, parentColumns = ["id"], childColumns = ["folderId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("folderId")],
)
data class FolderItem(@PrimaryKey val rowKey: String, val folderId: Long)

@Dao
interface FolderDao {
    @Query("SELECT * FROM photo_folders ORDER BY name COLLATE NOCASE")
    fun observe(): Flow<List<PhotoFolder>>

    @Query("SELECT EXISTS(SELECT 1 FROM photo_folders WHERE locked = 1)")
    suspend fun hasLockedFolders(): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun create(folder: PhotoFolder): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun assign(items: List<FolderItem>)

    @Query("DELETE FROM folder_items WHERE rowKey IN (:keys)")
    suspend fun unassign(keys: List<String>)

    @Query("SELECT * FROM folder_items WHERE rowKey IN (:keys)")
    suspend fun memberships(keys: List<String>): List<FolderItem>

    // Tombstones and stale content identities do not make an otherwise empty folder
    // undeletable. This action is only available from inside the open folder.
    @Query("""
        DELETE FROM photo_folders WHERE id = :id
        AND NOT EXISTS (
            SELECT 1 FROM cloud_items c JOIN folder_items f ON f.rowKey = 'c' || c.id
            WHERE c.deletedAt IS NULL AND f.folderId = :id
        )
        AND NOT EXISTS (
            SELECT 1 FROM local_media l JOIN folder_items f
              ON f.rowKey = COALESCE('c' || l.sha256, 'c' || l.replacesCloudId, 'l' || l.mediaId)
            WHERE l.state IN ('PENDING','UPLOADING','FAILED') AND f.folderId = :id
        )
    """)
    suspend fun deleteEmpty(id: Long): Int

    // A selection may have finished uploading while the destination picker was open.
    @Query("SELECT mediaId, sha256, replacesCloudId FROM local_media WHERE mediaId IN (:ids)")
    suspend fun identities(ids: List<Long>): List<LocalIdentity>

    @Transaction
    suspend fun move(rows: List<GalleryRow>, from: Long?, to: Long?): Int {
        var moved = 0
        for (batch in rows.chunked(400)) {
            val ids = batch.filterNot { it.isInCloud }.mapNotNull { it.mediaId }
            val locals = if (ids.isEmpty()) emptyMap() else identities(ids).associateBy { it.mediaId }
            val keys = batch.mapNotNull { row ->
                if (row.isInCloud) row.rowKey else locals[row.mediaId]?.key
            }.distinct()
            if (keys.isEmpty()) continue
            val current = memberships(keys).associate { it.rowKey to it.folderId }
            // Never move an item out of a different (possibly locked) folder via a stale selection.
            val allowed = keys.filter { current[it] == from }
            if (allowed.isEmpty()) continue
            if (to == null) unassign(allowed) else assign(allowed.map { FolderItem(it, to) })
            moved += allowed.size
        }
        return moved
    }
}

data class LocalIdentity(val mediaId: Long, val sha256: String?, val replacesCloudId: String?) {
    val key: String get() = (sha256 ?: replacesCloudId)?.let { "c$it" } ?: "l$mediaId"
}
