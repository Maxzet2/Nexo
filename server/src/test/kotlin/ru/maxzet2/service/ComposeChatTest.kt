package ru.maxzet2.service

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Tag
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Tag("compose")
class ComposeChatTest {
    private val baseUrl = System.getenv("NEXO_TEST_BASE_URL") ?: "http://127.0.0.1:8080"
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()
    private val userId = "00000000-0000-0000-0000-000000000001"

    @AfterTest
    fun closeClient() = http.close()

    @Test
    fun `chat workflow persists successful and failed generation and notifies once`() {
        val key = UUID.randomUUID().toString()
        val request = newChat("test-model", "Compose success", key)
        val first = http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
        val duplicate = http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
        val chat = first.get(100, TimeUnit.SECONDS).body(200)
        assertEquals(chat, duplicate.get(100, TimeUnit.SECONDS).body(200))
        assertEquals("Test reply: Compose success", chat.value("text"))

        val chatId = chat.value("chatId")
        val operationId = chat.value("assistantNodeId")
        val error = send(continuation(chat, "test-unavailable", "Compose failure"), 503)
        assertEquals("inference_unavailable", error.value("code"))

        val nodes = messages(chatId)
        assertEquals(4, nodes.size)
        assertEquals("DONE", nodes.single { it.value("id") == operationId }.value("status"))
        val failed = nodes.single { it.value("status") == "FAILED" }
        val feed =
            send(request("GET", "/notifications?userId=$userId&limit=100"))
                .getValue("items")
                .jsonArray
                .map { it.jsonObject }
                .filter { it.value("chatId") == chatId }
        assertEquals(2, feed.size)
        assertEquals("ANSWER_READY", feed.single { it.value("operationId") == operationId }.value("status"))
        assertEquals("GENERATION_FAILED", feed.single { it.value("operationId") == failed.value("id") }.value("status"))

        val mark = request("PATCH", "/notifications/$operationId/read?userId=$userId")
        val readAt = send(mark).getValue("readAt").jsonPrimitive
        assertTrue(readAt.isString && readAt.content.isNotBlank())
    }

    @Test
    fun `parallel requests read during generation and reject a second write to the same chat`() {
        val chat = send(newChat("test-model", "Concurrent chat"))
        val unrelated = send(newChat("test-model", "Independent chat"))
        val chatId = chat.value("chatId")
        val slow = http.sendAsync(continuation(chat, "test-slow", "First writer"), HttpResponse.BodyHandlers.ofString())
        val deadline = System.nanoTime() + Duration.ofSeconds(12).toNanos()
        while (messages(chatId).none { it.value("status") == "GENERATING" }) {
            assertFalse(slow.isDone, "The first write completed before its draft was observed")
            assertTrue(System.nanoTime() < deadline, "The first write did not reach GENERATING")
            Thread.sleep(100)
        }

        assertEquals(2, messages(unrelated.value("chatId")).size)
        assertEquals("chat_busy", send(continuation(chat, "test-model", "Second writer"), 409).value("code"))
        assertFalse(slow.isDone, "Reads and conflict handling finished after the inference deadline")
        assertEquals("inference_timeout", slow.get(55, TimeUnit.SECONDS).body(504).value("code"))
        assertEquals("Test reply: After timeout", send(continuation(chat, "test-model", "After timeout")).value("text"))
        val tree = messages(chatId)
        assertEquals(6, tree.size)
        assertTrue(tree.none { it.value("status") == "GENERATING" || it.value("content") == "Second writer" })
    }

    private fun messages(chatId: String): List<JsonObject> {
        val response = http.send(request("GET", "/chat/$chatId/messages"), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, response.statusCode(), response.body())
        return Json.parseToJsonElement(response.body()).jsonArray.map { it.jsonObject }
    }

    private fun newChat(
        model: String,
        text: String,
        key: String? = null,
    ) = request(
        "POST",
        "/chat/chat/message-in-new-chat",
        mapOf("userId" to userId, "model" to model, "message" to text),
        key,
    )

    private fun continuation(
        chat: JsonObject,
        model: String,
        text: String,
    ) = request(
        "POST",
        "/chat/chat/message",
        mapOf(
            "userId" to userId,
            "chatId" to chat.value("chatId"),
            "parentId" to chat.value("assistantNodeId"),
            "model" to model,
            "message" to text,
        ),
    )

    private fun request(
        method: String,
        path: String,
        payload: Map<String, String>? = null,
        key: String? = null,
    ): HttpRequest {
        val request =
            HttpRequest
                .newBuilder(URI.create(baseUrl.trimEnd('/') + path))
                .timeout(Duration.ofSeconds(100))
                .header("Content-Type", "application/json")
        if (key != null) request.header("Idempotency-Key", key)
        val body =
            if (payload ==
                null
            ) {
                HttpRequest.BodyPublishers.noBody()
            } else {
                HttpRequest.BodyPublishers.ofString(Json.encodeToString(payload))
            }
        return request.method(method, body).build()
    }

    private fun send(
        request: HttpRequest,
        status: Int = 200,
    ): JsonObject = http.send(request, HttpResponse.BodyHandlers.ofString()).body(status)

    private fun HttpResponse<String>.body(status: Int): JsonObject {
        assertEquals(status, statusCode(), body())
        return Json.parseToJsonElement(body()).jsonObject
    }

    private fun JsonObject.value(key: String): String = getValue(key).jsonPrimitive.content
}
