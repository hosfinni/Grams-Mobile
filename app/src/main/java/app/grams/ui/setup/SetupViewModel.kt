package app.grams.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.grams.AppContainer
import app.grams.data.settings.AppSettings
import app.grams.data.settings.Keys
import app.grams.data.settings.ReverseMode
import app.grams.manifest.ManifestCodec
import app.grams.sync.SyncTrigger
import app.grams.telegram.TelegramApi
import app.grams.telegram.TelegramApiException
import app.grams.telegram.TelegramEndpoint
import app.grams.telegram.TelegramNetworkException
import app.grams.telegram.TgChat
import app.grams.telegram.TgUser
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SetupStep { WELCOME, BOT, GROUP, ACCESS, PREFERENCES }

data class GroupCheck(
    val chat: TgChat,
    val botIsMember: Boolean,
    val botIsAdmin: Boolean,
    val canPin: Boolean,
    val canDelete: Boolean,
    val existingItems: Int?,
) {
    val ready: Boolean get() = botIsMember
}

data class SetupState(
    val step: SetupStep = SetupStep.WELCOME,
    val token: String = "",
    val baseUrl: String = TelegramEndpoint.OFFICIAL_BASE_URL,
    val verifying: Boolean = false,
    val bot: TgUser? = null,
    val tokenError: String? = null,
    val detected: List<TgChat> = emptyList(),
    val listening: Boolean = false,
    val manualChatId: String = "",
    val checking: Boolean = false,
    val check: GroupCheck? = null,
    val groupError: String? = null,
    val uploadEnabled: Boolean = true,
    val backupEverything: Boolean = true,
    val reverseMode: ReverseMode = ReverseMode.PREVIEWS,
    val instantUpload: Boolean = true,
    val finishing: Boolean = false,
    val finishError: String? = null,
)

class SetupViewModel(private val container: AppContainer, initial: AppSettings) : ViewModel() {

    private val _state = MutableStateFlow(SetupState(baseUrl = initial.apiBaseUrl))
    val state: StateFlow<SetupState> = _state.asStateFlow()

    private var listenJob: Job? = null
    private var updatesOffset: Long? = null

    private fun api(): TelegramApi {
        val s = _state.value
        return container.apiFor(s.token.trim(), s.baseUrl)
    }

    fun go(step: SetupStep) {
        _state.update { it.copy(step = step) }
        if (step == SetupStep.GROUP) startListening() else stopListening()
    }

    fun back() {
        val prev = SetupStep.entries.getOrNull(_state.value.step.ordinal - 1) ?: return
        go(prev)
    }

    // region Bot

    fun setToken(value: String) = _state.update { it.copy(token = value.trim(), tokenError = null, bot = null) }

    fun setBaseUrl(value: String) = _state.update { it.copy(baseUrl = value, tokenError = null, bot = null) }

    fun verifyToken() {
        val token = _state.value.token
        if (!TOKEN.matches(token)) {
            _state.update { it.copy(tokenError = "That doesn't look like a bot token. It should look like 123456789:AA…") }
            return
        }
        _state.update { it.copy(verifying = true, tokenError = null) }
        viewModelScope.launch {
            try {
                val me = api().getMe()
                if (!me.isBot) throw TelegramApiException(400, "This token doesn't belong to a bot")
                _state.update { it.copy(bot = me, verifying = false) }
            } catch (e: TelegramApiException) {
                val message = if (e.isUnauthorized) "Telegram rejected this token. Copy it again from @BotFather." else e.description
                _state.update { it.copy(verifying = false, tokenError = message) }
            } catch (e: TelegramNetworkException) {
                _state.update { it.copy(verifying = false, tokenError = "Couldn't reach Telegram. Check your connection.") }
            }
        }
    }

    // endregion

    // region Group

    /** Polls getUpdates so a group shows up as soon as the bot is added to it. */
    private fun startListening() {
        if (listenJob?.isActive == true || _state.value.bot == null) return
        _state.update { it.copy(listening = true) }
        listenJob = viewModelScope.launch {
            while (isActive) {
                try {
                    val updates = api().getUpdates(updatesOffset, timeoutSeconds = 0)
                    if (updates.isNotEmpty()) updatesOffset = updates.maxOf { it.updateId } + 1
                    val chats = updates.mapNotNull { u ->
                        val fromMember = u.myChatMember?.takeIf { it.newChatMember.isPresent }?.chat
                        fromMember ?: u.message?.chat
                    }.filter { it.isGroup }
                    if (chats.isNotEmpty()) {
                        _state.update { s ->
                            val merged = (chats + s.detected).distinctBy { it.id }
                            s.copy(detected = merged)
                        }
                        if (_state.value.check == null && _state.value.detected.size == 1) {
                            checkGroup(_state.value.detected.first().id)
                        }
                    }
                } catch (e: TelegramApiException) {
                    if (e.code == 409) {
                        // A webhook is set on this bot; getUpdates is unavailable. Manual id still works.
                        _state.update { it.copy(groupError = "This bot has a webhook set, so groups can't be detected automatically. Enter the group id below.") }
                        break
                    }
                } catch (e: Exception) {
                    // Keep polling quietly; the user may be switching apps.
                }
                delay(2_500)
            }
            _state.update { it.copy(listening = false) }
        }
    }

