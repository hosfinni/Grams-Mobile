package app.grams.ui.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.grams.AppContainer
import app.grams.data.db.CloudStats
import app.grams.data.db.GalleryRow
import app.grams.data.db.GalleryStatus
import app.grams.data.db.LocalState
import app.grams.data.settings.ReverseMode
import app.grams.sync.SyncState
import app.grams.sync.SyncTrigger
import app.grams.ui.common.Format
import kotlinx.coroutines.Dispatchers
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

    val stats: StateFlow<CloudStats> = container.db.cloud().observeStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CloudStats(0, 0, 0, 0))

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

    val content: StateFlow<GalleryContent> = combine(
        container.db.cloud().observeGallery(),
        _filter,
        showOtherDevices,
    ) { everything, filter, showRemote ->
        // With reverse sync off, items that only exist in the cloud (from other phones) stay hidden.
        val all = if (showRemote) everything else everything.filter { it.status != GalleryStatus.CLOUD }
        val rows = all.filter { row ->
            when (filter) {
                GalleryFilter.ALL -> true
                GalleryFilter.DEVICE -> row.isOnDevice
                GalleryFilter.CLOUD -> row.status == GalleryStatus.CLOUD
                GalleryFilter.VIDEOS -> row.isVideo
            }
        }
        GalleryContent(rows = rows, entries = sectioned(rows), totalUnfiltered = all.size, loaded = true)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GalleryContent())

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

    fun selectAll() {
        _selection.value = content.value.rows.map { it.rowKey }.toSet()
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

    private fun selectedCloudIds(): List<String> {
        val keys = _selection.value
        return content.value.rows.filter { it.rowKey in keys }.mapNotNull { it.cloudId }
    }

    /** Queues originals for the selected cloud-only items. Returns how many were queued. */
    fun downloadSelected(): Int {
        val ids = content.value.rows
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

    fun removeSelectedFromCloud(onDone: (Int) -> Unit) {
        val ids = selectedCloudIds()
        clearSelection()
        removeFromCloud(ids, onDone)
    }

    fun removeFromCloud(ids: List<String>, onDone: (Int) -> Unit) {
        if (ids.isEmpty()) return
        container.appScope.launch {
            val result = runCatching { container.engine.removeFromCloud(ids) }
            viewModelScope.launch { onDone(if (result.isSuccess) ids.size else -1) }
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
        var currentKey = Int.MIN_VALUE
        var headerIndex = -1
        var count = 0
        rows.forEachIndexed { index, row ->
            val key = Format.monthKey(row.takenAt)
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
