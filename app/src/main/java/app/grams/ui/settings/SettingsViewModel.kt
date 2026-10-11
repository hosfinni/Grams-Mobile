package app.grams.ui.settings

import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.grams.AppContainer
import app.grams.data.db.CloudStats
import app.grams.data.settings.Keys
import app.grams.sync.SyncTrigger
import app.grams.telegram.TelegramApiException
import app.grams.telegram.TelegramNetworkException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CacheInfo(val bytes: Long = 0, val count: Int = 0)

sealed interface ConnectionCheck {
    data object Idle : ConnectionCheck
    data object Running : ConnectionCheck
    data class Done(val ok: Boolean, val lines: List<Pair<String, Boolean>>) : ConnectionCheck
}

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val stats: StateFlow<CloudStats> = container.db.cloud().observeStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CloudStats(0, 0, 0, 0))

    private val _cache = MutableStateFlow(CacheInfo())
    val cache: StateFlow<CacheInfo> = _cache.asStateFlow()

    private val _check = MutableStateFlow<ConnectionCheck>(ConnectionCheck.Idle)
    val check: StateFlow<ConnectionCheck> = _check.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init {
        refreshCache()
    }

    fun refreshCache() {
        viewModelScope.launch { _cache.value = CacheInfo(container.previews.sizeBytes(), container.previews.count()) }
    }

    fun <T> set(key: Preferences.Key<T>, value: T) {
        viewModelScope.launch { container.settings.set(key, value) }
    }

    fun clearPreviews(onDone: () -> Unit) {
        viewModelScope.launch {
            container.previews.clear()
            container.imageLoader.memoryCache?.clear()
            refreshCache()
            onDone()
        }
    }

    fun setApiBaseUrl(url: String) {
        viewModelScope.launch {
            container.settings.set(Keys.API_BASE_URL, url.trim().trimEnd('/'))
            container.scheduler.requestSync(SyncTrigger.SETTINGS)
        }
    }

    fun checkConnection() {
        _check.value = ConnectionCheck.Running
        viewModelScope.launch {
            val s = container.settings.snapshot()
            val lines = ArrayList<Pair<String, Boolean>>()
            try {
                val me = container.api.getMe()
                lines += "Bot @${me.username} answers" to true
                val chatId = s.chatId ?: error("No group")
                val chat = container.api.getChat(chatId)
                lines += "Group “${chat.displayTitle}” reachable" to true
                val member = container.api.getChatMember(chat.id, me.id)
                lines += "Bot is ${if (member.isAdmin) "an admin" else "a member"}" to member.isPresent
                lines += "Can pin the library index" to (member.status == "creator" || member.canPinMessages == true)
                lines += "Can delete messages" to (member.status == "creator" || member.canDeleteMessages == true)
                val pinned = chat.pinnedMessage?.document?.fileName?.startsWith("grams-library") == true
                lines += (if (pinned) "Library index is pinned" else "Library index not pinned yet") to pinned
            } catch (e: TelegramApiException) {
                lines += e.description to false
                e.migrateToChatId?.let { container.settings.set(Keys.CHAT_ID, it) }
            } catch (e: TelegramNetworkException) {
                lines += "Couldn't reach Telegram" to false
            } catch (e: Exception) {
                lines += (e.message ?: "Unknown error") to false
            }
            _check.value = ConnectionCheck.Done(lines.all { it.second }, lines)
        }
    }

    fun republishIndex(onDone: (Boolean) -> Unit) {
        _busy.value = true
        viewModelScope.launch {
            val ok = try {
                container.index.markDirty()
                container.index.publish()
                true
            } catch (e: Exception) {
                false
            }
            _busy.value = false
            onDone(ok)
        }
    }

    fun disconnect(onDone: () -> Unit) {
        _busy.value = true
        container.appScope.launch {
            container.disconnect()
            _busy.value = false
            viewModelScope.launch { onDone() }
        }
    }
}
