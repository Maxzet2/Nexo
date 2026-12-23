package ru.maxzet2.routing.routings

import io.ktor.server.application.Application
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.inject
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.notifications.rpc.Notification
import ru.maxzet2.service.AccountService
import ru.maxzet2.service.RemoteNotifications
import java.time.Instant
import java.util.UUID

fun Application.configureNotificationsRouting() {
    val notifications: RemoteNotifications by inject()
    val accounts: AccountService by inject()

    routing {
        route("/notifications") {
            get {
                val userId = accounts.principal(call.bearerToken())
                val requestedLimit = call.request.queryParameters["limit"]
                val limit = requestedLimit?.toIntOrNull() ?: 50
                if (limit !in 1..100 || requestedLimit != null && requestedLimit.toIntOrNull() == null) {
                    throw InvalidRequestException("limit must be an integer between 1 and 100")
                }
                val result = notifications.list(userId, limit, call.request.queryParameters["after"].orEmpty())
                call.respond(NotificationPage(result.itemsList.map { it.toResponse() }, result.next.ifEmpty { null }))
            }
            patch("/{operationId}/read") {
                val userId = accounts.principal(call.bearerToken())
                val operationId = notificationId(call.parameters["operationId"], "operationId")
                call.respond(notifications.markRead(userId, operationId).toResponse())
            }
        }
    }
}

private fun notificationId(
    value: String?,
    field: String,
): String =
    try {
        requireNotNull(value)
        require(value.length == 36)
        UUID.fromString(value).toString()
    } catch (e: IllegalArgumentException) {
        throw InvalidRequestException("$field must be a UUID")
    }

@Serializable
private data class NotificationPage(
    val items: List<NotificationResponse>,
    val next: String?,
)

@Serializable
private data class NotificationResponse(
    val operationId: String,
    val chatId: String,
    val status: String,
    val createdAt: String,
    val readAt: String?,
)

private fun Notification.toResponse() =
    NotificationResponse(
        operationId,
        chatId,
        status.name,
        Instant.ofEpochMilli(createdAtMs).toString(),
        if (hasReadAtMs()) Instant.ofEpochMilli(readAtMs).toString() else null,
    )
