package ru.maxzet2.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.temporal.client.WorkflowClient
import io.temporal.serviceclient.RpcRetryOptions
import io.temporal.serviceclient.WorkflowServiceStubs
import io.temporal.serviceclient.WorkflowServiceStubsOptions
import org.koin.ktor.plugin.Koin
import ru.maxzet2.service.AccountService
import ru.maxzet2.service.ChatActivitiesImpl
import ru.maxzet2.service.ChatWorkflows
import ru.maxzet2.service.RemoteModels
import ru.maxzet2.service.RemoteNotifications
import java.time.Duration
import java.util.concurrent.TimeUnit

fun Application.configureDependencyInjection() {
    val database = DatabaseFactory.init()
    val models = RemoteModels(System.getenv("MODEL_RPC_TARGET") ?: "localhost:50051")
    val notifications = RemoteNotifications(System.getenv("NOTIFICATIONS_RPC_TARGET") ?: "localhost:50052")
    val temporal =
        WorkflowServiceStubs.newServiceStubs(
            WorkflowServiceStubsOptions
                .newBuilder()
                .setTarget(System.getenv("TEMPORAL_ADDRESS") ?: "127.0.0.1:7233")
                .setRpcTimeout(Duration.ofSeconds(3))
                .setRpcRetryOptions(
                    RpcRetryOptions
                        .newBuilder()
                        .setMaximumAttempts(3)
                        .setExpiration(Duration.ofSeconds(6))
                        .build(),
                ).build(),
        )
    try {
        val chats = chatService()
        val workflows = ChatWorkflows(WorkflowClient.newInstance(temporal))
        val worker = workflows.startWorker(ChatActivitiesImpl(chats, models, notifications))
        monitor.subscribe(ApplicationStopped) {
            try {
                worker.shutdown()
                worker.awaitTermination(27, TimeUnit.SECONDS)
                if (!worker.isTerminated) {
                    worker.shutdownNow()
                    worker.awaitTermination(3, TimeUnit.SECONDS)
                }
            } finally {
                temporal.shutdownNow()
                try {
                    try {
                        models.close()
                    } finally {
                        notifications.close()
                    }
                } finally {
                    database.close()
                }
            }
        }
        install(Koin) {
            modules(appModule(chats, models, workflows, notifications, AccountService(database)))
        }
    } catch (e: Exception) {
        temporal.shutdownNow()
        try {
            try {
                models.close()
            } finally {
                notifications.close()
            }
        } finally {
            database.close()
        }
        throw e
    }
}
