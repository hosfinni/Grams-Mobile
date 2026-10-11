package app.grams.telegram

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Shared JSON configuration for everything that talks to Telegram. */
val TelegramJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
}

@Serializable
data class TgResponse<T>(
    val ok: Boolean,
    val result: T? = null,
    val description: String? = null,
    @SerialName("error_code") val errorCode: Int? = null,
    val parameters: TgResponseParameters? = null,
)

@Serializable
data class TgResponseParameters(
    @SerialName("migrate_to_chat_id") val migrateToChatId: Long? = null,
    @SerialName("retry_after") val retryAfter: Int? = null,
)

@Serializable
data class TgUser(
    val id: Long,
    @SerialName("is_bot") val isBot: Boolean = false,
    @SerialName("first_name") val firstName: String = "",
    @SerialName("last_name") val lastName: String? = null,
    val username: String? = null,
    @SerialName("can_join_groups") val canJoinGroups: Boolean? = null,
    @SerialName("can_read_all_group_messages") val canReadAllGroupMessages: Boolean? = null,
)

@Serializable
data class TgChat(
    val id: Long,
    val type: String = "",
    val title: String? = null,
    val username: String? = null,
    @SerialName("first_name") val firstName: String? = null,
    @SerialName("is_forum") val isForum: Boolean? = null,
    // Only present in getChat responses.
    @SerialName("pinned_message") val pinnedMessage: TgMessage? = null,
) {
    val isGroup: Boolean get() = type == "group" || type == "supergroup"
    val displayTitle: String get() = title ?: username?.let { "@$it" } ?: firstName ?: id.toString()
}

@Serializable
data class TgMessage(
    @SerialName("message_id") val messageId: Long,
    val date: Long = 0,
    val chat: TgChat,
    val from: TgUser? = null,
    val text: String? = null,
    val caption: String? = null,
    val document: TgDocument? = null,
    val photo: List<TgPhotoSize>? = null,
    val video: TgVideo? = null,
    @SerialName("new_chat_members") val newChatMembers: List<TgUser>? = null,
    @SerialName("migrate_to_chat_id") val migrateToChatId: Long? = null,
)

@Serializable
data class TgDocument(
    @SerialName("file_id") val fileId: String,
    @SerialName("file_unique_id") val fileUniqueId: String,
    val thumbnail: TgPhotoSize? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("file_size") val fileSize: Long? = null,
)

@Serializable
data class TgPhotoSize(
    @SerialName("file_id") val fileId: String,
    @SerialName("file_unique_id") val fileUniqueId: String,
    val width: Int = 0,
    val height: Int = 0,
    @SerialName("file_size") val fileSize: Long? = null,
)

@Serializable
data class TgVideo(
    @SerialName("file_id") val fileId: String,
    @SerialName("file_unique_id") val fileUniqueId: String,
    val width: Int = 0,
    val height: Int = 0,
    val duration: Int = 0,
    val thumbnail: TgPhotoSize? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("file_size") val fileSize: Long? = null,
)

@Serializable
data class TgFile(
    @SerialName("file_id") val fileId: String,
    @SerialName("file_unique_id") val fileUniqueId: String,
    @SerialName("file_size") val fileSize: Long? = null,
    @SerialName("file_path") val filePath: String? = null,
)

@Serializable
data class TgUpdate(
    @SerialName("update_id") val updateId: Long,
    val message: TgMessage? = null,
    @SerialName("my_chat_member") val myChatMember: TgChatMemberUpdated? = null,
)

@Serializable
data class TgChatMemberUpdated(
    val chat: TgChat,
    val from: TgUser,
    val date: Long = 0,
    @SerialName("new_chat_member") val newChatMember: TgChatMember,
)

@Serializable
data class TgChatMember(
    val status: String,
    val user: TgUser,
    @SerialName("can_pin_messages") val canPinMessages: Boolean? = null,
    @SerialName("can_delete_messages") val canDeleteMessages: Boolean? = null,
    @SerialName("can_send_messages") val canSendMessages: Boolean? = null,
    @SerialName("can_send_documents") val canSendDocuments: Boolean? = null,
) {
    val isAdmin: Boolean get() = status == "administrator" || status == "creator"
    val isPresent: Boolean get() = status != "left" && status != "kicked"
}

@Serializable
data class InputMediaDocument(
    val type: String = "document",
    val media: String,
    val caption: String? = null,
    @SerialName("disable_content_type_detection") val disableContentTypeDetection: Boolean = true,
)
