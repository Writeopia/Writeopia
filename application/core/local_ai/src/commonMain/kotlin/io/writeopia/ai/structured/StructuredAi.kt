package io.writeopia.ai.structured

import kotlinx.serialization.json.JsonPrimitive

/**
 * The shape of a JSON answer. The properties of an object keep their order: the model writes them
 * in that order, so what comes first can guide what follows.
 */
sealed interface JsonShape {
    data object Text : JsonShape

    data object Number : JsonShape

    data class Choice(val values: List<String>) : JsonShape

    data class Items(val item: JsonShape, val count: IntRange) : JsonShape

    data class Object(val properties: List<Pair<String, JsonShape>>) : JsonShape {
        constructor(vararg properties: Pair<String, JsonShape>) : this(properties.toList())
    }

    /** As a JSON Schema document. */
    fun schema(): String = when (this) {
        Text -> """{"type":"string"}"""
        Number -> """{"type":"integer"}"""
        is Choice -> """{"type":"string","enum":[${values.joinToString(",", transform = ::quoted)}]}"""
        is Items -> """{"type":"array","minItems":${count.first},"maxItems":${count.last},"items":${item.schema()}}"""
        is Object -> {
            val all = properties.joinToString(",") { (name, shape) -> "${quoted(name)}:${shape.schema()}" }
            val names = properties.joinToString(",") { (name, _) -> quoted(name) }
            """{"type":"object","properties":{$all},"required":[$names]}"""
        }
    }

    companion object {
        /** [text] as a JSON string, with its quotes. */
        fun quoted(text: String): String = JsonPrimitive(text).toString()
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

/** Nothing answers where the local AI should be. */
class LocalAiUnreachableException(cause: Throwable) : Exception("The local AI can't be reached.", cause)

/** An AI that answers with JSON of a given shape. */
interface StructuredAi {
    /**
     * The JSON as text. Throws [StructuredAnswerException] for an answer that can't be used and
     * [LocalAiUnreachableException] when there is no one to ask.
     */
    suspend fun generate(request: StructuredRequest): String

    /** Loads the model, for a request that is likely to come. Never fails. */
    suspend fun prewarm()
}

/**
 * Asks, and once more with what was wrong when [read] refuses the answer. [read] is told when it is
 * the last try, to accept what it can.
 */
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
