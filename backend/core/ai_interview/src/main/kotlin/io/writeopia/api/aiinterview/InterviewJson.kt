package io.writeopia.api.aiinterview

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Reading the JSON object a model answered with, code fences and all. */
object InterviewJson {

    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    /** The object the model answered, or null when it isn't one. */
    fun parseObject(answer: String?): JsonObject? {
        if (answer.isNullOrBlank()) return null
        return try {
            json.parseToJsonElement(stripCodeFences(answer.trim())) as? JsonObject
        } catch (e: Exception) {
            null
        }
    }

    fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            ?: emptyList()

    private fun stripCodeFences(text: String): String {
        if (!text.startsWith("```")) return text
        val withoutStart = text.removePrefix("```").substringAfter("\n", missingDelimiterValue = "")
        return withoutStart.removeSuffix("```").trim()
    }
}
