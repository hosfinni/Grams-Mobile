package app.grams.telegram

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/** Where to reach the Bot API and with which credentials. */
data class TelegramEndpoint(val baseUrl: String, val token: String) {
    val normalizedBase: String get() = baseUrl.trim().trimEnd('/').ifEmpty { OFFICIAL_BASE_URL }
    val isOfficial: Boolean get() = normalizedBase.equals(OFFICIAL_BASE_URL, ignoreCase = true)

    companion object {
        const val OFFICIAL_BASE_URL = "https://api.telegram.org"
    }
}

/** Something that can be streamed to Telegram more than once (OkHttp may retry). */
interface UploadSource {
    val fileName: String
    val mimeType: String
    val length: Long
    fun open(): InputStream
}

class ByteArraySource(
    override val fileName: String,
    override val mimeType: String,
    private val bytes: ByteArray,
) : UploadSource {
    override val length: Long get() = bytes.size.toLong()
    override fun open(): InputStream = bytes.inputStream()
}

/**
 * Minimal, coroutine-friendly Bot API client. Only the calls Grams needs are implemented.
 * Flood waits (HTTP 429) and transient failures are retried here so callers stay simple.
 */
class TelegramApi(
    private val http: OkHttpClient,
    private val endpoint: suspend () -> TelegramEndpoint,
) {
    /** A client bound to explicit credentials, used while the user is still setting things up. */
    fun withEndpoint(fixed: TelegramEndpoint): TelegramApi = TelegramApi(http) { fixed }

    suspend fun getMe(): TgUser = form("getMe", TgUser.serializer())

    suspend fun getChat(chatId: Long): TgChat =
        form("getChat", TgChat.serializer(), "chat_id" to chatId)

    suspend fun getChatMember(chatId: Long, userId: Long): TgChatMember =
        form("getChatMember", TgChatMember.serializer(), "chat_id" to chatId, "user_id" to userId)

    suspend fun getUpdates(offset: Long?, timeoutSeconds: Int = 0): List<TgUpdate> =
        form(
            "getUpdates",
            ListSerializer(TgUpdate.serializer()),
            "offset" to offset,
            "timeout" to timeoutSeconds,
            "allowed_updates" to """["message","my_chat_member"]""",
        )

    suspend fun pinChatMessage(chatId: Long, messageId: Long): Boolean =
        form(
            "pinChatMessage",
            Boolean.serializer(),
            "chat_id" to chatId,
            "message_id" to messageId,
            "disable_notification" to true,
        )

    suspend fun deleteMessage(chatId: Long, messageId: Long): Boolean =
        form("deleteMessage", Boolean.serializer(), "chat_id" to chatId, "message_id" to messageId)

    suspend fun sendMessage(chatId: Long, text: String): TgMessage =
        form(
            "sendMessage",
            TgMessage.serializer(),
            "chat_id" to chatId,
            "text" to text,
            "disable_notification" to true,
        )

    /** Also the only way a bot can re-read one of its own messages by id: the edit returns it. */
    suspend fun editMessageCaption(chatId: Long, messageId: Long, caption: String): TgMessage =
        form(
            "editMessageCaption",
            TgMessage.serializer(),
            "chat_id" to chatId,
            "message_id" to messageId,
            "caption" to caption,
        )

    suspend fun getFile(fileId: String): TgFile =
        form("getFile", TgFile.serializer(), "file_id" to fileId)

    /**
     * Sends a file as a *document*, which Telegram stores byte-for-byte. Photos sent with
     * sendPhoto are recompressed, so Grams never uses it.
     */
    suspend fun sendDocument(
        chatId: Long,
        source: UploadSource,
        caption: String?,
        thumbnailJpeg: ByteArray?,
        silent: Boolean,
        onProgress: (Long) -> Unit = {},
    ): TgMessage = execute("sendDocument", TgMessage.serializer()) {
        MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.toString())
            .addFormDataPart("disable_content_type_detection", "true")
            .addFormDataPart("disable_notification", silent.toString())
            .apply { if (!caption.isNullOrBlank()) addFormDataPart("caption", caption) }
            .addFormDataPart("document", source.fileName.asciiSafe(), StreamingBody(source, onProgress))
            .apply {
                if (thumbnailJpeg != null) {
                    addFormDataPart("thumbnail", "thumb.jpg", thumbnailJpeg.toRequestBody(JPEG))
                }
            }
            .build()
    }

    /** Replaces the file of an existing document message, keeping its message id (and pin). */
    suspend fun editMessageDocument(
        chatId: Long,
        messageId: Long,
        source: UploadSource,
        caption: String?,
    ): TgMessage = execute("editMessageMedia", TgMessage.serializer()) {
        val media = InputMediaDocument(media = "attach://file", caption = caption)
        MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId.toString())
            .addFormDataPart("message_id", messageId.toString())
            .addFormDataPart("media", TelegramJson.encodeToString(InputMediaDocument.serializer(), media))
            .addFormDataPart("file", source.fileName.asciiSafe(), StreamingBody(source) {})
            .build()
    }

    /** Streams a file previously resolved with [getFile] into [out]. */
    suspend fun download(filePath: String, out: OutputStream, onProgress: (Long) -> Unit = {}) {
        var attempt = 0
        while (true) {
            val ep = endpoint()
            val url = "${ep.normalizedBase}/file/bot${ep.token}/$filePath"
            try {
                withContext(Dispatchers.IO) {
                    http.newCall(Request.Builder().url(url).get().build()).executeCancellable().use { response ->
                        if (!response.isSuccessful) {
                            throw TelegramApiException(response.code, "Download failed (HTTP ${response.code})")
                        }
                        val body = response.body ?: throw IOException("Empty body")
                        body.byteStream().use { input ->
                            val buffer = ByteArray(BUFFER)
                            var total = 0L
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                total += read
                                onProgress(total)
                            }
                        }
                    }
                }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: TelegramApiException) {
                if (e.code >= 500 && ++attempt < MAX_ATTEMPTS) {
                    delay(backoff(attempt))
                    continue
                }
                throw e
            } catch (e: IOException) {
                // A partially written stream cannot be rewound, so the caller restarts the file.
                throw TelegramNetworkException(e)
            }
        }
    }

    suspend fun downloadBytes(fileId: String): ByteArray {
        val file = getFile(fileId)
        val path = file.filePath ?: throw TelegramApiException(400, "File is not downloadable")
        val out = java.io.ByteArrayOutputStream((file.fileSize ?: 0L).toInt().coerceIn(1024, 8 shl 20))
        download(path, out)
        return out.toByteArray()
    }

    private suspend fun <T> form(
        method: String,
        serializer: KSerializer<T>,
        vararg params: Pair<String, Any?>,
    ): T = execute(method, serializer) {
        FormBody.Builder().apply {
            params.forEach { (key, value) -> if (value != null) add(key, value.toString()) }
        }.build()
    }

    private suspend fun <T> execute(
        method: String,
        serializer: KSerializer<T>,
        body: () -> RequestBody,
    ): T {
        var attempt = 0
        var floodWaits = 0
        while (true) {
            val ep = endpoint()
            if (ep.token.isBlank()) throw TelegramApiException(401, "No bot token configured")
            val request = Request.Builder()
                .url("${ep.normalizedBase}/bot${ep.token}/$method")
                .post(body())
                .build()
            val (httpCode, text) = try {
                withContext(Dispatchers.IO) {
                    http.newCall(request).executeCancellable().use { it.code to it.body?.string().orEmpty() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // OkHttp writes the multipart body inside execute(). A vanished MediaStore
                // source is an item error, even when wrapped in another IOException.
                generateSequence<Throwable>(e) { it.cause }.firstOrNull {
                    it is FileNotFoundException || it is SourceChangedException
                }?.let { throw it }
                if (++attempt < MAX_ATTEMPTS) {
                    delay(backoff(attempt))
                    continue
                }
                throw TelegramNetworkException(e)
            }

            val parsed = try {
                TelegramJson.decodeFromString(TgResponse.serializer(serializer), text)
            } catch (e: SerializationException) {
                if (httpCode >= 500 && ++attempt < MAX_ATTEMPTS) {
                    delay(backoff(attempt))
                    continue
                }
                throw TelegramApiException(httpCode, "Unexpected response from server (HTTP $httpCode)")
            } catch (e: IllegalArgumentException) {
                throw TelegramApiException(httpCode, "Unexpected response from server (HTTP $httpCode)")
            }

            val result = parsed.result
            if (parsed.ok && result != null) return result

            val code = parsed.errorCode ?: httpCode
            val retryAfter = parsed.parameters?.retryAfter
            if (code == 429 && retryAfter != null && retryAfter <= MAX_INLINE_FLOOD_WAIT_S && floodWaits < 6) {
                floodWaits++
                delay(retryAfter * 1000L + 300L)
                continue
            }
            if (code >= 500 && ++attempt < MAX_ATTEMPTS) {
                delay(backoff(attempt))
                continue
            }
            throw TelegramApiException(
                code = code,
                description = parsed.description ?: "HTTP $httpCode",
                migrateToChatId = parsed.parameters?.migrateToChatId,
                retryAfterSeconds = retryAfter,
            )
        }
    }

    private class StreamingBody(
        private val source: UploadSource,
        private val onProgress: (Long) -> Unit,
    ) : RequestBody() {
        override fun contentType() = source.mimeType.toMediaTypeOrNull() ?: OCTET
        override fun contentLength(): Long = source.length
        override fun writeTo(sink: BufferedSink) {
            source.open().use { input ->
                val buffer = ByteArray(BUFFER)
                var total = 0L
                while (total < source.length) {
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), source.length - total).toInt())
                    if (read == -1) break
                    sink.write(buffer, 0, read)
                    total += read
                    onProgress(total)
                }
                if (total != source.length) {
                    throw SourceChangedException("${source.fileName} changed while uploading")
                }
            }
        }
    }

    companion object {
        private const val BUFFER = 64 * 1024
        private const val MAX_ATTEMPTS = 4
        private const val MAX_INLINE_FLOOD_WAIT_S = 90
        private val JPEG = "image/jpeg".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()

        private fun backoff(attempt: Int): Long = (1500L shl (attempt - 1)).coerceAtMost(20_000L)

        /** Multipart filenames must be plain ASCII for some proxies; Telegram keeps the name we send. */
        private fun String.asciiSafe(): String =
            map { if (it.code in 32..126 && it != '"') it else '_' }.joinToString("")
    }
}

/** Runs a blocking OkHttp call on the current (IO) thread and cancels it with the coroutine. */
private suspend fun Call.executeCancellable(): Response {
    val job = coroutineContext[Job]
    val handle = job?.invokeOnCompletion { cause -> if (cause != null) cancel() }
    try {
        return execute()
    } finally {
        handle?.dispose()
    }
}
