@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package ru.maxzet2.service

import io.grpc.Status
import io.grpc.StatusException
import io.temporal.activity.ActivityInterface
import io.temporal.activity.ActivityOptions
import io.temporal.api.enums.v1.WorkflowIdReusePolicy
import io.temporal.client.WorkflowClient
import io.temporal.client.WorkflowExecutionAlreadyStarted
import io.temporal.client.WorkflowFailedException
import io.temporal.client.WorkflowOptions
import io.temporal.client.WorkflowServiceException
import io.temporal.common.RetryOptions
import io.temporal.failure.ActivityFailure
import io.temporal.failure.ApplicationFailure
import io.temporal.failure.TimeoutFailure
import io.temporal.worker.WorkerFactory
import io.temporal.workflow.Workflow
import io.temporal.workflow.WorkflowInterface
import io.temporal.workflow.WorkflowMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.maxzet2.common.SendResult
import ru.maxzet2.error.ChatBusyException
import ru.maxzet2.error.ChatNotFoundException
import ru.maxzet2.error.InferenceFailedException
import ru.maxzet2.error.InferenceTimeoutException
import ru.maxzet2.error.InferenceUnavailableException
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.MessageNotFoundException
import ru.maxzet2.error.ModelNotFoundException
import ru.maxzet2.error.PersistenceUnavailableException
import ru.maxzet2.error.ServiceException
import ru.maxzet2.error.UserNotFoundException
import ru.maxzet2.error.WorkflowTimeoutException
import ru.maxzet2.error.WorkflowUnavailableException
import java.nio.charset.StandardCharsets
import java.sql.SQLException
import java.sql.SQLTransientException
import java.time.Duration
import java.util.UUID
import kotlin.uuid.Uuid

private const val TASK_QUEUE = "nexo-chat-v1"
private const val WORKFLOW_TYPE = "NexoSendMessageV1"

@Serializable
data class ChatCommand(
    val kind: Kind,
    val model: String,
    val text: String,
    val userId: String? = null,
    val chatId: String? = null,
    val parentId: String? = null,
    val nodeId: String? = null,
    val systemPrompt: String = "",
) {
    enum class Kind { NEW, CONTINUATION, EDIT }
}

@Serializable
internal data class GenerationPayload(
    val model: String,
    val systemPrompt: String,
    val history: List<String>,
)

@Serializable
internal data class PrepareOutcome(
    val input: GenerationPayload? = null,
    val terminal: ChatOutcome? = null,
    val error: String? = null,
    val detail: String? = null,
)

@Serializable
internal data class ModelOutcome(
    val text: String? = null,
    val error: String? = null,
)

@Serializable
internal data class ChatOutcome(
    val result: SendResult? = null,
    val error: String? = null,
    val detail: String? = null,
    val userId: String? = null,
)

@WorkflowInterface
interface ChatWorkflow {
    @WorkflowMethod(name = WORKFLOW_TYPE)
    fun send(
        draftId: String,
        command: String,
    ): String
}

@ActivityInterface
interface ChatActivities {
    fun prepare(
        draftId: String,
        command: String,
    ): String

    fun generate(input: String): String

    fun finish(
        draftId: String,
        outcome: String,
    ): String

    fun notify(
        userId: String,
        chatId: String,
        operationId: String,
        succeeded: Boolean,
    )
}

class ChatWorkflowImpl : ChatWorkflow {
    private val persistence =
        Workflow.newActivityStub(
            ChatActivities::class.java,
            ActivityOptions
                .newBuilder()
                .setStartToCloseTimeout(Duration.ofSeconds(6))
                .setScheduleToCloseTimeout(Duration.ofSeconds(25))
                .setRetryOptions(
                    RetryOptions
                        .newBuilder()
                        .setMaximumAttempts(3)
                        .setDoNotRetry("permanent_persistence_failure")
                        .build(),
                ).build(),
        )

