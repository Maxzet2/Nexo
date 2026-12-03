package ru.maxzet2.service

import io.grpc.ManagedChannelBuilder
import io.grpc.Status
import io.grpc.StatusException
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.NotificationNotFoundException
import ru.maxzet2.error.NotificationsUnavailableException
import ru.maxzet2.notifications.rpc.GenerationStatus
import ru.maxzet2.notifications.rpc.ListRequest
import ru.maxzet2.notifications.rpc.MarkReadRequest
import ru.maxzet2.notifications.rpc.Notification
import ru.maxzet2.notifications.rpc.NotificationsGrpcKt
import java.util.concurrent.TimeUnit

class RemoteNotifications(
    target: String,
) : AutoCloseable {
    private val channel =
        ManagedChannelBuilder
            .forTarget(target)
            .usePlaintext()
            .disableRetry()
            .build()
    private val stub = NotificationsGrpcKt.NotificationsCoroutineStub(channel)

    suspend fun record(
        userId: String,
        chatId: String,
        operationId: String,
        succeeded: Boolean,
    ) {
        val status = if (succeeded) GenerationStatus.ANSWER_READY else GenerationStatus.GENERATION_FAILED
        val request =
            Notification
                .newBuilder()
                .setUserId(userId)
                .setChatId(chatId)
                .setOperationId(operationId)
                .setStatus(status)
                .build()
        deadline().record(request)
    }

    suspend fun list(
        userId: String,
        limit: Int,
        after: String,
    ) = restCall {
        val request =
            ListRequest
                .newBuilder()
                .setUserId(userId)
                .setLimit(limit)
                .setAfter(after)
                .build()
        deadline().list(request)
    }

    suspend fun markRead(
        userId: String,
        operationId: String,
    ) = restCall {
        val request =
            MarkReadRequest
                .newBuilder()
                .setUserId(userId)
                .setOperationId(operationId)
                .build()
        deadline().markRead(request)
    }

    private fun deadline() = stub.withDeadlineAfter(3, TimeUnit.SECONDS)

    private inline fun <T> restCall(block: () -> T): T =
        try {
            block()
        } catch (e: StatusException) {
            when (e.status.code) {
                Status.Code.INVALID_ARGUMENT -> throw InvalidRequestException("Invalid notification parameters")
                Status.Code.NOT_FOUND -> throw NotificationNotFoundException()
                else -> throw NotificationsUnavailableException(e)
            }
        }

    override fun close() {
        channel.shutdown()
        if (!channel.awaitTermination(2, TimeUnit.SECONDS)) channel.shutdownNow()
    }
}
