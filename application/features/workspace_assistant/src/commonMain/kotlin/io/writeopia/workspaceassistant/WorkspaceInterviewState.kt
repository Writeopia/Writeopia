package io.writeopia.workspaceassistant

import io.writeopia.app.dto.ai.InterviewAnswer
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
 * waiting for an answer ([pendingQuestion]), and once the AI concluded, its [summary], the points
 * it [learned] and the [workspaceName] it suggested.
 */
@Serializable
data class WorkspaceInterviewState(
    val status: InterviewStatus = InterviewStatus.IN_PROGRESS,
    val answers: List<InterviewAnswer> = emptyList(),
    val pendingQuestion: InterviewQuestion? = null,
    val summary: String? = null,
    val learned: List<String> = emptyList(),
    val workspaceName: String? = null,
    val updatedAt: Long = 0,
)