    private val inference =
        Workflow.newActivityStub(
            ChatActivities::class.java,
            ActivityOptions
                .newBuilder()
                .setStartToCloseTimeout(Duration.ofSeconds(24))
                .setScheduleToCloseTimeout(Duration.ofSeconds(30))
                .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(1).build())
                .build(),
        )

    private val delivery =
        Workflow.newActivityStub(
            ChatActivities::class.java,
            ActivityOptions
                .newBuilder()
                .setStartToCloseTimeout(Duration.ofSeconds(4))
                .setScheduleToCloseTimeout(Duration.ofSeconds(16))
                .setRetryOptions(
                    RetryOptions
                        .newBuilder()
                        .setMaximumAttempts(3)
                        .setDoNotRetry("notification_permanent_failure")
                        .build(),
                ).build(),
        )

    override fun send(
        draftId: String,
        command: String,
    ): String {
        val prepared =
            try {
                Json.decodeFromString<PrepareOutcome>(persistence.prepare(draftId, command))
            } catch (e: ActivityFailure) {
                // A prepare attempt can commit before its activity completion reaches Temporal.
                return deliver(finishAfterFailedPrepare(draftId))
            }
        prepared.terminal?.let { return deliver(Json.encodeToString(it)) }
        prepared.error?.let { return Json.encodeToString(ChatOutcome(error = it, detail = prepared.detail)) }
        val outcome =
            try {
                inference.generate(Json.encodeToString(requireNotNull(prepared.input)))
            } catch (e: ActivityFailure) {
                val error = if (e.cause is TimeoutFailure) "inference_timeout" else "inference_failed"
                Json.encodeToString(ModelOutcome(error = error))
            }
        return deliver(
            try {
                persistence.finish(draftId, outcome)
            } catch (e: ActivityFailure) {
                Json.encodeToString(ChatOutcome(error = "persistence_unavailable"))
            },
        )
    }

    private fun deliver(outcome: String): String {
        val terminal = Json.decodeFromString<ChatOutcome>(outcome)
        val result = terminal.result ?: return outcome
        val userId = terminal.userId ?: return outcome
        try {
            delivery.notify(userId, result.chatId.toString(), result.assistantNodeId.toString(), terminal.error == null)
        } catch (e: ActivityFailure) {
            Workflow.getLogger(ChatWorkflowImpl::class.java).warn(
                "notification_delivery_exhausted operationId={} workflowId={}",
                result.assistantNodeId,
                Workflow.getInfo().workflowId,
            )
        }
        return outcome
    }

    private fun finishAfterFailedPrepare(draftId: String): String {
        val error = "persistence_unavailable"
        return try {
            persistence.finish(draftId, Json.encodeToString(ModelOutcome(error = error)))
        } catch (e: ActivityFailure) {
            Json.encodeToString(ChatOutcome(error = error))
        }
    }
}

class ChatActivitiesImpl(
    private val chats: ChatService,
    private val models: RemoteModels,
    private val notifications: RemoteNotifications,
) : ChatActivities {
    override fun prepare(
        draftId: String,
        command: String,
    ): String {
        val id = Uuid.parse(draftId)
        val request = Json.decodeFromString<ChatCommand>(command)
        val outcome =
            try {
                val preparation =
                    persistenceCall {
                        when (request.kind) {
                            ChatCommand.Kind.NEW ->
                                chats.prepareNew(
                                    id,
                                    Uuid.parse(requireNotNull(request.userId)),
                                    request.text,
                                    request.model,
                                    request.systemPrompt,
                                )
                            ChatCommand.Kind.CONTINUATION ->
                                chats.prepareContinuation(
                                    id,
                                    Uuid.parse(requireNotNull(request.chatId)),
                                    Uuid.parse(requireNotNull(request.parentId)),
                                    request.text,
                                    request.model,
                                    owner = request.userId?.let(Uuid::parse),
                                )
                            ChatCommand.Kind.EDIT ->
                                chats.prepareEdit(
                                    id,
                                    Uuid.parse(requireNotNull(request.nodeId)),
                                    request.text,
                                    request.model,
                                    owner = request.userId?.let(Uuid::parse),
                                )
                        }
                    }
                when (preparation) {
                    is GenerationPreparation.Ready -> {
                        val input = preparation.input
                        PrepareOutcome(input = GenerationPayload(input.model, input.systemPrompt, input.history))
                    }
                    is GenerationPreparation.Finished -> PrepareOutcome(terminal = preparation.generation.toOutcome())
                }
            } catch (e: ServiceException) {
                PrepareOutcome(error = e.code, detail = if (e is InvalidRequestException) e.message else null)
            }
        return Json.encodeToString(outcome)
    }

    override fun generate(input: String): String {
        val payload = Json.decodeFromString<GenerationPayload>(input)
        val outcome =
            try {
                ModelOutcome(runBlocking { models.generate(GenerationInput(payload.model, payload.systemPrompt, payload.history)) })
            } catch (e: ServiceException) {
                ModelOutcome(error = e.code)
            }
        return Json.encodeToString(outcome)
    }

    override fun finish(
        draftId: String,
        outcome: String,
    ): String {
        val generation = Json.decodeFromString<ModelOutcome>(outcome)
        val result =
            try {
                persistenceCall { chats.finish(Uuid.parse(draftId), generation.text, generation.error) }
            } catch (e: MessageNotFoundException) {
                if (generation.error != "persistence_unavailable") throw e
                return Json.encodeToString(ChatOutcome(error = generation.error))
            }
        return Json.encodeToString(result.toOutcome())
    }

    override fun notify(
        userId: String,
        chatId: String,
        operationId: String,
        succeeded: Boolean,
    ) {
        try {
            runBlocking { notifications.record(userId, chatId, operationId, succeeded) }
        } catch (e: StatusException) {
            if (e.status.code in setOf(Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED)) {
                throw ApplicationFailure.newFailure("Notifications temporarily unavailable", "notification_transient_failure")
            }
            throw ApplicationFailure.newNonRetryableFailure("Notification rejected", "notification_permanent_failure")
        }
    }

    private fun StoredGeneration.toOutcome() = ChatOutcome(result = result, error = error, userId = userId)

    private inline fun <T> persistenceCall(block: () -> T): T =
        try {
            block()
        } catch (e: SQLException) {
            val isTemporary =
                generateSequence<Throwable>(e) { it.cause }.filterIsInstance<SQLException>().any {
                    val state = it.sqlState.orEmpty()
                    it is SQLTransientException ||
                        state.startsWith("08") ||
                        state.startsWith("40") ||
                        state in setOf("55P03", "57014", "57P01", "57P02", "57P03")
                }
            if (isTemporary) throw ApplicationFailure.newFailure("Database temporarily unavailable", "transient_persistence_failure")
            throw ApplicationFailure.newNonRetryableFailure("Database operation failed", "permanent_persistence_failure")
        } catch (e: ServiceException) {
            throw e
        } catch (e: Exception) {
            throw ApplicationFailure.newNonRetryableFailure("Database operation failed", "permanent_persistence_failure")
        }
}

