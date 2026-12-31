package io.writeopia.structured

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The shape of a JSON answer. The properties of an object keep their order: the model writes them
 * in that order, so what comes first can guide what follows.
 */
sealed interface JsonShape {
    data object Text : JsonShape

    data class Choice(val values: List<String>) : JsonShape

    data class Items(val item: JsonShape, val count: IntRange) : JsonShape

    data class Fields(val properties: List<Pair<String, JsonShape>>) : JsonShape {
        constructor(vararg properties: Pair<String, JsonShape>) : this(properties.toList())
    }

    /** As a JSON Schema document. */
    fun schema(): JsonObject = when (this) {
        Text -> buildJsonObject { put("type", "string") }

        is Choice -> buildJsonObject {
            put("type", "string")
            putJsonArray("enum") { values.forEach { add(it) } }
        }

        is Items -> buildJsonObject {
            put("type", "array")
            put("minItems", count.first)
            put("maxItems", count.last)
            put("items", item.schema())
        }

        is Fields -> buildJsonObject {
            put("type", "object")
            putJsonObject("properties") { properties.forEach { (name, shape) -> put(name, shape.schema()) } }
            putJsonArray("required") { properties.forEach { (name, _) -> add(name) } }
        }
    }
}

data class StructuredRequest(
    val system: String,
    /** What stays the same between calls goes first, so the model doesn't read it again. */
    val prompt: String,
    val shape: JsonShape,
    val maxTokens: Int,
)

/** The model answered, but not with what was asked: worth asking again. */
class StructuredAnswerException(val reason: String) : Exception(reason)

/** The server of the local AI can't be reached. */
class LocalAiUnreachableException(cause: Throwable) : Exception(cause.message, cause)

/** An AI that answers with JSON of a given shape. */
interface StructuredAi {
    /** The computer the model runs on, when it isn't this one: what is asked is sent there. */
    val otherComputer: String?

    /** The JSON of the answer. Throws [StructuredAnswerException] or [LocalAiUnreachableException]. */
    suspend fun generate(request: StructuredRequest): String

    /** Loads the model, for a request that is likely to come. */
    suspend fun prewarm()
}

/** Asks, and once more with what was wrong when [read] refuses the answer. */
suspend fun <T> StructuredAi.ask(
    system: String,
    prompt: String,
    shape: JsonShape,
    maxTokens: Int,
    read: (answer: String, isLastTry: Boolean) -> T,
): T = try {
    read(generate(StructuredRequest(system, prompt, shape, maxTokens)), false)
} catch (e: StructuredAnswerException) {
    val again = "$prompt\n\nYour last answer was refused: ${e.reason}"
    read(generate(StructuredRequest(system, again, shape, maxTokens)), true)
}
