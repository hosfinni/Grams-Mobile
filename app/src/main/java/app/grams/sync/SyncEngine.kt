package app.grams.sync

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import app.grams.data.db.GalleryRow
import app.grams.data.db.CloudItemEntity
import app.grams.data.db.CloudPart
import app.grams.data.db.GramsDatabase
import app.grams.data.db.LocalMediaEntity
import app.grams.data.db.LocalOrigin
import app.grams.data.db.LocalState
import app.grams.data.db.UploadPartEntity
import app.grams.data.settings.AppSettings
import app.grams.data.settings.Keys
import app.grams.data.settings.ReverseMode
import app.grams.data.settings.SecretStore
import app.grams.data.settings.SettingsStore
import app.grams.media.MediaAccess
import app.grams.media.MediaHasher
import app.grams.media.MediaRangeSource
import app.grams.media.MediaRow
import app.grams.media.MediaScanner
import app.grams.media.MediaWriter
import app.grams.media.PreviewCache
import app.grams.media.Thumbnailer
import app.grams.media.toHex
import app.grams.telegram.SourceChangedException
import app.grams.telegram.TelegramApi
import app.grams.telegram.deleteDocumentMessages
import app.grams.telegram.TelegramApiException
import app.grams.telegram.TelegramNetworkException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * One sync pass: read the library index, scan the gallery, upload what's new (newest first),
 * publish the index, then pull originals and previews down. Every step is resumable, so a pass
 * can be killed at any point and the next one carries on.
 */