class ChatWorkflows(
    private val client: WorkflowClient,
) {
    fun startWorker(activities: ChatActivities): WorkerFactory =
        WorkerFactory.newInstance(client).also { factory ->
            val worker = factory.newWorker(TASK_QUEUE)
            worker.registerWorkflowImplementationTypes(ChatWorkflowImpl::class.java)
            worker.registerActivitiesImplementations(activities)
            factory.start()
        }

    suspend fun send(
        command: ChatCommand,
        idempotencyKey: String?,
    ): SendResult {
        val encoded = Json.encodeToString(command)
        val id =
            if (idempotencyKey == null) {
                Uuid.random().toString()
            } else {
                val key = Uuid.parseOrNull(idempotencyKey) ?: throw InvalidRequestException("Idempotency-Key must be a UUID")
                UUID.nameUUIDFromBytes("$key:$encoded".toByteArray(StandardCharsets.UTF_8)).toString()
            }
        val workflowId = "chat-$id"
        val options =
            WorkflowOptions
                .newBuilder()
                .setWorkflowId(workflowId)
                .setTaskQueue(TASK_QUEUE)
                .setWorkflowExecutionTimeout(Duration.ofMinutes(5))
                .setWorkflowIdReusePolicy(WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE)
                .build()
        val workflow = client.newUntypedWorkflowStub(WORKFLOW_TYPE, options)
        val result =
            try {
                withTimeoutOrNull(105_000) {
                    withContext(Dispatchers.IO) {
                        try {
                            workflow.start(id, encoded)
                        } catch (_: WorkflowExecutionAlreadyStarted) {
                        }
                    }
                    client.newUntypedWorkflowStub(workflowId).getResultAsync(String::class.java).await()
                } ?: throw WorkflowTimeoutException()
            } catch (e: WorkflowFailedException) {
                if (e.cause is TimeoutFailure) throw WorkflowTimeoutException()
                throw e
            } catch (e: WorkflowServiceException) {
                throw WorkflowUnavailableException(e)
            }
        val outcome = Json.decodeFromString<ChatOutcome>(result)
        val failure = IllegalStateException("Chat workflow activity failed")
        when (outcome.error) {
            null -> return requireNotNull(outcome.result)
            "invalid_request" -> throw InvalidRequestException(outcome.detail ?: "Invalid generation input")
            "chat_busy" -> throw ChatBusyException()
            "chat_not_found" -> throw ChatNotFoundException(requireNotNull(command.chatId ?: command.nodeId))
            "message_not_found" -> throw MessageNotFoundException(requireNotNull(command.parentId ?: command.nodeId))
            "model_not_found" -> throw ModelNotFoundException(command.model)
            "user_not_found" -> throw UserNotFoundException(requireNotNull(command.userId))
            "inference_timeout" -> throw InferenceTimeoutException(failure)
            "workflow_timeout" -> throw WorkflowTimeoutException()
            "inference_unavailable" -> throw InferenceUnavailableException(failure)
            "persistence_unavailable" -> throw PersistenceUnavailableException(failure)
            else -> throw InferenceFailedException(failure)
        }
    }
}
