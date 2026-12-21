package io.writeopia.app.dto.ai

import kotlinx.serialization.Serializable

/**
 * One question of an AI interview (the workspace assistant, the presentation assistant) and what
 * the person answered.
 */
@Serializable
data class InterviewAnswer(
    val question: String,
    val answer: String,
)
