package io.writeopia.workspaceassistant

import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceStructure
import kotlinx.serialization.Serializable

@Serializable
enum class InterviewStatus { IN_PROGRESS, SKIPPED, COMPLETED }

/** A question of the interview and its options, the free-text option aside (the screen adds it). */
@Serializable
data class InterviewQuestion(
    val text: String,
    val options: List<String>,
)

/**
 * The workspace interview as kept on the device: the questions answered so far, the question
 * waiting for an answer ([pendingQuestion]), and once the AI concluded, the [structure] of the
 * workspace it proposed (folders and template documents) and the [workspaceName] it suggested.
 */
@Serializable
data class WorkspaceInterviewState(
    val status: InterviewStatus = InterviewStatus.IN_PROGRESS,
    val answers: List<InterviewAnswer> = emptyList(),
    val pendingQuestion: InterviewQuestion? = null,
    val structure: WorkspaceStructure? = null,
    val workspaceName: String? = null,
    val updatedAt: Long = 0,
)
