package io.writeopia.app.dto.ai

import kotlinx.serialization.Serializable

/**
 * The presentation interview so far: the person's explanation of the presentation they want (the
 * first answer) and every later question with its answer, in order, and the person's languages
 * (BCP 47 tags, preferred first), so the AI asks in them.
 */
@Serializable
data class PresentationInterviewRequest(
    val answers: List<InterviewAnswer>,
    val languages: List<String> = emptyList(),
)

/**
 * What the AI does next: either one more [question] with its [options] (the app adds the free-text
 * option itself), or, once it knows enough, the presentation to make: its [title] and its [brief]
 * (what the presentation is about, for whom, what it covers, how it looks). [error] when it could
 * do neither.
 */
@Serializable
data class PresentationInterviewResponse(
    val question: String? = null,
    val options: List<String> = emptyList(),
    val title: String? = null,
    val brief: String? = null,
    val error: String? = null,
)
