package io.writeopia.app.dto.ai

import kotlinx.serialization.Serializable

/** One question of the workspace interview and what the person answered. */
@Serializable
data class InterviewAnswer(
    val question: String,
    val answer: String,
)

/**
 * The workspace interview so far: every question asked when creating a workspace and its answer,
 * in order, and the person's languages (BCP 47 tags, preferred first), so the AI asks in them.
 */
@Serializable
data class WorkspaceInterviewRequest(
    val answers: List<InterviewAnswer>,
    val languages: List<String> = emptyList(),
)

/**
 * What the AI does next: either one more [question] with its [options] (the app adds the free-text
 * option itself), or, once it knows enough, the [summary] of what it learned, the points of it
 * ([learned]) and a name for the workspace ([workspaceName]). [error] when it could do neither.
 */
@Serializable
data class WorkspaceInterviewResponse(
    val question: String? = null,
    val options: List<String> = emptyList(),
    val summary: String? = null,
    val learned: List<String> = emptyList(),
    val workspaceName: String? = null,
    val error: String? = null,
)
