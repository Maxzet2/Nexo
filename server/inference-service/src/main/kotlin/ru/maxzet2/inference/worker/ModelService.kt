package ru.maxzet2.inference.worker

import kotlinx.coroutines.ensureActive
import ru.maxzet2.common.ModelInput
import ru.maxzet2.inference.InferenceEngine
import ru.maxzet2.tokenizer.TokenizerRegistry
import kotlin.coroutines.coroutineContext

class ModelService(
    private val engine: InferenceEngine,
    private val tokenizers: TokenizerRegistry,
) {
    private val maxPromptContextTokens =
        System.getenv("PROMPT_CONTEXT_TOKENS")?.toIntOrNull() ?: 4096

    private val eosByModel = mapOf("gpt2" to 50256L)

    fun listAvailable() = engine.listModels()

    suspend fun generate(
        modelName: String,
        systemPrompt: String,
        history: List<String>,
        maxTokens: Int,
    ): String {
        val tokenizer = tokenizers.forModel(modelName)
        val eos = eosByModel[modelName] ?: tokenizer.eosTokenId()?.toLong()

        val promptIds =
            tokenizer
                .encode(buildPrompt(systemPrompt, history))
                .inputIds
                .takeLast(maxPromptContextTokens)
                .toLongArray()
        val ids = promptIds.toMutableList()

        repeat(maxTokens) {
            coroutineContext.ensureActive()
            val out =
                engine.inferLogits(
                    modelName,
                    ModelInput(
                        inputIds = ids.toLongArray(),
                        attentionMask = LongArray(ids.size) { 1L },
                    ),
                )
            val from = (ids.size - 1) * out.vocabSize
            val next = argmax(out.values, from, out.vocabSize)

            if (next == eos) return tokenizer.decode(ids.drop(promptIds.size).toLongArray())
            ids += next
        }

        return tokenizer.decode(ids.drop(promptIds.size).toLongArray())
    }

    private fun argmax(
        a: FloatArray,
        from: Int,
        len: Int,
    ): Long {
        var best = from
        for (i in from until from + len) if (a[i] > a[best]) best = i
        return (best - from).toLong()
    }

    private fun buildPrompt(
        systemPrompt: String,
        history: List<String>,
    ): String =
        buildString {
            if (systemPrompt.isNotBlank()) {
                appendLine(systemPrompt.trim())
                appendLine()
            }
            for (m in history) {
                appendLine(m)
            }
        }
}
