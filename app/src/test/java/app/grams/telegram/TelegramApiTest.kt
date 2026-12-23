package app.grams.telegram

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class TelegramApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: TelegramApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        api = TelegramApi(OkHttpClient()) { TelegramEndpoint(base, "123:abc") }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `network error text does not expose the request URL or token`() {
        val error = TelegramNetworkException(java.io.IOException("https://example.org/bot123:secret/getMe"))
        assertTrue("secret" !in error.message.orEmpty())
    }

    @Test
    fun `getMe parses the bot`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"result":{"id":42,"is_bot":true,"first_name":"Grams","username":"grams_bot","extra":1}}"""))
        val me = api.getMe()
        assertEquals(42L, me.id)
        assertEquals("grams_bot", me.username)
        assertEquals("/bot123:abc/getMe", server.takeRequest().path)
    }

    @Test
    fun `sendDocument uploads multipart and keeps document metadata`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"ok":true,"result":{"message_id":7,"date":1,"chat":{"id":-100,"type":"supergroup"},
                "document":{"file_id":"F","file_unique_id":"U","file_name":"a.jpg","file_size":3,
                "thumbnail":{"file_id":"T","file_unique_id":"TU","width":320,"height":240}}}}""",
            ),
        )
        var progress = 0L
        val msg = api.sendDocument(
            chatId = -100,
            source = ByteArraySource("a.jpg", "image/jpeg", byteArrayOf(1, 2, 3)),
            caption = "hello",
            thumbnailJpeg = byteArrayOf(9),
            silent = true,
        ) { progress = it }
        assertEquals(7L, msg.messageId)
        assertEquals("TU", msg.document?.thumbnail?.fileUniqueId)
        assertEquals(3L, progress)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("name=\"disable_content_type_detection\""))
        assertTrue(body.contains("filename=\"a.jpg\""))
        assertTrue(body.contains("name=\"thumbnail\""))
    }

    @Test
    fun `vanished multipart source is not retried as a connection problem`() = runTest {
        var opens = 0
        val source = object : UploadSource {
            override val fileName = "photo.jpg"
            override val mimeType = "image/jpeg"
            override val length = 3L
            override fun open(): java.io.InputStream {
                opens++
                throw java.io.IOException(java.io.FileNotFoundException("No item at content://media/1733"))
            }
        }
        try {
            api.sendDocument(-100, source, "photo", null, true)
            fail("Expected the source exception")
        } catch (e: java.io.FileNotFoundException) {
            assertTrue(e.message.orEmpty().contains("No item"))
            assertEquals(1, opens)
        }
    }

    @Test
    fun `errors carry migration and flood details`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400).setBody(
                """{"ok":false,"error_code":400,"description":"Bad Request: group chat was upgraded to a supergroup chat","parameters":{"migrate_to_chat_id":-1009}}""",
            ),
        )
        try {
            api.getChat(-5)
            fail("expected an exception")
        } catch (e: TelegramApiException) {
            assertEquals(-1009L, e.migrateToChatId)
            assertTrue(e.isChatMigrated)
        }
    }

    @Test
    fun `short flood waits are retried transparently`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"ok":false,"error_code":429,"description":"Too Many Requests: retry after 0","parameters":{"retry_after":0}}"""))
        server.enqueue(MockResponse().setBody("""{"ok":true,"result":true}"""))
        assertTrue(api.pinChatMessage(-100, 5))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `chat with pinned document parses`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"ok":true,"result":{"id":-100,"type":"supergroup","title":"Photos",
                "pinned_message":{"message_id":3,"date":1,"chat":{"id":-100,"type":"supergroup"},"from":{"id":42,"is_bot":true,"first_name":"G"},
                "document":{"file_id":"M","file_unique_id":"MU","file_name":"grams-library.json.gz"}}}}""",
            ),
        )
        val chat = api.getChat(-100)
        assertEquals("grams-library.json.gz", chat.pinnedMessage?.document?.fileName)
        assertEquals("Photos", chat.displayTitle)
    }
}
