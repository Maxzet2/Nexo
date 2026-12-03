@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package ru.maxzet2.service

import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import ru.maxzet2.chat.Chat
import ru.maxzet2.chat.Message
import ru.maxzet2.chat.MessageStatus
import ru.maxzet2.common.MessageResponse
import ru.maxzet2.common.Role
import ru.maxzet2.common.SendResult
import ru.maxzet2.db.ChatTable
import ru.maxzet2.db.ExposedChatRepository
import ru.maxzet2.db.ExposedMessageRepository
import ru.maxzet2.db.MessageTable
import ru.maxzet2.error.ChatBusyException
import ru.maxzet2.error.InvalidRequestException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.uuid.Uuid

class ChatServiceTest {
    private val database = Database.connect("jdbc:h2:mem:${Uuid.random()};DB_CLOSE_DELAY=-1", driver = "org.h2.Driver")
    private val chats = ExposedChatRepository()
    private val messages = ExposedMessageRepository()
    private val service = ChatService(chats, messages)
    private val owner = Uuid.random()

    @BeforeTest
    fun setup() = transaction(database) { SchemaUtils.create(ChatTable, MessageTable) }

    @AfterTest
    fun cleanup() {
        transaction(database) { SchemaUtils.drop(MessageTable, ChatTable) }
    }

    @Test
    fun `send result preserves generated text including an empty answer`() {
        for (text in listOf("Ответ\nс продолжением", "")) {
            val result = SendResult(Uuid.random(), Uuid.random(), Uuid.random(), text)
            assertEquals(result, Json.decodeFromString<SendResult>(Json.encodeToString(result)))
        }
    }

    @Test
    fun `busy chat rejects both continuation and editing without adding nodes`() {
        val chat = createChat()
        val user = insertMessage(chat, null, Role.USER)
        val answer = insertMessage(chat, user.id, Role.ASSISTANT, MessageStatus.GENERATING)
        assertFailsWith<ChatBusyException> { continueChat(chat, answer.id) }
        assertFailsWith<ChatBusyException> { service.prepareEdit(Uuid.random(), user.id, "changed", "missing") }
        assertEquals(2, service.listMessages(chat.id).size)
    }

    @Test
    fun `parent from another chat and non assistant parents are rejected`() {
        val chat = createChat()
        val user = insertMessage(chat, null, Role.USER)
        val otherChat = createChat()
        val otherAnswer = insertMessage(otherChat, null, Role.ASSISTANT)
        assertFailsWith<InvalidRequestException> { continueChat(chat, otherAnswer.id) }
        assertFailsWith<InvalidRequestException> { continueChat(chat, user.id) }
        val failed = insertMessage(chat, user.id, Role.ASSISTANT, MessageStatus.FAILED)
        assertFailsWith<InvalidRequestException> { continueChat(chat, failed.id) }
        assertEquals(2, service.listMessages(chat.id).size)
    }

    @Test
    fun `editing creates a sibling and preserves the original subtree`() {
        val chat = createChat()
        val user = insertMessage(chat, null, Role.USER)
        val answer = insertMessage(chat, user.id, Role.ASSISTANT)
        // No real model is needed: the prepared branch must survive an inference failure.
        val draftId = Uuid.random()
        service.prepareEdit(draftId, user.id, "changed", "missing")
        service.finish(draftId, null, "model_not_found")
        val tree = service.listMessages(chat.id)
        assertEquals(user, tree.single { it.id == user.id })
        assertEquals(answer, tree.single { it.id == answer.id })
        val edited = tree.single { it.content == "changed" }
        assertEquals(user.parentId, edited.parentId)
        assertEquals(MessageStatus.FAILED, tree.single { it.parentId == edited.id }.status)
        assertEquals(4, tree.size)
    }

    @Test
    fun `client parent determines the branch and another busy chat does not block it`() {
        val chat = createChat()
        val user = insertMessage(chat, null, Role.USER)
        val first = insertMessage(chat, user.id, Role.ASSISTANT)
        val second = insertMessage(chat, user.id, Role.ASSISTANT)
        val busy = createChat()
        insertMessage(busy, null, Role.ASSISTANT, MessageStatus.GENERATING)
        for (parent in listOf(first, second)) {
            val draftId = Uuid.random()
            continueChat(chat, parent.id, draftId)
            service.finish(draftId, null, "model_not_found")
        }
        val tree = service.listMessages(chat.id)
        for (parent in listOf(first, second)) {
            assertEquals(1, tree.count { it.role == Role.USER && it.parentId == parent.id })
        }
        transaction(database) { assertNull(chats.getForUpdate(chat.id)!!.currentMessageId) }
        // Tree response retains parent links for rebuilding the client cache.
        val response = tree.map { MessageResponse(it) }
        assertEquals(response, Json.decodeFromString<List<MessageResponse>>(Json.encodeToString(response)))
    }

    @Test
    fun `retry prepares one draft and keeps the first final answer`() {
        val draftId = Uuid.random()
        val first = service.prepareNew(draftId, owner, "hello", "test-model", "system")
        assertEquals(first, service.prepareNew(draftId, owner, "hello", "test-model", "system"))
        val original = service.finish(draftId, "answer", null)
        assertEquals(original, service.finish(draftId, "another answer", null))
        assertEquals(original, service.finish(draftId, null, "inference_unavailable"))
        assertEquals(
            GenerationPreparation.Finished(original),
            service.prepareNew(draftId, owner, "hello", "test-model", "system"),
        )
        val tree = service.listMessages(original.result.chatId)
        assertEquals(2, tree.size)
        val assistant = tree.single { it.id == draftId }
        assertEquals(MessageStatus.DONE, assistant.status)
        assertEquals("answer", assistant.content)
        assertNull(assistant.error)
        transaction(database) { assertEquals(1, chats.listByCreator(owner).size) }
    }

    @Test
    fun `expired draft is marked failed and does not block a continuation`() {
        val chat = createChat()
        val user = insertMessage(chat, null, Role.USER)
        val previous = insertMessage(chat, user.id, Role.ASSISTANT)
        val expired =
            insertMessage(
                chat,
                user.id,
                Role.ASSISTANT,
                MessageStatus.GENERATING,
                Clock.System.now() - 7.minutes,
            )
        continueChat(chat, previous.id)
        val recovered = service.listMessages(chat.id).single { it.id == expired.id }
        assertEquals(MessageStatus.FAILED, recovered.status)
        assertEquals("workflow_timeout", recovered.error)
        assertEquals("workflow_timeout", service.finish(expired.id, "too late", null).error)
    }

    private fun continueChat(
        chat: Chat,
        parentId: Uuid,
        draftId: Uuid = Uuid.random(),
    ) = service.prepareContinuation(draftId, chat.id, parentId, "continue", "missing")

    private fun createChat(): Chat =
        transaction(database) {
            val now = Clock.System.now()
            Chat(Uuid.random(), "test", owner, "", null, now, now).also { chats.create(it) }
        }

    private fun insertMessage(
        chat: Chat,
        parentId: Uuid?,
        role: Role,
        status: MessageStatus = MessageStatus.DONE,
        createdAt: Instant = Clock.System.now(),
    ): Message =
        transaction(database) {
            Message(
                Uuid.random(),
                chat.id,
                parentId,
                role,
                "missing",
                "original",
                status,
                createdAt = createdAt,
            ).also { messages.insert(it) }
        }
}