    private fun stopListening() {
        listenJob?.cancel()
        listenJob = null
        _state.update { it.copy(listening = false) }
    }

    fun setManualChatId(value: String) = _state.update { it.copy(manualChatId = value.trim(), groupError = null) }

    fun checkManual() {
        val id = _state.value.manualChatId.toLongOrNull()
        if (id == null) {
            _state.update { it.copy(groupError = "Group ids are numbers, usually starting with -100") }
            return
        }
        checkGroup(id)
    }

    fun checkGroup(chatId: Long) {
        val bot = _state.value.bot ?: return
        _state.update { it.copy(checking = true, groupError = null) }
        viewModelScope.launch {
            val api = api()
            try {
                var chat = api.getChat(chatId)
                val member = api.getChatMember(chat.id, bot.id)
                // Count the items of an existing library so the user knows what they're joining.
                val pinned = chat.pinnedMessage?.document?.takeIf { it.fileName?.startsWith("grams-library") == true }
                val existing = pinned?.let { doc ->
                    runCatching { ManifestCodec.decode(api.downloadBytes(doc.fileId)).items.count { !it.isDeleted } }.getOrNull()
                }
                if (!chat.isGroup) {
                    _state.update { it.copy(checking = false, groupError = "That chat isn't a group. Grams needs a group (it can be just you and the bot).") }
                    return@launch
                }
                chat = chat.copy(pinnedMessage = null)
                _state.update {
                    it.copy(
                        checking = false,
                        check = GroupCheck(
                            chat = chat,
                            botIsMember = member.isPresent,
                            botIsAdmin = member.isAdmin,
                            canPin = member.status == "creator" || member.canPinMessages == true,
                            canDelete = member.status == "creator" || member.canDeleteMessages == true,
                            existingItems = existing,
                        ),
                        reverseMode = if ((existing ?: 0) > 0) ReverseMode.PREVIEWS else it.reverseMode,
                    )
                }
            } catch (e: TelegramApiException) {
                val migrated = e.migrateToChatId
                if (migrated != null) {
                    checkGroup(migrated)
                    return@launch
                }
                _state.update {
                    it.copy(
                        checking = false,
                        groupError = if (e.isChatUnavailable) "The bot isn't in that group yet. Add it first." else e.description,
                    )
                }
            } catch (e: TelegramNetworkException) {
                _state.update { it.copy(checking = false, groupError = "Couldn't reach Telegram. Check your connection.") }
            }
        }
    }

    fun clearCheck() = _state.update { it.copy(check = null) }

    // endregion

    // region Preferences

    fun setUploadEnabled(value: Boolean) = _state.update { it.copy(uploadEnabled = value) }
    fun setBackupEverything(value: Boolean) = _state.update { it.copy(backupEverything = value) }
    fun setReverseMode(value: ReverseMode) = _state.update { it.copy(reverseMode = value) }
    fun setInstant(value: Boolean) = _state.update { it.copy(instantUpload = value) }

    fun finish() {
        val s = _state.value
        val bot = s.bot ?: return
        val chat = s.check?.chat ?: return
        _state.update { it.copy(finishing = true, finishError = null) }
        viewModelScope.launch {
            try {
                container.secrets.saveToken(s.token)
                container.settings.edit {
                    it[Keys.BOT_ID] = bot.id
                    it[Keys.BOT_NAME] = bot.firstName
                    bot.username?.let { u -> it[Keys.BOT_USERNAME] = u }
                    it[Keys.CHAT_ID] = chat.id
                    it[Keys.CHAT_TITLE] = chat.displayTitle
                    it[Keys.API_BASE_URL] = s.baseUrl.trim().trimEnd('/').ifEmpty { TelegramEndpoint.OFFICIAL_BASE_URL }
                    it[Keys.UPLOAD_ENABLED] = s.uploadEnabled
                    it[Keys.INSTANT_UPLOAD] = s.instantUpload
                    it[Keys.UPLOAD_SINCE] = if (s.backupEverything) 0L else System.currentTimeMillis()
                    it[Keys.REVERSE_MODE] = s.reverseMode.name
                    it.remove(Keys.LAST_GENERATION)
                    it.remove(Keys.MEDIA_STORE_VERSION)
                    it[Keys.ONBOARDED] = true
                }
                val settings = container.settings.snapshot()
                runCatching {
                    api().sendMessage(chat.id, "Grams is now syncing ${settings.deviceName} with this group.")
                }
                container.scheduler.ensureScheduled(settings)
                container.scheduler.requestSync(SyncTrigger.MANUAL)
                // The activity-scoped view model survives a later "disconnect"; start fresh then.
                stopListening()
                updatesOffset = null
                _state.value = SetupState(baseUrl = settings.apiBaseUrl)
            } catch (e: Exception) {
                _state.update { it.copy(finishing = false, finishError = e.message ?: "Something went wrong") }
            }
        }
    }

    // endregion

    override fun onCleared() {
        stopListening()
    }

    private companion object {
        val TOKEN = Regex("""^\d{5,}:[A-Za-z0-9_-]{30,}$""")
    }
}
