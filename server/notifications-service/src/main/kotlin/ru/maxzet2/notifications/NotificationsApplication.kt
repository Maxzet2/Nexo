package ru.maxzet2.notifications

import io.grpc.ServerBuilder
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.maxzet2.notifications.rpc.GenerationStatus
import ru.maxzet2.notifications.rpc.ListReply
import ru.maxzet2.notifications.rpc.ListRequest
import ru.maxzet2.notifications.rpc.MarkReadRequest
import ru.maxzet2.notifications.rpc.Notification
import ru.maxzet2.notifications.rpc.NotificationsGrpcKt
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger

fun main() {
    val port = System.getenv("NOTIFICATIONS_PORT")?.toInt() ?: 50052
    val database = Path.of(System.getenv("NOTIFICATIONS_DATABASE") ?: "./data/notifications").toAbsolutePath()
    Files.createDirectories(database.parent)
    val store = NotificationStore("jdbc:h2:file:$database;LOCK_TIMEOUT=1500")
    val server =
        try {
            ServerBuilder
                .forPort(port)
                .addService(NotificationsRpc(store))
                .build()
                .start()
        } catch (e: Exception) {
            store.close()
            throw e
        }
    Runtime.getRuntime().addShutdownHook(
        Thread {
            try {
                server.shutdown()
                if (!server.awaitTermination(5, TimeUnit.SECONDS)) {
                    server.shutdownNow()
                    server.awaitTermination(2, TimeUnit.SECONDS)
                }
            } finally {
                store.close()
            }
        },
    )
    server.awaitTermination()
}

private class NotificationsRpc(
    private val store: NotificationStore,
) : NotificationsGrpcKt.NotificationsCoroutineImplBase() {
    private val logger = Logger.getLogger(javaClass.name)

    override suspend fun record(request: Notification): Notification =
        storageCall {
            validateId(request.userId)
            validateId(request.chatId)
            validateId(request.operationId)
            require(request.status == GenerationStatus.ANSWER_READY || request.status == GenerationStatus.GENERATION_FAILED)
            val saved = store.record(request)
            if (saved.userId != request.userId || saved.chatId != request.chatId || saved.status != request.status) {
                throw Status.ALREADY_EXISTS.asException()
            }
            saved
        }

    override suspend fun list(request: ListRequest): ListReply =
        storageCall {
            val user = validateId(request.userId)
            require(request.limit in 1..100)
            val cursor =
                request.after.takeIf { it.isNotEmpty() }?.let {
                    val (timestamp, id) = it.split(':', limit = 2).also { parts -> require(parts.size == 2) }
                    NotificationCursor(timestamp.toLong(), validateId(id))
                }
            val items = store.list(user, request.limit + 1, cursor)
            val response = ListReply.newBuilder().addAllItems(items.take(request.limit))
            if (items.size > request.limit) {
                val last = items[request.limit - 1]
                response.next = "${last.createdAtMs}:${last.operationId}"
            }
            response.build()
        }

    override suspend fun markRead(request: MarkReadRequest): Notification =
        storageCall {
            store.markRead(validateId(request.userId), validateId(request.operationId))
                ?: throw Status.NOT_FOUND.asException()
        }

    private fun validateId(value: String): String = UUID.fromString(value).toString().also { require(it == value) }

    private suspend fun <T> storageCall(block: () -> T): T =
        try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: StatusException) {
            throw e
        } catch (e: IllegalArgumentException) {
            throw Status.INVALID_ARGUMENT.asException()
        } catch (e: SQLException) {
            logger.log(Level.WARNING, "Notification database request failed (SQLSTATE=${e.sqlState})")
            val state = e.sqlState.orEmpty()
            val status =
                if (state.startsWith("08") || state.startsWith("40") || state.startsWith("HYT")) {
                    Status.UNAVAILABLE
                } else {
                    Status.INTERNAL
                }
            throw status.asException()
        }
}
