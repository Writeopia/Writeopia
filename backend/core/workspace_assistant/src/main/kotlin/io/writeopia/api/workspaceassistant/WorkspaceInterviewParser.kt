package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.dto.ai.WorkspaceStructure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads what the model answered into the next step of the interview: a question with 2 to 4
 * options, or the workspace it proposes (folders and template documents, cleaned up by
 * [WorkspaceStructureRules]). Null when the answer can't be used (not JSON, no question, a
 * question when the interview must conclude, fewer than 2 options, an empty workspace).
 */
object WorkspaceInterviewParser {

    const val MIN_OPTIONS = 2
    const val MAX_OPTIONS = 4
    private const val MAX_NAME_LENGTH = 30

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    /** Options the app already offers as its own free-text option, which the model may add anyway. */
    private val freeTextHints = listOf(
        "other",
        "something else",
        "describe",
        "let me explain",
        "outro",
        "outra",
        "otro",
        "otra",
        "autre",
        "andere",
        "altro",
    )

    fun parse(answer: String?, mustConclude: Boolean): WorkspaceInterviewResponse? {
        if (answer.isNullOrBlank()) return null
        val element = try {
            json.parseToJsonElement(stripCodeFences(answer.trim())) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null

        return when (element.string("type")) {
            "workspace" -> workspace(element)
            "question" -> if (mustConclude) null else question(element)
            else -> null
        }
    }

    private fun question(element: JsonObject): WorkspaceInterviewResponse? {
        // Questions and options go back in the next request, which refuses longer texts.
        val question = element.string("question")?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= WorkspaceInterviewPrompt.MAX_TEXT_LENGTH }
            ?: return null
        val options = element.strings("options")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= WorkspaceInterviewPrompt.MAX_TEXT_LENGTH && !isFreeText(it) }
            .distinctBy { it.lowercase() }
            .take(MAX_OPTIONS)
        if (options.size < MIN_OPTIONS) return null

        return WorkspaceInterviewResponse(question = question, options = options)
    }

    private fun workspace(element: JsonObject): WorkspaceInterviewResponse? {
        val structure = try {
            json.decodeFromJsonElement(WorkspaceStructure.serializer(), element)
        } catch (e: Exception) {
            null
        }?.let(WorkspaceStructureRules::sanitize) ?: return null
        if (WorkspaceStructureRules.isEmpty(structure)) return null

        val name = element.string("workspaceName")?.trim()?.take(MAX_NAME_LENGTH)?.trim()?.takeIf { it.isNotEmpty() }

        return WorkspaceInterviewResponse(structure = structure, workspaceName = name)
    }

    private fun isFreeText(option: String): Boolean {
        val lower = option.lowercase()
        return freeTextHints.any { hint -> lower == hint || lower.startsWith("$hint ") || lower.startsWith("$hint:") } ||
            lower.contains("describe")
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            ?: emptyList()

    private fun stripCodeFences(text: String): String {
        if (!text.startsWith("```")) return text
        val withoutStart = text.removePrefix("```").substringAfter("\n", missingDelimiterValue = "")
        return withoutStart.removeSuffix("```").trim()
    }
}
