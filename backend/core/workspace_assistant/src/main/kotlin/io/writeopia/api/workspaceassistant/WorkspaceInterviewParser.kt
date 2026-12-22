package io.writeopia.api.workspaceassistant

import io.writeopia.api.aiinterview.InterviewJson
import io.writeopia.api.aiinterview.InterviewJson.string
import io.writeopia.api.aiinterview.InterviewQuestions
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.dto.ai.WorkspaceStructure
import kotlinx.serialization.json.JsonObject

/**
 * Reads what the model answered into the next step of the interview: a question with 2 to 4
 * options ([InterviewQuestions]), or the workspace it proposes (folders and template documents,
 * cleaned up by [WorkspaceStructureRules]). Null when the answer can't be used (not JSON, no
 * question, a question when the interview must conclude, fewer than 2 options, an empty workspace).
 */
object WorkspaceInterviewParser {

    const val MIN_OPTIONS = InterviewQuestions.MIN_OPTIONS
    const val MAX_OPTIONS = InterviewQuestions.MAX_OPTIONS
    private const val MAX_NAME_LENGTH = 30

    fun parse(answer: String?, mustConclude: Boolean): WorkspaceInterviewResponse? {
        val element = InterviewJson.parseObject(answer) ?: return null

        return when (element.string("type")) {
            "workspace" -> workspace(element)
            "question" -> if (mustConclude) null else question(element)
            else -> null
        }
    }

    private fun question(element: JsonObject): WorkspaceInterviewResponse? =
        InterviewQuestions.parse(element, WorkspaceInterviewPrompt.MAX_TEXT_LENGTH)?.let {
            WorkspaceInterviewResponse(question = it.question, options = it.options)
        }

    private fun workspace(element: JsonObject): WorkspaceInterviewResponse? {
        val structure = try {
            InterviewJson.json.decodeFromJsonElement(WorkspaceStructure.serializer(), element)
        } catch (e: Exception) {
            null
        }?.let(WorkspaceStructureRules::sanitize) ?: return null
        if (WorkspaceStructureRules.isEmpty(structure)) return null

        val name = element.string("workspaceName")?.trim()?.take(MAX_NAME_LENGTH)?.trim()?.takeIf { it.isNotEmpty() }

        return WorkspaceInterviewResponse(structure = structure, workspaceName = name)
    }
}
