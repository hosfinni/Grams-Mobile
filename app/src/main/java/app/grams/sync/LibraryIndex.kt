package app.grams.sync

import androidx.room.withTransaction
import app.grams.data.db.CloudItemEntity
import app.grams.data.db.GramsDatabase
import app.grams.data.db.LocalState
import app.grams.data.settings.Keys
import app.grams.data.settings.SettingsStore
import app.grams.manifest.Manifest
import app.grams.manifest.ManifestCodec
import app.grams.manifest.ManifestItem
import app.grams.manifest.ManifestMerge
import app.grams.telegram.ByteArraySource
import app.grams.telegram.TelegramApi
import app.grams.telegram.TelegramApiException
import app.grams.telegram.TgMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Keeps the local cloud catalogue and the pinned library index in the group in agreement.
 *
 * Writes are read-merge-write with last-writer-wins per entry. If two devices publish at the
 * same moment one write can shadow the other; [isConverged] lets the engine notice that and
 * publish again, so the union always wins eventually.
 */
class LibraryIndex(
    private val api: TelegramApi,
    private val db: GramsDatabase,
    private val settings: SettingsStore,
    private val log: SyncLog,
) {
    private val mutex = Mutex()

    private var cached: Manifest? = null
    private var cachedUniqueId: String? = null

    /** Records that the local catalogue changed and the pinned index must be rewritten. */
    suspend fun markDirty() {
        settings.set(Keys.INDEX_DIRTY, true)
    }

    suspend fun isDirty(): Boolean = settings.snapshot().indexDirty

    private suspend fun markClean() {
        settings.edit {
            it[Keys.INDEX_DIRTY] = false
            it[Keys.LAST_INDEX_PUBLISH] = System.currentTimeMillis()
        }
    }

    fun forget() {
        cached = null
        cachedUniqueId = null
    }

    private class Remote(
        val message: TgMessage?,
        val manifest: Manifest?,
        /** The index exists but another pinned message hides it from new devices. */
        val shadowed: Boolean,
    )

    /** Fetches the index if it changed and folds it into the local catalogue. */
    suspend fun pull(): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val remote = readRemote(needItems = false)
            // A newer pinned message hides the index from new devices: re-post it on top.
            if (remote.shadowed) publishLocked()
        }
    }

    suspend fun publish(): Boolean = mutex.withLock { publishLocked() }

    /** True when the remote index already contains everything this device knows. */
    suspend fun isConverged(): Boolean = mutex.withLock {
        val remote = readRemote(needItems = true)
        val local = db.cloud().all().map { it.toManifestItem() }
        !ManifestMerge.merge(remote.manifest?.items.orEmpty(), local).remoteChanged
    }

    private suspend fun readRemote(needItems: Boolean): Remote {
        val s = settings.snapshot()
        val chatId = s.chatId ?: error("No group linked")
        val chat = api.getChat(chatId)
        var message = chat.pinnedMessage?.takeIf { it.isIndex(s.botId) }
        var shadowed = false
        val knownId = s.manifestMessageId
        if (message == null && knownId != null) {
            // Our index exists but isn't the latest pin. Re-read it through a caption edit.
            message = try {
                api.editMessageCaption(chatId, knownId, captionFor(s.manifestRev, null, s.deviceName, checked = true))
                    .takeIf { it.isIndex(s.botId) }
            } catch (e: TelegramApiException) {
                if (e.isSetupBroken) throw e
                null
            }
            shadowed = message != null && chat.pinnedMessage != null
            val found = message
            if (found != null && chat.pinnedMessage == null) {
                // Someone unpinned it; pin it again so other devices can find it.
                runCatching { api.pinChatMessage(chatId, found.messageId) }
            }
        }
        settings.set(Keys.LAST_MANIFEST_PULL, System.currentTimeMillis())
        val indexMessage: TgMessage = message ?: return Remote(null, null, false)
        val doc = indexMessage.document ?: return Remote(null, null, false)

        // If the local catalogue was wiped, apply the index again even though we've seen this version.
        val alreadyApplied = doc.fileUniqueId == s.manifestUniqueId && db.cloud().count() > 0
        val manifest: Manifest? = (if (doc.fileUniqueId == cachedUniqueId) cached else null)
            ?: if (needItems || !alreadyApplied) {
                ManifestCodec.decode(api.downloadBytes(doc.fileId)).also {
                    cached = it
                    cachedUniqueId = doc.fileUniqueId
                }
            } else {
                null
            }
        if (!alreadyApplied && manifest != null) {
            val changed = applyRemote(manifest.items)
            if (changed > 0) log.info("Library updated: $changed item(s) from other devices")
            val rev = manifest.rev
            settings.edit {
                it[Keys.MANIFEST_MESSAGE_ID] = indexMessage.messageId
                it[Keys.MANIFEST_UNIQUE_ID] = doc.fileUniqueId
                it[Keys.MANIFEST_REV] = rev
            }
        }
        return Remote(indexMessage, manifest, shadowed)
    }

    private suspend fun publishLocked(): Boolean {
        val s = settings.snapshot()
        val chatId = s.chatId ?: return false
        val remote = readRemote(needItems = true)
        val local = db.cloud().all().map { it.toManifestItem() }
        val merge = ManifestMerge.merge(remote.manifest?.items.orEmpty(), local)
        if (merge.localUpdates.isNotEmpty()) applyRemote(merge.localUpdates)

        val needsWrite = merge.remoteChanged || remote.shadowed
        if (!needsWrite || (merge.items.isEmpty() && remote.message == null)) {
            markClean()
            return false
        }

        val now = System.currentTimeMillis()
        val manifest = Manifest(
            rev = max(remote.manifest?.rev ?: 0, s.manifestRev) + 1,
            updatedAt = now,
            updatedBy = s.deviceName,
            items = merge.items.sortedBy { it.takenAt },
        )
        val source = ByteArraySource(Manifest.FILE_NAME, Manifest.MIME, ManifestCodec.encode(manifest))
        val caption = captionFor(manifest.rev, manifest.items, s.deviceName, checked = false)

        val existing = remote.message
        val edited: TgMessage? = if (existing != null && !remote.shadowed) {
            try {
                api.editMessageDocument(chatId, existing.messageId, source, caption)
            } catch (e: TelegramApiException) {
                if (e.isMessageGone) null else throw e
            }
        } else {
            null
        }
        val written: TgMessage = edited ?: sendAndPin(chatId, source, caption, existing)

        cached = manifest
        val uniqueId = written.document?.fileUniqueId
        cachedUniqueId = uniqueId
        val rev = manifest.rev
        settings.edit {
            it[Keys.MANIFEST_MESSAGE_ID] = written.messageId
            if (uniqueId != null) it[Keys.MANIFEST_UNIQUE_ID] = uniqueId
            it[Keys.MANIFEST_REV] = rev
        }
        markClean()
        return true
    }

    private suspend fun sendAndPin(
        chatId: Long,
        source: ByteArraySource,
        caption: String,
        previous: TgMessage?,
    ): TgMessage {
        val sent = api.sendDocument(chatId, source, caption, thumbnailJpeg = null, silent = true)
        try {
            api.pinChatMessage(chatId, sent.messageId)
        } catch (e: TelegramApiException) {
            if (e.isSetupBroken) throw e
            log.warn("Couldn't pin the library index. Give the bot the “Pin messages” admin right so other devices can find your library.")
        }
        if (previous != null) runCatching { api.deleteMessage(chatId, previous.messageId) }
        log.info("Published a new library index")
        return sent
    }

    /** Applies remote winners locally. Returns how many entries changed. */
    private suspend fun applyRemote(items: List<ManifestItem>): Int {
        if (items.isEmpty()) return 0
        return db.withTransaction {
            var changed = 0
            for (batch in items.asSequence().chunked(500)) {
                changed += applyBatch(batch)
            }
            changed
        }
    }

    private suspend fun applyBatch(items: List<ManifestItem>): Int {
        val local = db.cloud().getByIds(items.map { it.id }).associateBy { it.id }
        val updates = ArrayList<CloudItemEntity>()
        for (r in items) {
            val l = local[r.id]
            if (l == null) {
                updates += CloudItemEntity.from(r, localMediaId = null, downloadRequested = false)
            } else {
                val lm = l.toManifestItem()
                if (lm != r && ManifestMerge.winner(lm, r) == r) {
                    updates += CloudItemEntity.from(
                        r,
                        localMediaId = l.localMediaId,
                        downloadRequested = l.downloadRequested && !r.isDeleted,
                        skipAutoDownload = l.skipAutoDownload,
                    )
                }
            }
        }
        if (updates.isEmpty()) return 0
        // Entries whose bytes already exist on this device get linked instead of downloaded.
        val unlinked = updates.filter { it.localMediaId == null }.map { it.id }
        val onDevice = db.local().findBySha(unlinked)
            .filter { it.sha256 != null }
            .associateBy { it.sha256!! }
        val linked = updates.map { u ->
            if (u.localMediaId == null) onDevice[u.id]?.let { u.copy(localMediaId = it.mediaId) } ?: u else u
        }
        db.cloud().upsertAll(linked)
        onDevice.values.filter { it.state != LocalState.SYNCED && it.state != LocalState.DOWNLOADING }.forEach {
            val sha = it.sha256 ?: return@forEach
            db.local().markSynced(it.mediaId, sha, sha)
        }
        return updates.size
    }

    private fun TgMessage.isIndex(botId: Long?): Boolean {
        val name = document?.fileName ?: return false
        if (!name.startsWith("grams-library")) return false
        return botId == null || from == null || from.id == botId
    }

    private fun captionFor(rev: Long, items: List<ManifestItem>?, device: String, checked: Boolean): String {
        val nf = NumberFormat.getIntegerInstance(Locale.US)
        val time = SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date())
        return buildString {
            append("GRAMS · LIBRARY INDEX\n")
            if (items != null) {
                val live = items.filterNot { it.isDeleted }
                append("${nf.format(live.size)} items · ${live.sumOf { it.size }.formatBytes()} · rev $rev\n")
                append("Updated by $device · $time\n")
            } else {
                append("rev $rev · checked by $device · $time\n")
            }
            append("Keep this message pinned so your other devices can find your library.")
        }
    }
}