class SyncEngine(
    private val context: Context,
    private val settings: SettingsStore,
    private val secrets: SecretStore,
    private val db: GramsDatabase,
    private val api: TelegramApi,
    private val index: LibraryIndex,
    private val scanner: MediaScanner,
    private val hasher: MediaHasher,
    private val thumbnailer: Thumbnailer,
    private val writer: MediaWriter,
    private val previews: PreviewCache,
    private val conditions: DeviceConditions,
    private val log: SyncLog,
) {
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    private val runLock = Mutex()
    private val deletionPending = AtomicBoolean(false)
    private val rerun = AtomicBoolean(false)
    private val recovered = AtomicBoolean(false)
    @Volatile private var lastEmit = 0L

    val isRunning: Boolean get() = runLock.isLocked

    /** Debug builds' demo mode turns the engine off so screenshots never touch the network. */
    @Volatile
    var offline: Boolean = false

    internal fun debugState(state: SyncState) {
        _state.value = state
    }

    /** Something changed in the gallery: if a pass is running, make it rescan before moving on. */
    fun poke() {
        if (runLock.isLocked) rerun.set(true)
    }

    /** Runs a sync pass, or asks the pass that's already running to go around once more. */
    suspend fun run(trigger: SyncTrigger): SyncOutcome {
        if (offline) return SyncOutcome.Done
        if (!runLock.tryLock()) {
            rerun.set(true)
            return SyncOutcome.Busy
        }
        var outcome: SyncOutcome = SyncOutcome.Done
        try {
            _state.update { it.copy(running = true, lastError = null) }
            var passes = 0
            do {
                rerun.set(false)
                outcome = withContext(Dispatchers.IO) { guardedPass(trigger) }
                passes++
            } while (!deletionPending.get() && rerun.get() && (outcome == SyncOutcome.Done || outcome is SyncOutcome.Later) && passes < 25)
            return outcome
        } finally {
            settle(outcome)
            runLock.unlock()
        }
    }

    private suspend fun guardedPass(trigger: SyncTrigger): SyncOutcome = try {
        pass(trigger)
    } catch (e: CancellationException) {
        throw e
    } catch (e: TelegramApiException) {
        handleApiError(e)
    } catch (e: TelegramNetworkException) {
        SyncOutcome.Retry("Connection problem: ${e.message}")
    } catch (e: IOException) {
        SyncOutcome.Retry("Connection problem: ${e.message}")
    } catch (e: Exception) {
        log.error("Sync failed: ${e.message ?: e::class.simpleName}")
        SyncOutcome.Retry(e.message ?: "Unexpected error")
    }

    private suspend fun handleApiError(e: TelegramApiException): SyncOutcome {
        val migrated = e.migrateToChatId
        return when {
            migrated != null -> {
                settings.set(Keys.CHAT_ID, migrated)
                log.info("The group was upgraded to a supergroup; following it to its new id")
                SyncOutcome.Retry("Group upgraded", afterSeconds = 2)
            }
            e.isUnauthorized -> {
                log.error("Telegram rejected the bot token. Reconnect the bot in Settings.")
                SyncOutcome.Broken("Bot token was revoked or is invalid")
            }
            e.isChatUnavailable -> {
                log.error("The bot can't reach the group (${e.description}). Add it back and make it an admin.")
                SyncOutcome.Broken("Bot was removed from the group")
            }
            e.isFloodWait -> SyncOutcome.Retry("Telegram rate limit", afterSeconds = e.retryAfterSeconds?.toLong())
            else -> {
                log.error("Telegram error: ${e.description}")
                SyncOutcome.Retry(e.description)
            }
        }
    }

    private suspend fun settle(outcome: SyncOutcome) {
        val (phase, message) = when (outcome) {
            SyncOutcome.Done -> SyncPhase.IDLE to null
            SyncOutcome.Busy -> return
            SyncOutcome.NotConfigured -> SyncPhase.IDLE to null
            SyncOutcome.Paused -> SyncPhase.IDLE to "Paused"
            is SyncOutcome.Waiting -> SyncPhase.WAITING to outcome.reason
            is SyncOutcome.Retry -> SyncPhase.WAITING to "Will retry · ${outcome.reason}"
            is SyncOutcome.Broken -> SyncPhase.ERROR to outcome.reason
            is SyncOutcome.Later -> SyncPhase.IDLE to null
        }
        if (outcome == SyncOutcome.Done || outcome is SyncOutcome.Later) settings.set(Keys.LAST_SYNC_AT, System.currentTimeMillis())
        _state.update {
            it.copy(
                phase = phase,
                message = message,
                transfer = null,
                running = false,
                lastError = if (outcome is SyncOutcome.Broken || outcome is SyncOutcome.Retry) message else null,
            )
        }
    }

    private suspend fun pass(trigger: SyncTrigger): SyncOutcome {
        val s = settings.snapshot()
        if (!s.isConfigured || secrets.currentToken().isNullOrBlank()) return SyncOutcome.NotConfigured
        if (s.paused) return SyncOutcome.Paused
        if (!conditions.isOnline()) return SyncOutcome.Waiting("Waiting for a connection")
        if (recovered.compareAndSet(false, true)) recoverInterrupted()

        val now = System.currentTimeMillis()
        val pullDue = trigger != SyncTrigger.INSTANT && trigger != SyncTrigger.MEDIA_CHANGE ||
            now - s.lastManifestPull > PULL_INTERVAL_MS
        if (pullDue) {
            phase(SyncPhase.CHECKING, "Checking your library")
            index.pull()
        }

        val access = MediaAccess.state(context)
        if (s.uploadEnabled && access.hasAnyAccess) {
            phase(SyncPhase.SCANNING, "Looking for new photos")
            val full = s.lastFullScan == 0L || (trigger.isUserVisible && now - s.lastFullScan > FULL_SCAN_INTERVAL_MS) ||
                trigger == SyncTrigger.PERIODIC && now - s.lastFullScan > FULL_SCAN_INTERVAL_MS
            scan(s, full, checkDeletions = trigger.isUserVisible)
        } else if (trigger.isUserVisible && access.hasFullAccess) {
            reconcileMissing()
        }

        val block = conditions.blockReason(s)
        if (s.uploadEnabled && block == null) uploadQueue()

        // Bursts of instant uploads share one index write instead of one write per photo,
        // which keeps us well under Telegram's per-group message rate.
        var deferredPublish = false
        if (index.isDirty()) {
            val instant = trigger == SyncTrigger.INSTANT || trigger == SyncTrigger.MEDIA_CHANGE
            val recent = System.currentTimeMillis() - settings.snapshot().lastIndexPublish < PUBLISH_DEBOUNCE_MS
            if (instant && recent) deferredPublish = true else publishIndex(verify = true)
        }

        downloadQueue()

        if (!deletionPending.get() && s.reverseMode != ReverseMode.OFF) prefetchPreviews()

        val waitingUploads = if (s.uploadEnabled) db.local().pendingCount() else 0
        val waitingDownloads = db.cloud().downloadQueueSize(s.reverseMode == ReverseMode.ORIGINALS)
        return when {
            block != null && (waitingUploads > 0 || waitingDownloads > 0) -> SyncOutcome.Waiting(block)
            waitingUploads > 0 && s.videosWifiOnly && !conditions.isUnmetered() -> SyncOutcome.Waiting("Videos wait for Wi-Fi")
            deferredPublish -> SyncOutcome.Later(PUBLISH_DEBOUNCE_MS / 1000)
            else -> SyncOutcome.Done
        }
    }

    // region Scanning

    private suspend fun scan(s: AppSettings, full: Boolean, checkDeletions: Boolean = false) {
        val version = scanner.version()
        val since = if (!full && version == s.mediaStoreVersion) s.lastGeneration else 0L
        val rows = scanner.changedSince(since)
        val filter = ScanFilter(s)
        if (rows.isNotEmpty()) {
            val existing = rows.map { it.id }.chunked(500).flatMap { db.local().getByIds(it) }.associateBy { it.mediaId }
            val upserts = ArrayList<LocalMediaEntity>()
            val drops = ArrayList<Long>()
            for (row in rows) {
                val known = existing[row.id]
                val accepted = filter.accepts(row.mimeType, row.relativePath, row.dateTaken)
                when {
                    known == null -> if (accepted) upserts += row.toEntity()
                    known.origin == LocalOrigin.CLOUD -> Unit
                    known.size == row.size && known.dateModified == row.dateModified -> Unit
                    // Edited in place: back up the new version and retire the old one afterwards.
                    accepted -> upserts += row.toEntity(
                        replaces = if (known.state == LocalState.SYNCED) known.cloudId else known.replacesCloudId,
                    )
                    known.state != LocalState.SYNCED -> drops += known.mediaId
                }
            }
            if (upserts.isNotEmpty()) {
                db.withTransaction {
                    upserts.filter { existing[it.mediaId]?.sha256 != null && it.replacesCloudId == null }
                        .map { it.mediaId }.chunked(500).forEach { db.local().preservePendingFolders(it) }
                    db.local().upsertAll(upserts)
                }
                log.info("Found ${upserts.size} new item(s)")
            }
            drops.chunked(500).forEach { db.local().dropFromQueue(it) }
        }
        val newGeneration = max(since, rows.maxOfOrNull { it.generation } ?: since)
        settings.edit {
            it[Keys.MEDIA_STORE_VERSION] = version
            it[Keys.LAST_GENERATION] = newGeneration
        }

        // Deleted rows never appear in a GENERATION_MODIFIED query. Compare IDs on
        // foreground/manual passes too, without loading metadata for every photo again.
        if ((since == 0L || checkDeletions) && MediaAccess.state(context).hasFullAccess) reconcileMissing()
        if (since == 0L) {
            val dropped = db.local().queued().filterNot { filter.accepts(it.mimeType, it.relativePath, it.dateTaken) }
            dropped.chunked(500).forEach { batch -> db.local().dropFromQueue(batch.map { it.mediaId }) }
            settings.set(Keys.LAST_FULL_SCAN, System.currentTimeMillis())
        }
    }

    private suspend fun reconcileMissing() {
        val present = scanner.allIds() ?: return
        val known = db.local().allIds()
        if (present.isEmpty() && known.size > 10) return
        known.filterNot { it in present }.chunked(500).forEach { batch ->
            db.withTransaction {
                val gone = db.local().getByIds(batch).filterNot { it.state == LocalState.DOWNLOADING }
                    .map { it.mediaId }
                forgetLocal(gone)
            }
        }
    }

    /** Also used by the viewer when sync is paused or the phone is offline. */
    suspend fun checkLocalCopy(row: GalleryRow) {
        val id = row.mediaId ?: return
        val uri = row.localUri ?: return
        if (row.cloudId == null || !scanner.confirmedMissing(Uri.parse(uri), row.isVideo)) return
        db.withTransaction {
            val current = db.local().get(id) ?: return@withTransaction
            if (current.state == LocalState.SYNCED && current.cloudId == row.cloudId && current.uri == uri) {
                forgetLocal(listOf(id))
            }
        }
    }

    private suspend fun forgetLocal(ids: List<Long>) {
        if (ids.isEmpty()) return
        db.cloud().clearLocal(ids)
        db.local().deleteIds(ids)
    }

    private fun MediaRow.toEntity(replaces: String? = null) = LocalMediaEntity(
        mediaId = id,
        uri = uri.toString(),
        displayName = displayName,
        mimeType = mimeType,
        size = size,
        dateTaken = dateTaken,
        dateModified = dateModified,
        width = width,
        height = height,
        durationMs = durationMs,
        relativePath = relativePath,
        state = LocalState.PENDING,
        origin = LocalOrigin.DEVICE,
        replacesCloudId = replaces,
    )

    // endregion

    // region Uploading

    private enum class UploadResult { UPLOADED, DEDUPED, FAILED, GONE }

    private suspend fun uploadQueue() {
        val skip = ArrayList<Long>()
        var done = 0
        var sincePublish = 0
        var lastPublish = System.currentTimeMillis()
        var total = db.local().pendingCount()
        _state.update { it.copy(done = 0, total = total) }

        while (true) {
            if (rerun.getAndSet(false)) {
                // A photo was just taken: rescan so it jumps the queue (newest first).
                scan(settings.snapshot(), full = false)
                total = done + db.local().pendingCount()
            }
            val s = settings.snapshot()
            if (deletionPending.get() || s.paused || !s.uploadEnabled || conditions.blockReason(s) != null) break
            val item = db.local().nextUpload(MAX_ATTEMPTS, System.currentTimeMillis() - FAILED_RETRY_MS, skip) ?: break
            if (item.mimeType.startsWith("video/") && s.videosWifiOnly && !conditions.isUnmetered()) {
                skip += item.mediaId
                continue
            }
            phase(SyncPhase.UPLOADING, "Uploading")
            when (uploadOne(item, s)) {
                UploadResult.UPLOADED -> sincePublish++
                UploadResult.FAILED -> skip += item.mediaId
                UploadResult.DEDUPED, UploadResult.GONE -> Unit
            }
            done++
            _state.update { it.copy(done = done, total = max(total, done)) }
            val now = System.currentTimeMillis()
            if (sincePublish >= PUBLISH_EVERY_ITEMS || (sincePublish > 0 && now - lastPublish > PUBLISH_EVERY_MS)) {
                publishIndex(verify = false)
                sincePublish = 0
                lastPublish = now
            }
        }
    }

    private suspend fun uploadOne(item: LocalMediaEntity, s: AppSettings): UploadResult {
        val chatId = s.chatId ?: return UploadResult.FAILED
        val uri = Uri.parse(item.uri)
        val startedAt = System.currentTimeMillis()
        db.local().setState(item.mediaId, LocalState.UPLOADING)
        try {
            val sha = item.sha256 ?: run {
                transfer(Transfer("up:${item.mediaId}", item.displayName, TransferDirection.UP, 0, item.size, startedAt, mediaId = item.mediaId))
                hasher.sha256(uri).also { db.local().setSha(item.mediaId, it) }
            }

            val existing = db.cloud().get(sha)
            if (existing != null && existing.deletedAt == null) {
                db.withTransaction {
                    db.local().markSynced(item.mediaId, sha, sha)
                    if (existing.localMediaId == null) db.cloud().setLocal(sha, item.mediaId)
                }
                retireReplaced(item, sha, chatId)
                return UploadResult.DEDUPED
            }

            val partSize = if (s.endpointIsOfficial) OFFICIAL_PART_BYTES else LOCAL_SERVER_PART_BYTES
            val count = max(1L, (item.size + partSize - 1) / partSize).toInt()
            val stored = db.parts().forSha(sha).filter { it.count == count }.associateBy { it.idx }
            val thumbnail = if (stored.containsKey(0)) null else thumbnailer.telegramThumbnail(uri)
            var sentBefore = stored.values.sumOf { it.size }

            for (idx in 0 until count) {
                if (stored.containsKey(idx)) continue
                val offset = idx * partSize
                val length = min(partSize, item.size - offset)
                val name = if (count == 1) item.displayName else "${item.displayName}.${(idx + 1).toString().padStart(3, '0')}"
                val source = MediaRangeSource(
                    context = context,
                    uri = uri,
                    fileName = name,
                    mimeType = if (count == 1) item.mimeType else "application/octet-stream",
                    offset = offset,
                    length = length,
                )
                val base = sentBefore
                val message = api.sendDocument(
                    chatId = chatId,
                    source = source,
                    caption = caption(item, s, idx, count),
                    thumbnailJpeg = if (idx == 0) thumbnail else null,
                    silent = s.silentUploads,
                ) { sent ->
                    transfer(
                        Transfer(
                            key = "up:${item.mediaId}",
                            name = item.displayName,
                            direction = TransferDirection.UP,
                            bytesDone = base + sent,
                            bytesTotal = item.size,
                            startedAt = startedAt,
                            mediaId = item.mediaId,
                            part = idx + 1,
                            partCount = count,
                        ),
                    )
                }
                val doc = message.document ?: throw TelegramApiException(400, "Telegram did not keep the file as a document")
                db.parts().insert(
                    UploadPartEntity(
                        sha256 = sha,
                        idx = idx,
                        count = count,
                        messageId = message.messageId,
                        fileId = doc.fileId,
                        uniqueId = doc.fileUniqueId,
                        size = length,
                        thumbFileId = doc.thumbnail?.fileId,
                        thumbUniqueId = doc.thumbnail?.fileUniqueId,
                    ),
                )
                sentBefore += length
            }

            val parts = db.parts().forSha(sha).filter { it.count == count }.sortedBy { it.idx }
            check(parts.size == count) { "Missing upload parts" }
            val first = parts.first()
            if (thumbnail != null) {
                previews.rememberUpload(sha, first.thumbUniqueId.takeIf { first.thumbFileId != null }, thumbnail)
            }
            val now = System.currentTimeMillis()
            val entity = CloudItemEntity(
                id = sha,
                name = item.displayName,
                mime = item.mimeType,
                size = item.size,
                takenAt = item.dateTaken,
                width = item.width,
                height = item.height,
                durationMs = item.durationMs,
                device = s.deviceName,
                thumbFileId = first.thumbFileId,
                thumbUniqueId = first.thumbUniqueId,
                parts = parts.map { CloudPart(it.messageId, it.fileId, it.uniqueId, it.size) },
                addedAt = now,
                version = now,
                deletedAt = null,
                localMediaId = item.mediaId,
            )
            db.withTransaction {
                db.cloud().upsert(entity)
                db.local().markSynced(item.mediaId, sha, sha)
                db.parts().clear(sha)
            }
            retireReplaced(item, sha, chatId)
            index.markDirty()
            log.info("Uploaded a file · ${item.size.formatBytes()}")
            return UploadResult.UPLOADED
        } catch (e: CancellationException) {
            db.local().setState(item.mediaId, LocalState.PENDING)
            throw e
        } catch (e: SourceChangedException) {
            db.local().markFailed(item.mediaId, "The file changed while uploading")
            return UploadResult.FAILED
        } catch (e: IOException) {
            // Some providers wrap a missing MediaStore row in a plain IOException.
            if (scanner.confirmedMissing(uri, item.mimeType.startsWith("video/"))) {
                return discardMissing(item)
            }
            db.local().markFailed(item.mediaId, "Couldn't read this file")
            return UploadResult.FAILED
        } catch (e: SecurityException) {
            db.local().markFailed(item.mediaId, "No permission to read this file")
            log.error("No permission to read this file")
            return UploadResult.FAILED
        } catch (e: TelegramApiException) {
            if (e.isPermanentForItem) {
                db.local().markFailed(item.mediaId, e.description)
                log.error("Couldn't upload file: ${e.description}")
                return UploadResult.FAILED
            }
            db.local().setState(item.mediaId, LocalState.PENDING)
            throw e
        } catch (e: Exception) {
            db.local().setState(item.mediaId, LocalState.PENDING)
            throw e
        } finally {
            _state.update { it.copy(transfer = null) }
        }
    }

    private suspend fun discardMissing(item: LocalMediaEntity): UploadResult {
        db.withTransaction { forgetLocal(listOf(item.mediaId)) }
        log.warn("A file was deleted before it could upload")
        return UploadResult.GONE
    }

    /** After an edited file is uploaded, the cloud copy of its previous version is removed. */
    private suspend fun retireReplaced(item: LocalMediaEntity, sha: String, chatId: Long) {
        val old = item.replacesCloudId ?: return
        if (old == sha) return
        val previous = db.cloud().get(old) ?: return
        if (previous.deletedAt != null) return
        db.cloud().markDeleted(listOf(old), System.currentTimeMillis())
        index.markDirty()
        for (part in previous.parts) {
            try {
                api.deleteMessage(chatId, part.messageId)
            } catch (e: TelegramApiException) {
                // Old messages may be past Telegram's deletion window; the index tombstone is what matters.
            }
        }
        log.info("Replaced an earlier version")
    }

    private fun caption(item: LocalMediaEntity, s: AppSettings, idx: Int, count: Int): String = buildString {
        append(item.displayName)
        if (count > 1) append(" · part ${idx + 1} of $count")
        append('\n')
        append(CAPTION_DATE.get()!!.format(Date(item.dateTaken)))
        append(" · ")
        append(item.size.formatBytes())
        if (item.width > 0 && item.height > 0) append(" · ${item.width}×${item.height}")
        append('\n')
        append(s.deviceName)
        append(" · #grams")
    }

    private suspend fun publishIndex(verify: Boolean) {
        phase(SyncPhase.PUBLISHING, "Updating library index")
        val wrote = index.publish()
        if (verify && wrote) {
            // Another device may have written at the same instant; check that our entries stuck.
            delay(Random.nextLong(2_500, 6_000))
            if (!index.isConverged()) {
                log.info("Merging with changes from another device")
                index.publish()
            }
        }
    }

    // endregion

    // region Downloading

    private suspend fun downloadQueue() {
        val skip = ArrayList<String>()
        var done = 0
        while (true) {
            val current = settings.snapshot()
            if (deletionPending.get() || current.paused) break
            val includeAll = current.reverseMode == ReverseMode.ORIGINALS
            val item = db.cloud().nextDownload(includeAll, skip) ?: break
            // Downloads the user asked for go through on any network; automatic ones respect the rules.
            if (!item.downloadRequested && conditions.blockReason(current) != null) break
            if (!conditions.isOnline()) break
            if (done == 0) {
                val total = db.cloud().downloadQueueSize(includeAll)
                _state.update { it.copy(done = 0, total = total) }
            }
            phase(SyncPhase.DOWNLOADING, "Downloading originals")
            try {
                downloadOne(item)
            } catch (e: TelegramApiException) {
                if (e.isSetupBroken || e.isFloodWait || e.code >= 500) throw e
                skip += item.id
                log.error("Couldn't download file: ${e.description}")
            } catch (e: IntegrityException) {
                skip += item.id
                log.error(e.message ?: "Checksum mismatch")
            }
            done++
            _state.update { it.copy(done = done) }
        }
    }

    private class IntegrityException(message: String) : Exception(message)

    private suspend fun downloadOne(item: CloudItemEntity) {
        val pending = writer.create(item.name, item.mime, item.takenAt)
        db.local().upsert(
            LocalMediaEntity(
                mediaId = pending.id,
                uri = pending.uri.toString(),
                displayName = item.name,
                mimeType = item.mime,
                size = item.size,
                dateTaken = item.takenAt,
                dateModified = System.currentTimeMillis(),
                width = item.width,
                height = item.height,
                durationMs = item.durationMs,
                relativePath = MediaWriter.RELATIVE_PATH,
                state = LocalState.DOWNLOADING,
                origin = LocalOrigin.CLOUD,
                sha256 = item.id,
                cloudId = item.id,
            ),
        )
        val startedAt = System.currentTimeMillis()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val raw = withContext(Dispatchers.IO) { writer.openOutput(pending.uri) }
            try {
                val out = DigestOutputStream(BufferedOutputStream(raw, 256 * 1024), digest)
                var before = 0L
                for ((i, part) in item.parts.withIndex()) {
                    val file = api.getFile(part.fileId)
                    val path = file.filePath
                        ?: throw TelegramApiException(400, "Telegram can't serve this file to bots (over the 20 MB limit)")
                    val base = before
                    api.download(path, out) { n ->
                        transfer(
                            Transfer(
                                key = "down:${item.id}",
                                name = item.name,
                                direction = TransferDirection.DOWN,
                                bytesDone = base + n,
                                bytesTotal = item.size,
                                startedAt = startedAt,
                                cloudId = item.id,
                                part = i + 1,
                                partCount = item.parts.size,
                            ),
                        )
                    }
                    before += part.size
                }
                withContext(Dispatchers.IO) { out.flush() }
            } finally {
                withContext(Dispatchers.IO) { raw.close() }
            }
            val hex = digest.digest().toHex()
            if (item.id.length == 64 && hex != item.id) {
                throw IntegrityException("Download integrity check failed. Will retry.")
            }
            writer.publish(pending.uri, item.takenAt)
            db.withTransaction {
                db.local().markSynced(pending.id, item.id, item.id)
                db.cloud().setLocal(item.id, pending.id)
            }
            log.info("Saved a file to Pictures/Grams")
        } catch (e: Throwable) {
            writer.delete(pending.uri)
            db.local().deleteIds(listOf(pending.id))
            throw e
        } finally {
            _state.update { it.copy(transfer = null) }
        }
    }

    private suspend fun prefetchPreviews() {
        val missing = db.cloud().thumbRefs().filterNot { previews.isCached(it.uniqueId) }
        if (missing.isEmpty()) return
        phase(SyncPhase.PREVIEWS, "Fetching previews")
        _state.update { it.copy(previewsDone = 0, previewsTotal = missing.size) }
        try {
            prefetchMissingPreviews(
                missing,
                shouldStop = { deletionPending.get() || !conditions.isOnline() },
                fetch = { previews.get(it.fileId, it.uniqueId) },
                onProgress = { n ->
                    if (n % 8 == 0 || n == missing.size) _state.update { it.copy(previewsDone = max(it.previewsDone, n)) }
                },
            )
        } finally {
            _state.update { it.copy(previewsDone = 0, previewsTotal = 0) }
        }
    }

    // endregion

    // region User actions

    /** Serialize deletion with sync so a photo cannot upload/download again during consent. */
    suspend fun deletePhotos(
        rows: List<GalleryRow>,
        confirmLocal: suspend (List<Uri>) -> Boolean,
    ): String {
        deletionPending.set(true)
        try {
            return runLock.withLock { deletePhotosLocked(rows, confirmLocal) }
        } finally {
            deletionPending.set(false)
        }
    }

    private suspend fun deletePhotosLocked(
        rows: List<GalleryRow>,
        confirmLocal: suspend (List<Uri>) -> Boolean,
    ): String {
        val selectedCloud = rows.mapNotNull { it.cloudId }.distinct().chunked(500)
            .flatMap { db.cloud().getByIds(it) }
        // A cloud-only photo may have been saved by sync while we waited for the lock.
        val localIds = (rows.mapNotNull { it.mediaId } + selectedCloud.mapNotNull { it.localMediaId }).distinct()
        val locals = localIds.chunked(500).flatMap { db.local().getByIds(it) }
        // A queued photo may have finished uploading while this action waited for sync.
        val cloudIds = (rows.mapNotNull { it.cloudId } + locals.mapNotNull { it.cloudId }).distinct()
        val uris = (rows.mapNotNull { it.localUri } + locals.map { it.uri }).distinct().map(Uri::parse)
        var removedLocal = 0
        for (batch in uris.chunked(1000)) {
            if (!confirmLocal(batch)) {
                return "Deletion canceled. $removedLocal phone file(s) deleted; cloud copies kept."
            }
            // RESULT_OK means MediaStore has performed the deletion, not merely granted access.
            val ids = locals.filter { Uri.parse(it.uri) in batch }.map { it.mediaId }
            db.withTransaction {
                db.cloud().clearLocal(ids)
                db.local().deleteIds(ids)
            }
            removedLocal += batch.size
        }
        val s = settings.snapshot()
        val chatId = s.chatId
        var removedCloud = 0
        val failures = mutableListOf<String>()
        for (id in cloudIds) {
            val item = db.cloud().get(id) ?: continue
            try {
                check(chatId != null) { "Reconnect your Telegram group and try again" }
                api.deleteDocumentMessages(chatId, item.parts.map { it.messageId })
                // Only retire the entry after Telegram confirms every part is gone.
                index.markDirty()
                db.cloud().markDeleted(listOf(id), System.currentTimeMillis())
                removedCloud++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += "File deletion failed: ${e.message ?: "Couldn't delete from Telegram"}"
            }
        }
        if (removedCloud > 0) {
            try {
                index.publish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += "Files were deleted, but the library index could not update. Sync again to update other devices."
            }
        }
        val summary = "Deleted $removedLocal phone file(s) and $removedCloud cloud item(s)."
        return if (failures.isEmpty()) summary else summary + "\n\n" + failures.take(3).joinToString("\n") +
            "\n\nCloud entries that failed are kept. Telegram bots cannot delete messages older than 48 hours. " +
            "For those, delete the file messages in Telegram, then retry here. Check the bot's Delete messages permission for newer files."
    }

    suspend fun requestDownloads(ids: List<String>) {
        ids.chunked(500).forEach { db.cloud().requestDownload(it) }
    }

    suspend fun retryFailed() {
        db.local().retryFailed()
    }

    /** Called when the user changes what to back up: rescan everything against the new filter. */
    suspend fun filtersChanged() {
        settings.resetScanCursor()
    }

    // endregion

    private suspend fun recoverInterrupted() {
        // A download killed mid-way leaves a hidden pending file behind; remove it.
        for (row in db.local().interruptedDownloads()) {
            writer.delete(Uri.parse(row.uri))
            db.local().deleteIds(listOf(row.mediaId))
        }
    }

    private fun phase(phase: SyncPhase, message: String?) {
        _state.update { it.copy(phase = phase, message = message) }
    }

    private fun transfer(t: Transfer) {
        val now = System.currentTimeMillis()
        if (now - lastEmit < 120 && t.bytesDone < t.bytesTotal) return
        lastEmit = now
        _state.update { it.copy(transfer = t) }
    }

    companion object {
        /** Bots can download at most 20 MB per file from the official API, so bigger files are split. */
        const val OFFICIAL_PART_BYTES = 19L * 1024 * 1024
        /** A self-hosted Bot API server accepts uploads up to 2000 MB. */
        const val LOCAL_SERVER_PART_BYTES = 1900L * 1024 * 1024
        private const val MAX_ATTEMPTS = 5
        private const val FAILED_RETRY_MS = 15 * 60 * 1000L
        private const val PUBLISH_EVERY_ITEMS = 100
        private const val PUBLISH_EVERY_MS = 3 * 60_000L
        private const val PUBLISH_DEBOUNCE_MS = 40_000L
        private const val PULL_INTERVAL_MS = 10 * 60 * 1000L
        private const val FULL_SCAN_INTERVAL_MS = 6 * 60 * 60 * 1000L

        private val CAPTION_DATE = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue() = SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.US)
        }
    }
}

/** Decides which gallery items get backed up. */
class ScanFilter(private val s: AppSettings) {
    fun accepts(mime: String, relativePath: String?, dateTaken: Long): Boolean {
        val isVideo = mime.startsWith("video/")
        if (isVideo && !s.includeVideos) return false
        if (!isVideo && !s.includePhotos) return false
        if (dateTaken < s.uploadSince) return false
        val path = relativePath ?: return s.allFolders
        // Never re-upload what reverse sync wrote.
        if (path.startsWith(MediaWriter.RELATIVE_PATH, ignoreCase = true)) return false
        if (s.allFolders) return true
        return s.folders.any { path.startsWith(it, ignoreCase = true) }
    }
}

