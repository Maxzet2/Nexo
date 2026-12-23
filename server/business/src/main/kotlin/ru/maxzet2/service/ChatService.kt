@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package ru.maxzet2.service

import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import ru.maxzet2.chat.Chat
import ru.maxzet2.chat.Message
import ru.maxzet2.chat.MessageStatus
import ru.maxzet2.common.Role
import ru.maxzet2.common.SendResult
import ru.maxzet2.error.ChatBusyException
import ru.maxzet2.error.ChatNotFoundException
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.MessageNotFoundException
import ru.maxzet2.error.UserNotFoundException
import ru.maxzet2.repository.ChatRepository
import ru.maxzet2.repository.MessageRepository
import java.sql.SQLException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid

class ChatService(
    private val chats: ChatRepository,
    private val messages: MessageRepository,
) {
    fun prepareNew(
        draftId: Uuid,
        userId: Uuid,
        text: String,
        model: String,
        systemPrompt: String,
    ): GenerationPreparation =
        try {
            chatTransaction {
                validate(text, model)
                existingPreparation(draftId, userId)?.let { return@chatTransaction it }
                val now = Clock.System.now()
                val chat = Chat(draftId, text.take(60), userId, systemPrompt, null, now, now)
                chats.create(chat)
                prepare(chat, null, text, model, draftId)
            }
        } catch (e: SQLException) {
            if (e.sqlState == "23503") throw UserNotFoundException(userId.toString())
            if (e.sqlState != "23505") throw e
            // A timed-out activity may have committed while the next attempt waited on its primary key.
            chatTransaction { existingPreparation(draftId, userId) ?: throw e }
        }

    fun prepareContinuation(
        draftId: Uuid,
        chatId: Uuid,
        parentId: Uuid,
        text: String,
        model: String,
        owner: Uuid? = null,
    ): GenerationPreparation =
        chatTransaction {
            validate(text, model)
            val chat = chats.getForUpdate(chatId) ?: throw ChatNotFoundException(chatId.toString())
            if (owner != null && chat.creatorId != owner) throw ChatNotFoundException(chatId.toString())
            existingPreparation(draftId, owner)?.let { return@chatTransaction it }
            val parent = messages.get(parentId) ?: throw MessageNotFoundException(parentId.toString())
            if (owner != null && parent.chatId != chat.id) throw MessageNotFoundException(parentId.toString())
            checkAvailable(chat)
            if (parent.chatId != chat.id || parent.role != Role.ASSISTANT || parent.status != MessageStatus.DONE) {
                throw InvalidRequestException("parentId должен указывать на завершённый ответ этого чата")
            }
            prepare(chat, parent.id, text, model, draftId)
        }

    fun prepareEdit(
        draftId: Uuid,
        nodeId: Uuid,
        text: String,
        model: String,
        owner: Uuid? = null,
    ): GenerationPreparation =
        chatTransaction {
            validate(text, model)
            val old = messages.get(nodeId) ?: throw MessageNotFoundException(nodeId.toString())
            val chat = chats.getForUpdate(old.chatId)
            if (chat == null || owner != null && chat.creatorId != owner) throw MessageNotFoundException(nodeId.toString())
            if (old.role != Role.USER) throw InvalidRequestException("Редактировать можно только user-сообщения")
            existingPreparation(draftId, owner)?.let { return@chatTransaction it }
            checkAvailable(chat)
            prepare(chat, old.parentId, text, model, draftId)
        }

    fun finish(
        draftId: Uuid,
        text: String?,
        errorCode: String?,
    ): StoredGeneration =
        chatTransaction {
            val draft = messages.get(draftId) ?: throw MessageNotFoundException(draftId.toString())
            val chat = chats.getForUpdate(draft.chatId) ?: throw ChatNotFoundException(draft.chatId.toString())
            val current = messages.get(draftId) ?: throw MessageNotFoundException(draftId.toString())
            val final = if (current.status == MessageStatus.GENERATING) store(current, text.orEmpty(), errorCode) else current
            stored(chat, final)
        }

    fun listMessages(
        chatId: Uuid,
        owner: Uuid? = null,
    ): List<Message> =
        chatTransaction {
            val chat = chats.getForUpdate(chatId) ?: throw ChatNotFoundException(chatId.toString())
            if (owner != null && chat.creatorId != owner) throw ChatNotFoundException(chatId.toString())
            messages.listByChat(chatId).map(::expireStale)
        }

    private fun <T> chatTransaction(block: JdbcTransaction.() -> T): T =
        transaction {
            maxAttempts = 1
            queryTimeout = 3
            block()
        }

    private fun validate(
        text: String,
        model: String,
    ) {
        if (text.isBlank() || model.isBlank()) throw InvalidRequestException("model and message are required")
    }

    private fun checkAvailable(chat: Chat) {
        val tree = messages.listByChat(chat.id).map(::expireStale)
        if (tree.any { it.status == MessageStatus.GENERATING }) throw ChatBusyException()
    }

    private fun expireStale(message: Message): Message =
        if (message.status == MessageStatus.GENERATING && Clock.System.now() - message.createdAt >= 6.minutes) {
            store(message, "", "workflow_timeout")
        } else {
            message
        }

    private fun store(
        draft: Message,
        text: String,
        errorCode: String?,
    ): Message {
        val status = if (errorCode == null) MessageStatus.DONE else MessageStatus.FAILED
        val latency = Clock.System.now() - draft.createdAt
        messages.finish(
            id = draft.id,
            content = text,
            status = status,
            promptTokens = null,
            completionTokens = null,
            latencyMs = latency.inWholeMilliseconds.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            finishReason = if (errorCode == null) "stop" else "error",
            error = errorCode,
        )
        return draft.copy(content = text, status = status, error = errorCode)
    }

    private fun stored(
        chat: Chat,
        draft: Message,
    ) = StoredGeneration(
        SendResult(draft.chatId, requireNotNull(draft.parentId), draft.id, draft.content),
        draft.error,
        chat.creatorId.toString(),
    )

    private fun existingPreparation(
        draftId: Uuid,
        owner: Uuid?,
    ): GenerationPreparation? {
        val draft = messages.get(draftId) ?: return null
        val chat = chats.getForUpdate(draft.chatId) ?: throw ChatNotFoundException(draft.chatId.toString())
        if (owner != null && chat.creatorId != owner) throw ChatNotFoundException(draft.chatId.toString())
        val current = messages.get(draftId) ?: throw MessageNotFoundException(draftId.toString())
        val final = expireStale(current)
        return if (final.status == MessageStatus.GENERATING) {
            GenerationPreparation.Ready(input(chat, requireNotNull(final.parentId), requireNotNull(final.modelName)))
        } else {
            GenerationPreparation.Finished(stored(chat, final))
        }
    }

    private fun prepare(
        chat: Chat,
        parentId: Uuid?,
        text: String,
        model: String,
        draftId: Uuid,
    ): GenerationPreparation.Ready {
        val now = Clock.System.now()
        val user = Message(Uuid.random(), chat.id, parentId, Role.USER, null, text, MessageStatus.DONE, createdAt = now)
        messages.insert(user)
        messages.insert(Message(draftId, chat.id, user.id, Role.ASSISTANT, model, "", MessageStatus.GENERATING, createdAt = now))
        chats.touch(chat.id)
        return GenerationPreparation.Ready(input(chat, user.id, model))
    }

    private fun input(
        chat: Chat,
        userNode: Uuid,
        model: String,
    ) = GenerationInput(
        model,
        chat.systemPrompt,
        messages.pathToRoot(userNode).map { it.content },
    )
}

data class GenerationInput(
    val model: String,
    val systemPrompt: String,
    val history: List<String>,
)

data class StoredGeneration(
    val result: SendResult,
    val error: String?,
    val userId: String,
)

sealed interface GenerationPreparation {
    data class Ready(
        val input: GenerationInput,
    ) : GenerationPreparation

    data class Finished(
        val generation: StoredGeneration,
    ) : GenerationPreparation
}
