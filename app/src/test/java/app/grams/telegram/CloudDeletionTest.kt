package app.grams.telegram

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class CloudDeletionTest {
    private lateinit var server: MockWebServer
    private lateinit var api: TelegramApi

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        api = TelegramApi(OkHttpClient()) { TelegramEndpoint(server.url("/").toString(), "123:abc") }
    }
    @After fun tearDown() { server.shutdown() }
    private fun success() = server.enqueue(MockResponse().setBody("""{"ok":true,"result":true}"""))
    private fun error(description: String, code: Int = 400) = server.enqueue(
        MockResponse().setResponseCode(code).setBody("""{"ok":false,"error_code":$code,"description":"$description"}"""),
    )

    @Test fun `all document parts must be confirmed deleted`() = runTest {
        success(); success()
        api.deleteDocumentMessages(-100, listOf(10, 11, 10))
        assertEquals(2, server.requestCount)
        assertEquals("chat_id=-100&message_id=10", server.takeRequest().body.readUtf8())
        assertEquals("chat_id=-100&message_id=11", server.takeRequest().body.readUtf8())
    }

    @Test fun `retry accepts already deleted parts but does not swallow an age restriction`() = runTest {
        error("Bad Request: message to delete not found")
        error("Bad Request: message can't be deleted")
        try {
            api.deleteDocumentMessages(-100, listOf(10, 11))
            fail("Deletion failure must not be reported as success")
        } catch (expected: TelegramApiException) {
            assertTrue(expected.description.contains("can't be deleted"))
        }
    }

    @Test fun `missing delete permission is reported`() = runTest {
        error("Forbidden: bot is not an administrator", 403)
        try {
            api.deleteDocumentMessages(-100, listOf(10))
            fail("Permission error was swallowed")
        } catch (expected: TelegramApiException) { assertEquals(403, expected.code) }
    }

    @Test fun `false result cannot retire the library entry`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"result":false}"""))
        try {
            api.deleteDocumentMessages(-100, listOf(10))
            fail("False is not confirmation")
        } catch (expected: IllegalStateException) { }
    }
}
