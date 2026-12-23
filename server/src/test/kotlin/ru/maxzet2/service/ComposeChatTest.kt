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
    private val account by lazy { register() }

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
            send(request("GET", "/notifications?limit=100"))
                .getValue("items")
                .jsonArray
                .map { it.jsonObject }
                .filter { it.value("chatId") == chatId }
        assertEquals(2, feed.size)
        assertEquals("ANSWER_READY", feed.single { it.value("operationId") == operationId }.value("status"))
        assertEquals("GENERATION_FAILED", feed.single { it.value("operationId") == failed.value("id") }.value("status"))

        val mark = request("PATCH", "/notifications/$operationId/read")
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

    @Test
    fun `accounts authenticate and only access their own chats and notifications`() {
        val other = register()
        val otherToken = other.value("token")
        val chat = send(newChat("test-model", "Private account chat"))
        val chatId = chat.value("chatId")
        val userNodeId = chat.value("userNodeId")
        val assistantNodeId = chat.value("assistantNodeId")

        assertEquals("unauthorized", send(request("GET", "/chat/$chatId/messages", token = null), 401).value("code"))
        assertEquals("chat_not_found", send(request("GET", "/chat/$chatId/messages", token = otherToken), 404).value("code"))
        val ownerList = http.send(request("GET", "/chat"), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, ownerList.statusCode())
        assertTrue(Json.parseToJsonElement(ownerList.body()).jsonArray.any { it.jsonObject.value("chatId") == chatId })
        val otherList = http.send(request("GET", "/chat", token = otherToken), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, otherList.statusCode())
        assertTrue(Json.parseToJsonElement(otherList.body()).jsonArray.isEmpty())

        val edited =
            request("PATCH", "/chat/messages/$userNodeId", mapOf("message" to "Update", "model" to "test-model"), token = otherToken)
        assertEquals("message_not_found", send(edited, 404).value("code"))
        val continued =
            request(
                "POST",
                "/chat/chat/message",
                mapOf("chatId" to chatId, "parentId" to assistantNodeId, "message" to "Continue", "model" to "test-model"),
                token = otherToken,
            )
        assertEquals("chat_not_found", send(continued, 404).value("code"))
        val feed = send(request("GET", "/notifications", token = otherToken)).getValue("items").jsonArray
        assertTrue(feed.isEmpty())
        assertEquals(
            "notification_not_found",
            send(request("PATCH", "/notifications/$assistantNodeId/read", token = otherToken), 404).value("code"),
        )

        val credentials = mapOf("username" to other.value("username"), "password" to password)
        assertEquals("username_taken", send(request("POST", "/auth/register", credentials, token = null), 409).value("code"))
        val invalid = credentials + ("password" to "wrong-password")
        assertEquals("invalid_credentials", send(request("POST", "/auth/login", invalid, token = null), 401).value("code"))
        val loggedIn = send(request("POST", "/auth/login", credentials, token = null))
        assertEquals(other.value("userId"), loggedIn.value("userId"))
        val loggedInToken = loggedIn.value("token")
        val logout = http.send(request("POST", "/auth/logout", token = loggedInToken), HttpResponse.BodyHandlers.ofString())
        assertEquals(204, logout.statusCode())
        assertEquals("unauthorized", send(request("GET", "/chat", token = loggedInToken), 401).value("code"))
    }

    private val password = "compose-integration-password"

    private fun register(): JsonObject =
        send(
            request(
                "POST",
                "/auth/register",
                mapOf("username" to "test-" + UUID.randomUUID(), "password" to password),
                token = null,
            ),
            201,
        )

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
        mapOf("model" to model, "message" to text),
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
        token: String? = account.value("token"),
    ): HttpRequest {
        val request =
            HttpRequest
                .newBuilder(URI.create(baseUrl.trimEnd('/') + path))
                .timeout(Duration.ofSeconds(100))
                .header("Content-Type", "application/json")
        if (token != null) request.header("Authorization", "Bearer $token")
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
