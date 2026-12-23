package app.grams.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalMediaDao {
    @Query("SELECT * FROM local_media WHERE mediaId = :id")
    suspend fun get(id: Long): LocalMediaEntity?

    @Query("SELECT * FROM local_media WHERE mediaId IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<LocalMediaEntity>

    @Query("SELECT * FROM local_media WHERE sha256 IN (:shas)")
    suspend fun findBySha(shas: List<String>): List<LocalMediaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LocalMediaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocalMediaEntity)

    @Query(
        """
        SELECT * FROM local_media
        WHERE origin = 'DEVICE'
          AND (state IN ('PENDING', 'UPLOADING') OR (state = 'FAILED' AND attempts < :maxAttempts AND updatedAt < :retryBefore))
          AND mediaId NOT IN (:skip)
        ORDER BY dateTaken DESC
        LIMIT 1
        """,
    )
    suspend fun nextUpload(maxAttempts: Int, retryBefore: Long, skip: List<Long>): LocalMediaEntity?

    @Query("UPDATE local_media SET state = :state, error = :error, updatedAt = :now WHERE mediaId = :id")
    suspend fun setState(id: Long, state: String, error: String? = null, now: Long = System.currentTimeMillis())

    @Query("UPDATE local_media SET state = 'FAILED', error = :error, attempts = attempts + 1, updatedAt = :now WHERE mediaId = :id")
    suspend fun markFailed(id: Long, error: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE local_media SET sha256 = :sha WHERE mediaId = :id")
    suspend fun writeSha(id: Long, sha: String)

    // Transfer pending or edited items to their stable content identity in the same
    // transaction. An existing assignment wins when duplicate files converge.
    @Query("""
        INSERT OR IGNORE INTO folder_items (rowKey, folderId)
        SELECT 'c' || :sha, f.folderId FROM local_media l
        JOIN folder_items f ON f.rowKey = COALESCE('c' || l.replacesCloudId, 'l' || l.mediaId)
        WHERE l.mediaId = :id
    """)
    suspend fun inheritFolder(id: Long, sha: String)

    @Query("DELETE FROM folder_items WHERE rowKey IN (SELECT 'l' || mediaId FROM local_media WHERE mediaId IN (:ids))")
    suspend fun forgetPendingFolders(ids: List<Long>)

    @Transaction
    suspend fun setSha(id: Long, sha: String) {
        inheritFolder(id, sha)
        forgetPendingFolders(listOf(id))
        writeSha(id, sha)
    }

    @Query(
        "UPDATE local_media SET state = 'SYNCED', sha256 = :sha, cloudId = :cloudId, error = NULL, updatedAt = :now WHERE mediaId = :id",
    )
    suspend fun markSynced(id: Long, sha: String, cloudId: String, now: Long = System.currentTimeMillis())

    @Query("SELECT mediaId FROM local_media")
    suspend fun allIds(): List<Long>

    @Query("SELECT * FROM local_media WHERE origin = 'DEVICE' AND state IN ('PENDING', 'FAILED')")
    suspend fun queued(): List<LocalMediaEntity>

    @Query("SELECT * FROM local_media WHERE state = 'DOWNLOADING'")
    suspend fun interruptedDownloads(): List<LocalMediaEntity>

    // Keep the folder on a pending file if a filter change removes it from the
    // upload queue, or an edit invalidates a hash before its upload completes.
    @Query("""
        INSERT OR REPLACE INTO folder_items(rowKey, folderId)
        SELECT 'l' || l.mediaId, f.folderId FROM local_media l JOIN folder_items f
          ON f.rowKey = COALESCE('c' || l.sha256, 'c' || l.replacesCloudId)
        WHERE l.mediaId IN (:ids) AND l.state != 'SYNCED'
    """)
    suspend fun preservePendingFolders(ids: List<Long>)

    @Transaction
    suspend fun dropFromQueue(ids: List<Long>) {
        preservePendingFolders(ids)
        deleteRows(ids)
    }

    @Query("DELETE FROM local_media WHERE mediaId IN (:ids)")
    suspend fun deleteRows(ids: List<Long>)

    @Transaction
    suspend fun deleteIds(ids: List<Long>) {
        forgetPendingFolders(ids)
        deleteRows(ids)
    }

    @Query("UPDATE local_media SET state = 'PENDING', attempts = 0, error = NULL WHERE state = 'FAILED'")
    suspend fun retryFailed()

    @Query("SELECT state, COUNT(*) AS count FROM local_media WHERE origin = 'DEVICE' GROUP BY state")
    fun observeCounts(): Flow<List<StateCount>>

    @Query("SELECT COUNT(*) FROM local_media WHERE origin = 'DEVICE' AND state IN ('PENDING', 'UPLOADING')")
    suspend fun pendingCount(): Int

    @Query("DELETE FROM local_media")
    suspend fun clear()
}

data class ThumbRef(val fileId: String, val uniqueId: String)

@Dao
interface CloudDao {
    @Query("SELECT * FROM cloud_items WHERE id = :id")
    suspend fun get(id: String): CloudItemEntity?

    @Query("SELECT * FROM cloud_items WHERE id = :id")
    fun observe(id: String): Flow<CloudItemEntity?>

    @Query("SELECT * FROM cloud_items WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<CloudItemEntity>

    @Query("SELECT * FROM cloud_items")
    suspend fun all(): List<CloudItemEntity>

    @Query("SELECT COUNT(*) FROM cloud_items")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CloudItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CloudItemEntity>)

    @Query(
        """
        SELECT 'c' || c.id AS rowKey, c.id AS cloudId, l.mediaId AS mediaId, l.uri AS localUri,
            c.name AS name, c.mime AS mime, c.size AS size, c.takenAt AS takenAt, c.durationMs AS durationMs,
            c.width AS width, c.height AS height, c.thumbFileId AS thumbFileId, c.thumbUniqueId AS thumbUniqueId,
            CASE WHEN l.uri IS NULL THEN 'CLOUD' ELSE 'SYNCED' END AS status,
            c.downloadRequested AS downloadRequested,
            (c.localMediaId IS NOT NULL OR c.skipAutoDownload) AS wasOnDevice
        FROM cloud_items c LEFT JOIN local_media l ON l.mediaId = c.localMediaId
          AND l.state = 'SYNCED' AND l.cloudId = c.id
        LEFT JOIN folder_items f ON f.rowKey = 'c' || c.id
        WHERE c.deletedAt IS NULL AND f.folderId IS :folderId
        UNION ALL
        SELECT 'l' || l.mediaId AS rowKey, NULL AS cloudId, l.mediaId AS mediaId, l.uri AS localUri,
            l.displayName AS name, l.mimeType AS mime, l.size AS size, l.dateTaken AS takenAt, l.durationMs AS durationMs,
            l.width AS width, l.height AS height, NULL AS thumbFileId, NULL AS thumbUniqueId,
            l.state AS status, 0 AS downloadRequested, 1 AS wasOnDevice
        FROM local_media l
        LEFT JOIN folder_items f ON f.rowKey = COALESCE('c' || l.sha256, 'c' || l.replacesCloudId, 'l' || l.mediaId)
        WHERE l.origin = 'DEVICE' AND l.state IN ('PENDING', 'UPLOADING', 'FAILED')
          AND f.folderId IS :folderId
        ORDER BY takenAt DESC
        """,
    )
    fun observeGallery(folderId: Long?): Flow<List<GalleryRow>>

    @Query(
        """
        SELECT COUNT(*) AS items,
            COALESCE(SUM(CASE WHEN mime LIKE 'video/%' THEN 1 ELSE 0 END), 0) AS videos,
            COALESCE(SUM(size), 0) AS bytes,
            COALESCE(SUM(CASE WHEN localMediaId IS NOT NULL THEN 1 ELSE 0 END), 0) AS onDevice
        FROM cloud_items WHERE deletedAt IS NULL
        """,
    )
    fun observeStats(): Flow<CloudStats>

    @Query("UPDATE cloud_items SET localMediaId = :mediaId, downloadRequested = 0 WHERE id = :id")
    suspend fun setLocal(id: String, mediaId: Long?)

    @Query("UPDATE cloud_items SET localMediaId = NULL, skipAutoDownload = 1, downloadRequested = 0 WHERE localMediaId IN (:mediaIds)")
    suspend fun clearLocal(mediaIds: List<Long>)

    @Query("UPDATE cloud_items SET downloadRequested = 1 WHERE id IN (:ids) AND localMediaId IS NULL")
    suspend fun requestDownload(ids: List<String>)

    @Query("UPDATE cloud_items SET downloadRequested = 0 WHERE id = :id")
    suspend fun cancelDownload(id: String)

    @Query(
        """
        SELECT * FROM cloud_items
        WHERE deletedAt IS NULL AND localMediaId IS NULL
          AND (downloadRequested = 1 OR (:includeAll AND skipAutoDownload = 0))
          AND id NOT IN (:skip)
        ORDER BY downloadRequested DESC, takenAt DESC
        LIMIT 1
        """,
    )
    suspend fun nextDownload(includeAll: Boolean, skip: List<String>): CloudItemEntity?

    @Query(
        "SELECT COUNT(*) FROM cloud_items WHERE deletedAt IS NULL AND localMediaId IS NULL AND (downloadRequested = 1 OR (:includeAll AND skipAutoDownload = 0))",
    )
    suspend fun downloadQueueSize(includeAll: Boolean): Int

    @Query(
        "SELECT thumbFileId AS fileId, thumbUniqueId AS uniqueId FROM cloud_items WHERE deletedAt IS NULL AND thumbFileId IS NOT NULL AND thumbUniqueId IS NOT NULL ORDER BY takenAt DESC",
    )
    suspend fun thumbRefs(): List<ThumbRef>

    @Query("UPDATE cloud_items SET deletedAt = :now, version = :now, downloadRequested = 0 WHERE id IN (:ids)")
    suspend fun markDeleted(ids: List<String>, now: Long)

    @Query("DELETE FROM cloud_items")
    suspend fun clear()
}

@Dao
interface UploadPartDao {
    @Query("SELECT * FROM upload_parts WHERE sha256 = :sha ORDER BY idx")
    suspend fun forSha(sha: String): List<UploadPartEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(part: UploadPartEntity)

    @Query("DELETE FROM upload_parts WHERE sha256 = :sha")
    suspend fun clear(sha: String)

    @Query("DELETE FROM upload_parts")
    suspend fun clearAll()
}

@Dao
interface LogDao {
    @Insert
    suspend fun insert(entry: LogEntity)

    @Query("SELECT * FROM sync_log ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<LogEntity>>

    @Query("DELETE FROM sync_log WHERE id NOT IN (SELECT id FROM sync_log ORDER BY id DESC LIMIT :keep)")
    suspend fun trim(keep: Int)

    @Query("DELETE FROM sync_log")
    suspend fun clear()
}

