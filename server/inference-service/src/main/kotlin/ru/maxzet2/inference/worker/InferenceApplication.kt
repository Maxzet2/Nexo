package ru.maxzet2.inference.worker

import io.grpc.ServerBuilder
import io.grpc.Status
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import ru.maxzet2.dto.EngineModel
import ru.maxzet2.error.InferenceFailedException
import ru.maxzet2.error.InferenceTimeoutException
import ru.maxzet2.error.InferenceUnavailableException
import ru.maxzet2.error.InvalidRequestException
import ru.maxzet2.error.ModelNotFoundException
import ru.maxzet2.inference.rpc.AvailableModel
import ru.maxzet2.inference.rpc.GenerateReply
import ru.maxzet2.inference.rpc.GenerateRequest
import ru.maxzet2.inference.rpc.ListModelsReply
import ru.maxzet2.inference.rpc.ListModelsRequest
import ru.maxzet2.inference.rpc.ModelInferenceGrpcKt
import ru.maxzet2.inference.triton.GrpcClient
import ru.maxzet2.inference.triton.HttpClient
import ru.maxzet2.inference.triton.TritonEngine
import ru.maxzet2.tokenizer.TokenizerRegistry
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.isNotEmpty()) {
        require(args.first() == "tools") { "Unknown inference-service command" }
        exitProcess(runToolCommand(args.drop(1)))
    }

    val parallelism = (System.getenv("GENERATION_PARALLELISM")?.toInt() ?: 1).also { require(it > 0) }
    val port = System.getenv("MODEL_RPC_PORT")?.toInt() ?: 50051
    val provider =
        when (System.getenv("MODEL_PROVIDER") ?: "triton") {
            "test" -> TestProvider
            "triton" -> {
                val host = System.getenv("INFERENCE_HOST") ?: "inference-server"
                val grpcPort = System.getenv("INFERENCE_GRPC_PORT")?.toInt() ?: 8001
                val httpPort = System.getenv("INFERENCE_HTTP_PORT")?.toInt() ?: 8000
                val engine = TritonEngine(GrpcClient(host, grpcPort), HttpClient("http://$host:$httpPort"))
                val tokens = TokenizerRegistry(Path.of(System.getenv("MODEL_DOCKER_DIR") ?: "/models"))
                val models = ModelService(engine, tokens)
                ModelProvider(models::listAvailable, models::generate, engine::close)
            }
            else -> error("Unknown MODEL_PROVIDER")
        }
    val server =
        try {
            ServerBuilder
                .forPort(port)
                .addService(InferenceRpc(provider, parallelism))
                .build()
                .start()
        } catch (e: Exception) {
            provider.close()
            throw e
        }

    Runtime.getRuntime().addShutdownHook(
        Thread {
            try {
                server.shutdown()
                if (!server.awaitTermination(25, TimeUnit.SECONDS)) {
                    server.shutdownNow()
                    server.awaitTermination(3, TimeUnit.SECONDS)
                }
            } finally {
                provider.close()
            }
        },
    )
    server.awaitTermination()
}

private data class ModelProvider(
    val list: () -> List<EngineModel>,
    val generate: suspend (String, String, List<String>, Int) -> String,
    val close: () -> Unit,
)

private val TestProvider =
    ModelProvider(
        list = { listOf(EngineModel("test-model", "READY"), EngineModel("test-unavailable", "READY")) },
        generate = { model, _, history, _ ->
            when (model) {
                "test-model" -> "Test reply: ${history.last()}"
                "test-drain" -> {
                    delay(3_000)
                    "Test reply: ${history.last()}"
                }
                "test-slow" -> {
                    delay(30_000)
                    error("The test model should be cancelled before this point")
                }
                "test-unavailable" -> throw InferenceUnavailableException(IllegalStateException("Test outage"))
                else -> throw ModelNotFoundException(model)
            }
        },
        close = {},
    )

private class InferenceRpc(
    private val provider: ModelProvider,
    parallelism: Int,
) : ModelInferenceGrpcKt.ModelInferenceCoroutineImplBase() {
    private val slots = Semaphore(parallelism)
    private val logger = Logger.getLogger(javaClass.name)

    override suspend fun generate(request: GenerateRequest): GenerateReply =
        mapErrors {
            require(request.model.isNotBlank() && request.historyCount > 0 && request.maxTokens in 1..256) {
                "Invalid generation input"
            }
            slots.withPermit {
                val result =
                    withContext(Dispatchers.IO) {
                        provider.generate(request.model, request.systemPrompt, request.historyList, request.maxTokens)
                    }
                GenerateReply.newBuilder().setText(result).build()
            }
        }

    override suspend fun listModels(request: ListModelsRequest): ListModelsReply =
        mapErrors {
            val models = withContext(Dispatchers.IO) { provider.list() }
            ListModelsReply
                .newBuilder()
                .addAllModels(
                    models.map {
                        AvailableModel
                            .newBuilder()
                            .setId(it.id)
                            .setState(it.state)
                            .build()
                    },
                ).build()
        }

    private inline fun <T> mapErrors(block: () -> T): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val status =
                when (e) {
                    is InvalidRequestException, is IllegalArgumentException -> Status.INVALID_ARGUMENT
                    is ModelNotFoundException -> Status.NOT_FOUND
                    is InferenceUnavailableException -> Status.UNAVAILABLE
                    is InferenceTimeoutException -> Status.DEADLINE_EXCEEDED
                    is InferenceFailedException -> Status.INTERNAL
                    else -> {
                        logger.log(Level.WARNING, "Unexpected model provider failure", e)
                        Status.INTERNAL
                    }
                }
            throw status.asException()
        }
}
