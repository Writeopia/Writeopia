package io.writeopia.api.aiinterview

import io.writeopia.api.aiinterview.InterviewJson.string
import io.writeopia.api.aiinterview.InterviewJson.strings
import kotlinx.serialization.json.JsonObject

/** A question of an interview with the options the model offered (the app adds the free-text one). */
data class InterviewQuestion(val question: String, val options: List<String>)

/**
 * Reads a question of an interview from the model's JSON (`{"type": "question", "question": "...",
 * "options": [...]}`): 2 to 4 options, without the "other" or "describe it" ones the model may add
 * anyway (the app has its own free-text option). Null when the question can't be used.
 */
object InterviewQuestions {

    const val MIN_OPTIONS = 2
    const val MAX_OPTIONS = 4

    /** The shape the prompts ask for. */
    const val QUESTION_SHAPE = """{"type": "question", "question": "...", "options": ["...", "..."]}"""

    /** The rule every interview prompt gives about the options. */
    const val OPTIONS_RULE =
        "- Each question is short (one sentence) and comes with 2 to 4 short options, the likeliest " +
            "answers. Do not add an \"other\" or \"describe it\" option: the app adds a free-text " +
            "option itself."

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

    /** The question in [element], each text at most [maxTextLength] (the next request refuses longer ones). */
    fun parse(element: JsonObject, maxTextLength: Int): InterviewQuestion? {
        val question = element.string("question")?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= maxTextLength }
            ?: return null
        val options = element.strings("options")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= maxTextLength && !isFreeText(it) }
            .distinctBy { it.lowercase() }
            .take(MAX_OPTIONS)
        if (options.size < MIN_OPTIONS) return null

        return InterviewQuestion(question, options)
    }

    fun isFreeText(option: String): Boolean {
        val lower = option.lowercase()
        return freeTextHints.any { hint -> lower == hint || lower.startsWith("$hint ") || lower.startsWith("$hint:") } ||
            lower.contains("describe")
    }
}
