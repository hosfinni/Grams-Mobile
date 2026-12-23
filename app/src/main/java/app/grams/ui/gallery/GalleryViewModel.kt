package app.grams.ui.gallery

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.grams.AppContainer
import app.grams.data.db.GalleryRow
import app.grams.data.db.GalleryStatus
import app.grams.data.db.LocalState
import app.grams.data.db.PhotoFolder
import app.grams.data.settings.ReverseMode
import app.grams.sync.SyncState
import app.grams.sync.SyncTrigger
import app.grams.ui.common.Format
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GalleryFilter(val label: String) {
    ALL("All"),
    DEVICE("On device"),
    CLOUD("Cloud only"),
    VIDEOS("Videos"),
}

sealed interface GalleryEntry {
    val key: String

    data class Header(override val key: String, val title: String, val count: Int) : GalleryEntry

    /** [index] points into [GalleryContent.rows], the list the viewer pages through. */
    data class Tile(val row: GalleryRow, val index: Int) : GalleryEntry {
        override val key: String get() = row.rowKey
    }
}

data class GalleryContent(
    val rows: List<GalleryRow> = emptyList(),
    val entries: List<GalleryEntry> = emptyList(),
    val totalUnfiltered: Int = 0,
    val videos: Int = 0,
    val bytes: Long = 0,
    val loaded: Boolean = false,
)

data class QueueCounts(val pending: Int = 0, val failed: Int = 0, val uploading: Int = 0)

class GalleryViewModel(private val container: AppContainer) : ViewModel() {

    private val _filter = MutableStateFlow(GalleryFilter.ALL)
    val filter: StateFlow<GalleryFilter> = _filter.asStateFlow()

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val syncState: StateFlow<SyncState> = container.engine.state

    private val folders = container.db.folders()
    val folderList = folders.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun createFolder(name: String, locked: Boolean): PhotoFolder? {
        val folder = PhotoFolder(name = name.trim(), locked = locked)
        val id = folders.create(folder)
        return if (id > 0) folder.copy(id = id) else null
    }

    suspend fun move(rows: List<GalleryRow>, from: PhotoFolder?, to: PhotoFolder?): Int {
        val moved = folders.move(rows, from?.id, to?.id)
        clearSelection()
        return moved
    }

    suspend fun deleteEmpty(folder: PhotoFolder) = folders.deleteEmpty(folder.id) > 0

