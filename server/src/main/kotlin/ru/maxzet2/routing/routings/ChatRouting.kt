@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package ru.maxzet2.routing.routings

import AddMessageInNewChatRequest
import AddMessageRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.ktor.ext.inject
import ru.maxzet2.common.EditMessageRequest
import ru.maxzet2.common.MessageResponse
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.PersistenceUnavailableException
import ru.maxzet2.service.AccountService
import ru.maxzet2.service.ChatCommand
import ru.maxzet2.service.ChatService
import ru.maxzet2.service.ChatWorkflows
import java.sql.SQLException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
fun Application.configureChatRouting() {
    val service: ChatService by inject()
    val workflows: ChatWorkflows by inject()
    val accounts: AccountService by inject()

    routing {
        route("/chat") {
            get {
                call.respond(accounts.listChats(accounts.principal(call.bearerToken())))
            }
            get("/{chatId}/messages") {
                val owner = Uuid.parse(accounts.principal(call.bearerToken()))
                val chatId =
                    call.parameters["chatId"]?.let { Uuid.parseOrNull(it) }
                        ?: throw InvalidRequestException("chatId must be a UUID")
                val tree =
                    try {
                        withContext(Dispatchers.IO) { service.listMessages(chatId, owner).map(::MessageResponse) }
                    } catch (e: SQLException) {
                        throw PersistenceUnavailableException(e)
                    }
                call.respond(HttpStatusCode.OK, tree)
            }
            patch("/messages/{nodeId}") {
                val owner = accounts.principal(call.bearerToken())
                val nodeId =
                    call.parameters["nodeId"]?.let { Uuid.parseOrNull(it) }
                        ?: throw InvalidRequestException("nodeId must be a UUID")
                val req = call.receive<EditMessageRequest>()
                call.respond(
                    HttpStatusCode.OK,
                    workflows.send(
                        ChatCommand(ChatCommand.Kind.EDIT, req.model, req.message, userId = owner, nodeId = nodeId.toString()),
                        call.request.headers["Idempotency-Key"],
                    ),
                )
            }
            post("/chat/message") {
                val owner = accounts.principal(call.bearerToken())
                val req = call.receive<AddMessageRequest>()
                if (req.model.isBlank() || req.message.isBlank()) {
                    throw InvalidRequestException("model and message are required")
                }
                val result =
                    workflows.send(
                        ChatCommand(
                            ChatCommand.Kind.CONTINUATION,
                            req.model,
                            req.message,
                            userId = owner,
                            chatId = validateUuid(req.chatId, "chatId"),
                            parentId = validateUuid(req.parentId, "parentId"),
                        ),
                        call.request.headers["Idempotency-Key"],
                    )
                call.respond(HttpStatusCode.OK, result)
            }
            post("/chat/message-in-new-chat") {
                val owner = accounts.principal(call.bearerToken())
                val req = call.receive<AddMessageInNewChatRequest>()
                if (req.model.isBlank() || req.message.isBlank()) {
                    throw InvalidRequestException("model and message are required")
                }
                val result =
                    workflows.send(
                        ChatCommand(
                            ChatCommand.Kind.NEW,
                            req.model,
                            req.message,
                            userId = owner,
                            systemPrompt = req.systemPrompt,
                        ),
                        call.request.headers["Idempotency-Key"],
                    )
                call.respond(HttpStatusCode.OK, result)
            }
        }
    }
}

private fun validateUuid(
    input: String,
    field: String,
): String = Uuid.parseOrNull(input)?.toString() ?: throw InvalidRequestException("$field must be a UUID")
