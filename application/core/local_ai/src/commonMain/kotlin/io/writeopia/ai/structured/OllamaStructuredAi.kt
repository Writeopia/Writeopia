package io.writeopia.ai.structured

import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import io.writeopia.api.LocalAiException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.cancellation.CancellationException

/** The [model] of the Ollama server at [url]. */
class OllamaStructuredAi(
    private val client: HttpClient,
    private val url: String,
    private val model: String,
) : StructuredAi {

    /** Thinking is off: it would take longer than the answer. */
    override suspend fun generate(request: StructuredRequest): String {
        // By hand, to keep the order of the properties of the schema.
        val body = """
            {"model":${text(model)},"stream":false,"think":false,"keep_alive":"$KEEP_ALIVE",
            "options":{"num_ctx":$CONTEXT,"num_predict":${request.maxTokens},"temperature":0.4},
            "messages":[{"role":"system","content":${text(request.system)}},{"role":"user","content":${text(request.prompt)}}],
            "format":${request.shape.schema()}}
        """.trimIndent()
        val answer = post("api/chat", body)
        if (answer["done_reason"]?.jsonPrimitive?.contentOrNull == "length") {
            throw StructuredAnswerException("The answer was too long.")
        }
        return (answer["message"] as? JsonObject)?.get("content")?.jsonPrimitive?.contentOrNull
            ?: throw StructuredAnswerException("The answer was empty.")
    }

    override suspend fun prewarm() {
        try {
            post("api/generate", """{"model":${text(model)},"keep_alive":"$KEEP_ALIVE","options":{"num_ctx":$CONTEXT}}""")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The first question tells what is wrong.
        }
    }

    private suspend fun post(path: String, json: String): JsonObject {
        val (status, answer) = try {
            val response = client.post("${url.trimEnd('/')}/$path") { setBody(TextContent(json, ContentType.Application.Json)) }
            response.status to response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw LocalAiUnreachableException(e)
        }
        val body = runCatching { Json.parseToJsonElement(answer).jsonObject }.getOrNull()
        if (!status.isSuccess()) {
            throw LocalAiException(
                body?.get("error")?.jsonPrimitive?.contentOrNull ?: "Local AI answered with status ${status.value}."
            )
        }
        return body ?: throw StructuredAnswerException("The answer was not JSON.")
    }

    private fun text(value: String) = JsonShape.quoted(value)

    private companion object {
        /**
         * Enough for a presentation's source and one answer. Set because Ollama silently drops the
         * start of a prompt that doesn't fit; the same for every call, or the model loads again.
         */
        const val CONTEXT = 8_192
        const val KEEP_ALIVE = "10m"
    }
}
