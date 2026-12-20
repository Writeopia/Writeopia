package io.writeopia.api.presentationassistant

import io.writeopia.api.aiinterview.InterviewJson
import io.writeopia.api.aiinterview.InterviewJson.string
import io.writeopia.api.aiinterview.InterviewQuestions
import io.writeopia.app.dto.ai.PresentationInterviewResponse
import kotlinx.serialization.json.JsonObject

/**
 * Reads what the model answered into the next step of the presentation interview: a question with
 * 2 to 4 options ([InterviewQuestions]), or the brief with its title. Null when the answer can't
 * be used (not JSON, a question when the interview must conclude, fewer than 2 options, no brief).
 */
object PresentationInterviewParser {

    private const val MIN_TITLE_LENGTH = 3

    fun parse(answer: String?, mustConclude: Boolean): PresentationInterviewResponse? {
        val element = InterviewJson.parseObject(answer) ?: return null

        return when (element.string("type")) {
            "brief" -> brief(element)
            "question" -> if (mustConclude) null else question(element)
            else -> null
        }
    }

    private fun question(element: JsonObject): PresentationInterviewResponse? =
        InterviewQuestions.parse(element, PresentationInterviewPrompt.MAX_TEXT_LENGTH)?.let {
            PresentationInterviewResponse(question = it.question, options = it.options)
        }

    private fun brief(element: JsonObject): PresentationInterviewResponse? {
        val brief = element.string("brief")?.trim()?.take(PresentationInterviewPrompt.MAX_BRIEF_LENGTH)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val title = element.string("title")?.trim()?.take(PresentationInterviewPrompt.MAX_TITLE_LENGTH)?.trim()
            ?.takeIf { it.length >= MIN_TITLE_LENGTH }
            ?: return null

        return PresentationInterviewResponse(title = title, brief = brief)
    }
}
