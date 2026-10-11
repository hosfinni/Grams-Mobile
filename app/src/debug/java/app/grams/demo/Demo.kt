package app.grams.demo

import app.grams.AppContainer
import app.grams.data.db.CloudItemEntity
import app.grams.data.db.CloudPart
import app.grams.data.db.LocalMediaEntity
import app.grams.data.db.LocalOrigin
import app.grams.data.db.LocalState
import app.grams.data.db.LogEntity
import app.grams.data.settings.Keys
import app.grams.data.settings.ReverseMode
import app.grams.media.toHex
import app.grams.sync.SyncPhase
import app.grams.sync.SyncState
import app.grams.sync.Transfer
import app.grams.sync.TransferDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest

/**
 * Debug-only demo data for screenshots and UI smoke tests: a configured library built from the
 * images on the device, with the sync engine switched offline. Never compiled into release builds.
 */
object Demo {
    const val ENABLED = true

    suspend fun seed(c: AppContainer, theme: String?) {
        c.engine.offline = true
        c.secrets.saveToken("123456789:DEMO_TOKEN_FOR_SCREENSHOTS_ONLY_0000000")
        c.settings.ensureDeviceIdentity()
        var rows = emptyList<app.grams.media.MediaRow>()
        repeat(8) {
            if (rows.isEmpty()) {
                rows = runCatching { c.scanner.changedSince(0) }.getOrDefault(emptyList()).sortedByDescending { it.id }
                if (rows.isEmpty()) kotlinx.coroutines.delay(750)
            }
        }
        withContext(Dispatchers.IO) { c.db.clearAllTables() }

        val now = System.currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        val local = ArrayList<LocalMediaEntity>()
        val cloud = ArrayList<CloudItemEntity>()
        rows.forEachIndexed { i, r ->
            val taken = now - i * (day * 13 / 10) - (i % 3) * 3_600_000L
            val sha = sha("local-${r.id}")
            val state = when (i) {
                0, 1 -> LocalState.PENDING
                2 -> LocalState.FAILED
                else -> LocalState.SYNCED
            }
            local += LocalMediaEntity(
                mediaId = r.id,
                uri = r.uri.toString(),
                displayName = r.displayName,
                mimeType = r.mimeType,
                size = r.size,
                dateTaken = taken,
                dateModified = r.dateModified,
                width = r.width,
                height = r.height,
                durationMs = r.durationMs,
                relativePath = r.relativePath,
                state = state,
                origin = LocalOrigin.DEVICE,
                sha256 = if (state == LocalState.SYNCED) sha else null,
                cloudId = if (state == LocalState.SYNCED) sha else null,
                error = if (state == LocalState.FAILED) "Telegram error: Bad Request" else null,
            )
            if (state == LocalState.SYNCED) {
                cloud += cloudItem(sha, r.displayName, r.mimeType, r.size, taken, r.width, r.height, 0, "Pixel 9 Pro", localMediaId = r.id)
            }
        }
        // Items that only exist in the cloud (from "another phone").
        repeat(7) { k ->
            val taken = now - (k * 5 + 2) * day
            val video = k == 2
            cloud += cloudItem(
                sha("remote-$k"),
                if (video) "PXL_20260904_181502.mp4" else "PXL_202609${10 + k}_09301${k}.jpg",
                if (video) "video/mp4" else "image/jpeg",
                if (video) 48_000_000 else 4_100_000L + k * 120_000,
                taken,
                4080,
                3072,
                if (video) 42_000 else 0,
                "Pixel 8a",
                localMediaId = null,
            )
        }
        c.db.local().upsertAll(local)
        c.db.cloud().upsertAll(cloud)
        listOf(
            "INFO" to "Uploaded PXL_20261011_081544.jpg · 4.2 MB",
            "INFO" to "Library updated: 7 item(s) from other devices",
            "ERROR" to "Couldn't upload PXL_20261009_120102.jpg: Bad Request",
            "INFO" to "Found 3 new items",
        ).forEachIndexed { i, (level, message) ->
            c.db.log().insert(LogEntity(time = now - i * 7 * 60_000L, level = level, message = message))
        }
        c.settings.edit {
            it[Keys.ONBOARDED] = true
            it[Keys.BOT_ID] = 1L
            it[Keys.BOT_NAME] = "Grams"
            it[Keys.BOT_USERNAME] = "grams_library_bot"
            it[Keys.CHAT_ID] = -1001987654321L
            it[Keys.CHAT_TITLE] = "Family Photos"
            it[Keys.REVERSE_MODE] = ReverseMode.PREVIEWS.name
            it[Keys.LAST_SYNC_AT] = now - 2 * 60_000L
            it[Keys.MANIFEST_REV] = 42L
            it[Keys.PAUSED] = false
            if (theme != null) it[Keys.THEME_MODE] = theme
        }
        val first = local.firstOrNull()
        c.engine.debugState(
            SyncState(
                phase = SyncPhase.UPLOADING,
                message = "Uploading",
                running = true,
                done = 1,
                total = 3,
                transfer = Transfer(
                    key = "demo",
                    name = first?.displayName ?: "PXL_20261011_093012345.jpg",
                    direction = TransferDirection.UP,
                    bytesDone = 2_350_000,
                    bytesTotal = 4_100_000,
                    startedAt = now - 2_500,
                    mediaId = first?.mediaId,
                ),
            ),
        )
    }

    private fun cloudItem(
        id: String,
        name: String,
        mime: String,
        size: Long,
        taken: Long,
        w: Int,
        h: Int,
        durationMs: Long,
        device: String,
        localMediaId: Long?,
    ) = CloudItemEntity(
        id = id,
        name = name,
        mime = mime,
        size = size,
        takenAt = taken,
        width = w,
        height = h,
        durationMs = durationMs,
        device = device,
        thumbFileId = null,
        thumbUniqueId = null,
        parts = listOf(CloudPart(messageId = 100, fileId = "demo", uniqueId = "demo-$id", size = size)),
        addedAt = taken,
        version = taken,
        deletedAt = null,
        localMediaId = localMediaId,
    )

    private fun sha(seed: String): String = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray()).toHex()
}
