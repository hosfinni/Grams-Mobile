package app.grams.ui.sync

import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.grams.AppContainer
import app.grams.data.db.CloudStats
import app.grams.data.db.LocalState
import app.grams.data.db.LogEntity
import app.grams.data.settings.Keys
import app.grams.data.settings.ReverseMode
import app.grams.media.MediaFolder
import app.grams.sync.SyncState
import app.grams.sync.SyncTrigger
import app.grams.ui.gallery.QueueCounts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SyncViewModel(private val container: AppContainer) : ViewModel() {

    val state: StateFlow<SyncState> = container.engine.state

    val logs: StateFlow<List<LogEntity>> = container.db.log().observeRecent(40)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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

    private val _folders = MutableStateFlow<List<MediaFolder>?>(null)
    val folders: StateFlow<List<MediaFolder>?> = _folders.asStateFlow()

    fun loadFolders() {
        viewModelScope.launch {
            _folders.value = runCatching { container.scanner.folders() }.getOrDefault(emptyList())
        }
    }

    /** Writes a setting, then re-plans background work around it. */
    fun <T> set(key: Preferences.Key<T>, value: T, rescan: Boolean = false) {
        container.appScope.launch {
            container.settings.set(key, value)
            if (rescan) container.engine.filtersChanged()
            val updated = container.settings.snapshot()
            container.scheduler.ensureScheduled(updated)
            container.scheduler.requestSync(SyncTrigger.SETTINGS)
        }
    }

    fun setReverseMode(mode: ReverseMode) = set(Keys.REVERSE_MODE, mode.name)

    fun setFolders(all: Boolean, folders: Set<String>) {
        container.appScope.launch {
            container.settings.edit {
                it[Keys.ALL_FOLDERS] = all
                it[Keys.FOLDERS] = folders
            }
            container.engine.filtersChanged()
            container.scheduler.requestSync(SyncTrigger.SETTINGS)
        }
    }

    fun setBackupSince(everything: Boolean) = set(Keys.UPLOAD_SINCE, if (everything) 0L else System.currentTimeMillis(), rescan = true)

    fun syncNow() {
        container.appScope.launch {
            if (container.settings.snapshot().paused) container.settings.set(Keys.PAUSED, false)
            container.scheduler.requestSync(SyncTrigger.MANUAL)
        }
    }

    fun setPaused(paused: Boolean) = set(Keys.PAUSED, paused)

    fun retryFailed() {
        container.appScope.launch {
            container.engine.retryFailed()
            container.scheduler.requestSync(SyncTrigger.MANUAL)
        }
    }

    fun clearLog() {
        viewModelScope.launch { container.db.log().clear() }
    }
}
