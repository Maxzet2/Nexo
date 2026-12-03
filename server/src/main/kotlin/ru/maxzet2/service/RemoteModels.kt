package ru.maxzet2.service

import io.grpc.ManagedChannelBuilder
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.delay
import ru.maxzet2.dto.EngineModel
import ru.maxzet2.error.InferenceFailedException
import ru.maxzet2.error.InferenceTimeoutException
import ru.maxzet2.error.InferenceUnavailableException
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.ModelNotFoundException
import ru.maxzet2.inference.rpc.GenerateRequest
import ru.maxzet2.inference.rpc.ListModelsRequest
import ru.maxzet2.inference.rpc.ModelInferenceGrpcKt
import java.util.concurrent.TimeUnit

class RemoteModels(
    target: String,
) : AutoCloseable {
    private val channel =
        ManagedChannelBuilder
            .forTarget(target)
            .usePlaintext()
            .disableRetry()
            .build()
    private val stub = ModelInferenceGrpcKt.ModelInferenceCoroutineStub(channel)

    suspend fun generate(input: GenerationInput): String =
        try {
            val request =
                GenerateRequest
                    .newBuilder()
                    .setModel(input.model)
                    .setSystemPrompt(input.systemPrompt)
                    .addAllHistory(input.history)
                    .setMaxTokens(10)
                    .build()
            stub.withDeadlineAfter(20, TimeUnit.SECONDS).generate(request).text
        } catch (e: StatusException) {
            throw modelFailure(e, input.model)
        }

    suspend fun listAvailable(): List<EngineModel> =
        try {
            val models =
                try {
                    listModels()
                } catch (e: StatusException) {
                    if (e.status.code != Status.Code.UNAVAILABLE) throw e
                    delay(150)
                    listModels()
                }
            models.modelsList.map { EngineModel(it.id, it.state) }
        } catch (e: StatusException) {
            throw modelFailure(e)
        }

    private suspend fun listModels() =
        stub
            .withDeadlineAfter(2, TimeUnit.SECONDS)
            .listModels(ListModelsRequest.getDefaultInstance())

    private fun modelFailure(
        error: StatusException,
        model: String? = null,
    ) = when (error.status.code) {
        Status.Code.UNAVAILABLE -> InferenceUnavailableException(error)
        Status.Code.DEADLINE_EXCEEDED -> InferenceTimeoutException(error)
        Status.Code.NOT_FOUND -> if (model != null) ModelNotFoundException(model) else InferenceFailedException(error)
        Status.Code.INVALID_ARGUMENT -> InvalidRequestException("Invalid generation input")
        else -> InferenceFailedException(error)
    }

    override fun close() {
        channel.shutdown()
        if (!channel.awaitTermination(2, TimeUnit.SECONDS)) channel.shutdownNow()
    }
}
