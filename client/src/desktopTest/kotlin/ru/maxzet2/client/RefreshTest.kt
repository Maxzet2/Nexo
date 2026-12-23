package ru.maxzet2.client

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class RefreshTest {
    @Test
    fun manualAndAutomaticRefreshPreserveTheConversation() = runBlocking {
        val requests = Channel<HttpExchange>(Channel.UNLIMITED)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { requests.trySend(it).getOrThrow() }
        server.start()
        val state = ChatState(this, "http://127.0.0.1:${server.address.port}") {}

        suspend fun expect(path: String): HttpExchange =
            withTimeout(5_000) { requests.receive() }.also { assertEquals(path, it.requestURI.path) }

        suspend fun awaitIdle() {
            withTimeout(5_000) {
                while (state.busy != null || state.refreshing) delay(10)
            }
        }

        val history = """[{"chatId":"chat","title":"Question"}]"""
        val expandedHistory = """[{"chatId":"new","title":"New chat"},{"chatId":"chat","title":"Question"}]"""
        val question = """{"id":"q","role":"USER","content":"Question","status":"DONE"}"""
        val answer = """{"id":"a","parentId":"q","role":"ASSISTANT","content":"Answer","status":"DONE"}"""
        val followUp = """{"id":"q2","parentId":"a","role":"USER","content":"Follow-up","status":"DONE"}"""
        val nextAnswer = """{"id":"a2","parentId":"q2","role":"ASSISTANT","content":"Next answer","status":"DONE"}"""

        try {
            state.authenticate("tester", "fixture-password", register = false)
            expect("/auth/login").respond("""{"userId":"test","username":"tester","token":"test"}""")
            expect("/chat").respond(history)
            expect("/model/get-available").respond("""[{"id":"demo","state":"READY"}]""")
            awaitIdle()

            state.open("chat")
            expect("/chat/chat/messages").respond("[$question,$answer]")
            awaitIdle()
            state.switchBranch(state.tree.first())
            state.changeDraft("Unsent draft")
            state.edit(state.tree.first())
            state.changeDraft("Edited draft")

            val originalHistory = state.recent
            val originalTree = state.tree
            state.refreshChats()
            val listRequest = expect("/chat")
            repeat(3) { state.refreshChats() }
            assertTrue(state.refreshing)
            assertNull(state.busy)
            assertSame(originalHistory, state.recent)
            assertSame(originalTree, state.tree)
            listRequest.respond(history)
            expect("/chat/chat/messages").respond("[$question,$answer]")
            awaitIdle()
            assertSame(originalHistory, state.recent)
            assertSame(originalTree, state.tree)
            assertNull(state.refreshNotice)

            state.refreshChats()
            expect("/chat").respond(expandedHistory)
            expect("/chat/chat/messages").respond("[$question,$answer,$followUp,$nextAnswer]")
            awaitIdle()
            assertEquals(listOf("new", "chat"), state.recent.map { it.id })
            assertEquals(listOf("q", "a", "q2", "a2"), state.branch.map { it.id })
            assertEquals("Список и открытый чат обновлены", state.refreshNotice)
            assertEquals("demo", state.model)

            val updatedHistory = state.recent
            val automatic = launch { state.autoRefresh(intervalMillis = 100) }
            try {
                val automaticRequest = expect("/chat")
                delay(250)
                assertTrue(state.refreshing)
                assertNull(requests.tryReceive().getOrNull())
                automaticRequest.respond(expandedHistory)
                expect("/chat/chat/messages").respond("[$question,$answer,$followUp]")
                val recurringRequest = expect("/chat")
                assertEquals("Список и открытый чат обновлены", state.refreshNotice)
                assertSame(updatedHistory, state.recent)
                assertEquals("q2", state.branch.last().id)
                assertEquals("chat", state.chat)
                assertEquals("q", state.editing)
                assertEquals("Edited draft", state.draft)
                recurringRequest.respond("""{"code":"http"}""", 500)
            } finally {
                automatic.cancelAndJoin()
            }
            awaitIdle()
            assertNull(state.error)

            state.refreshChats()
            expect("/chat").respond(expandedHistory)
            expect("/chat/chat/messages").respond("""{"code":"http"}""", 500)
            awaitIdle()
            assertNull(state.refreshNotice)
            assertNotNull(state.error)
            assertEquals("q2", state.branch.last().id)

            assertNotNull(state.retry).invoke()
            expect("/chat").respond(expandedHistory)
            expect("/chat/chat/messages").respond("[$question,$answer,$followUp]")
            awaitIdle()
            assertNull(state.error)
            assertNull(state.refreshNotice)
            assertNull(requests.tryReceive().getOrNull())
            state.cancelEdit()
            assertEquals("Unsent draft", state.draft)
        } finally {
            state.close()
            server.stop(0)
            requests.close()
        }
    }

    private fun HttpExchange.respond(json: String, status: Int = 200) {
        use {
            requestBody.readBytes()
            responseHeaders.set("Content-Type", "application/json")
            val bytes = json.toByteArray()
            sendResponseHeaders(status, bytes.size.toLong())
            responseBody.write(bytes)
        }
    }
}
