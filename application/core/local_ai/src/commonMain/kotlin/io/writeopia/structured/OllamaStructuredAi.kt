package io.writeopia.structured

import io.writeopia.api.LocalAiApi
import kotlinx.coroutines.CancellationException

/** JSON answers from a model running in Ollama or llmman. */
class OllamaStructuredAi(
    private val api: LocalAiApi,
    private val url: String,
    private val model: String,
) : StructuredAi {
    override val otherComputer: String? = otherComputerOf(url)

    override suspend fun generate(request: StructuredRequest): String = api.structuredReply(model, request, url)

    override suspend fun prewarm() {
        try {
            api.loadModel(model, url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Only a head start: the first question says what is wrong.
        }
    }
}
