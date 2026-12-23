package app.grams.telegram

import java.io.IOException

sealed class TelegramException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The request never got a usable answer: offline, DNS, TLS, timeouts, 5xx after retries. */
class TelegramNetworkException(cause: Throwable) :
    // Transport messages may include a request URL containing the bot token.
    TelegramException("Couldn’t reach Telegram", cause)

/** Telegram answered with ok=false. */
class TelegramApiException(
    val code: Int,
    val description: String,
    val migrateToChatId: Long? = null,
    val retryAfterSeconds: Int? = null,
) : TelegramException("Telegram $code: $description") {

    private val lower = description.lowercase()

    val isUnauthorized: Boolean get() = code == 401
    val isFloodWait: Boolean get() = code == 429
    val isChatMigrated: Boolean get() = migrateToChatId != null
    val isChatUnavailable: Boolean
        get() = code == 403 || "chat not found" in lower || "bot was kicked" in lower || "not a member" in lower
    val isMessageGone: Boolean
        get() = "message to edit not found" in lower || "message to delete not found" in lower ||
            "message can't be edited" in lower || "message_id_invalid" in lower || "message not found" in lower
    val isFileTooBig: Boolean get() = code == 413 || "too big" in lower || "too large" in lower

    /** Errors that will not go away by retrying the same request. */
    val isPermanentForItem: Boolean get() = isFileTooBig || (code == 400 && !isChatMigrated && !isChatUnavailable)

    /** Errors that make every further request pointless until the user fixes the setup. */
    val isSetupBroken: Boolean get() = isUnauthorized || isChatUnavailable
}

/** Raised when an upload source changed size or vanished mid-transfer. */
class SourceChangedException(message: String) : IOException(message)