    val queue: StateFlow<QueueCounts> = container.db.local().observeCounts()
        .map { counts ->
            val byState = counts.associate { it.state to it.count }
            QueueCounts(
                pending = byState[LocalState.PENDING] ?: 0,
                failed = byState[LocalState.FAILED] ?: 0,
                uploading = byState[LocalState.UPLOADING] ?: 0,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QueueCounts())

    private val showOtherDevices = container.settings.settings.map { it.reverseMode != ReverseMode.OFF }.distinctUntilChanged()

    fun content(folderId: Long?): Flow<GalleryContent> = combine(
        container.db.cloud().observeGallery(folderId),
        _filter,
        showOtherDevices,
    ) { everything, filter, showRemote ->
        // With reverse sync off, items that only exist in the cloud (from other phones) stay hidden.
        val all = if (showRemote || folderId != null) everything else everything.filter { it.status != GalleryStatus.CLOUD || it.wasOnDevice }
        val rows = if (filter == GalleryFilter.ALL) all else all.filter { row ->
            when (filter) {
                GalleryFilter.ALL -> true
                GalleryFilter.DEVICE -> row.isOnDevice
                GalleryFilter.CLOUD -> row.status == GalleryStatus.CLOUD
                GalleryFilter.VIDEOS -> row.isVideo
            }
        }
        GalleryContent(
            rows = rows, entries = sectioned(rows), totalUnfiltered = all.size,
            videos = all.count { it.isVideo }, bytes = all.sumOf { it.size }, loaded = true,
        )
    }
        .flowOn(Dispatchers.Default)

    fun checkLocalCopy(row: GalleryRow) {
        if (row.cloudId != null) viewModelScope.launch { container.engine.checkLocalCopy(row) }
    }

    fun setFilter(filter: GalleryFilter) {
        _filter.value = filter
        clearSelection()
    }

    fun toggleSelection(key: String) {
        _selection.update { if (key in it) it - key else it + key }
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    fun selectAll(rows: List<GalleryRow>) {
        _selection.value = rows.map { it.rowKey }.toSet()
    }

    /** Pull-to-refresh: fetch the latest library index now, then let a full sync run behind it. */
    fun refresh(onError: (String) -> Unit) {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch {
            try {
                container.index.pull()
            } catch (e: Exception) {
                onError(e.message ?: "Couldn't reach Telegram")
            } finally {
                _refreshing.value = false
                container.scheduler.requestSync(SyncTrigger.MANUAL)
            }
        }
    }

    /** Queues originals for the selected cloud-only items. Returns how many were queued. */
    fun downloadSelected(rows: List<GalleryRow>): Int {
        val ids = rows
            .filter { it.rowKey in _selection.value && it.status == GalleryStatus.CLOUD }
            .mapNotNull { it.cloudId }
        download(ids)
        clearSelection()
        return ids.size
    }

    fun download(ids: List<String>) {
        if (ids.isEmpty()) return
        container.appScope.launch {
            container.engine.requestDownloads(ids)
            container.scheduler.requestSync(SyncTrigger.MANUAL)
        }
    }

    private val _deletion = MutableStateFlow<List<GalleryRow>>(emptyList())
    val deletion = _deletion.asStateFlow()
    private val _deleting = MutableStateFlow(false)
    val deleting = _deleting.asStateFlow()
    private val _localDeleteRequest = MutableStateFlow<List<Uri>>(emptyList())
    val localDeleteRequest = _localDeleteRequest.asStateFlow()
    private val _deleteResult = MutableStateFlow<String?>(null)
    val deleteResult = _deleteResult.asStateFlow()
    private var localConsent: CompletableDeferred<Boolean>? = null

    fun requestDeletion(rows: List<GalleryRow>) {
        if (!_deleting.value) _deletion.value = rows.distinctBy { it.rowKey }
    }

    fun dismissDeletion() { if (!_deleting.value) _deletion.value = emptyList() }
    fun dismissDeleteResult() { _deleteResult.value = null }
    fun localRequestLaunched() { _localDeleteRequest.value = emptyList() }
    fun localDeletionResult(approved: Boolean) { localConsent?.complete(approved) }
    fun localDeletionFailed(message: String) {
        localConsent?.completeExceptionally(IllegalStateException("Couldn't ask Android to delete the files: $message"))
    }

    fun confirmDeletion() {
        if (_deleting.value || _deletion.value.isEmpty()) return
        val rows = _deletion.value
        _deleteResult.value = null
        _deleting.value = true
        viewModelScope.launch {
            try {
                _deleteResult.value = container.engine.deletePhotos(rows) { uris ->
                    val consent = CompletableDeferred<Boolean>()
                    localConsent = consent
                    _localDeleteRequest.value = uris
                    consent.await()
                }
                for (id in rows.mapNotNull { it.cloudId }) {
                    if (container.db.cloud().get(id)?.deletedAt != null) container.originals.remove(id)
                }
                clearSelection()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _deleteResult.value = "Deletion could not finish: ${e.message ?: "Please try again"}"
            } finally {
                localConsent = null
                _localDeleteRequest.value = emptyList()
                _deletion.value = emptyList()
                _deleting.value = false
                // Deletion makes the current sync yield after its active transfer. Resume the backlog.
                container.scheduler.requestSync(SyncTrigger.MANUAL)
            }
        }
    }

    fun retryFailed() {
        container.appScope.launch {
            container.engine.retryFailed()
            container.scheduler.requestSync(SyncTrigger.MANUAL)
        }
    }

    suspend fun cloudItem(id: String) = container.db.cloud().get(id)

    private fun sectioned(rows: List<GalleryRow>): List<GalleryEntry> {
        if (rows.isEmpty()) return emptyList()
        val out = ArrayList<GalleryEntry>(rows.size + 24)
        val calendar = Calendar.getInstance()
        var currentKey = Int.MIN_VALUE
        var headerIndex = -1
        var count = 0
        rows.forEachIndexed { index, row ->
            calendar.timeInMillis = row.takenAt
            val key = calendar.get(Calendar.YEAR) * 12 + calendar.get(Calendar.MONTH)
            if (key != currentKey) {
                if (headerIndex >= 0) {
                    val h = out[headerIndex] as GalleryEntry.Header
                    out[headerIndex] = h.copy(count = count)
                }
                currentKey = key
                count = 0
                headerIndex = out.size
                out += GalleryEntry.Header("h$key", Format.monthHeader(row.takenAt), 0)
            }
            out += GalleryEntry.Tile(row, index)
            count++
        }
        if (headerIndex >= 0) {
            val h = out[headerIndex] as GalleryEntry.Header
            out[headerIndex] = h.copy(count = count)
        }
        return out
    }
}

