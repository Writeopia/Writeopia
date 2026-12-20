package io.writeopia.api.presentationassistant

import io.writeopia.api.aiinterview.InterviewQuestions
import io.writeopia.api.aiinterview.InterviewRunner
import io.writeopia.app.dto.ai.InterviewAnswer

/**
 * The prompt of the presentation interview: the person's explanation of the presentation they
 * want, the questions asked since with their answers, and the JSON to answer with: one more
 * question, or the brief of the presentation. After [MAX_ANSWERS] answers the model must write
 * the brief.
 */
object PresentationInterviewPrompt {

    /** After this many answers the interview ends with the brief, whatever the model thinks. */
    const val MAX_ANSWERS = 5

    /** The most answers a request may carry (the app never sends more than [MAX_ANSWERS]). */
    const val MAX_REQUEST_ANSWERS = 10

    /** The longest question or answer kept in a request; longer ones are refused. */
    const val MAX_TEXT_LENGTH = 2_000

    const val MAX_TITLE_LENGTH = 80
    const val MAX_BRIEF_LENGTH = 4_000

    fun mustConclude(answers: List<InterviewAnswer>): Boolean = answers.size >= MAX_ANSWERS

    private const val BRIEF_SHAPE =
        """{"type": "brief", "title": "...", "brief": "..."}"""

    fun build(answers: List<InterviewAnswer>, languages: List<String>, retry: Boolean = false): String {
        val conclude = mustConclude(answers)
        val language = languages.firstOrNull { it.isNotBlank() }

        return buildString {
            appendLine(
                "You are the assistant of Writeopia, a writing app that makes presentations as " +
                    "interactive web pages (slides, cards, scenes the person moves through). A person " +
                    "explained the presentation they want. You interview them, one question at a time, " +
                    "about what you still need to know; then you write the brief the presentation " +
                    "will be made from."
            )
            appendLine()
            appendLine("The interview so far (the first answer is the person's own explanation):")
            appendLine(InterviewRunner.transcript(answers))
            appendLine()
            appendLine("Rules:")
            appendLine(
                "- Ask only what changes the presentation: its subject and goal, its audience, the " +
                    "points it must cover, its length, its look and tone, how it moves."
            )
            appendLine("- Never ask again something already answered or explained, even in other words.")
            appendLine(InterviewQuestions.OPTIONS_RULE)
            appendLine(
                "- Write the brief as soon as you know the subject, the audience and the main points. " +
                    "Most interviews need 1 to 3 questions; a detailed explanation may need none."
            )
            if (conclude) {
                appendLine("- You have asked enough questions: write the brief now.")
            }
            appendLine(
                "- The brief describes the presentation to make, in plain text: its subject and goal, " +
                    "its audience, the points to cover in order, the number of slides, the look, tone " +
                    "and interactions the person asked for. Keep every fact the person gave; where " +
                    "they left the content open, say so. At most $MAX_BRIEF_LENGTH characters."
            )
            appendLine("- \"title\" is the title of the presentation, at most $MAX_TITLE_LENGTH characters.")
            appendLine(InterviewRunner.languageRule(language))
            appendLine()
            appendLine("Answer with JSON only, one of:")
            if (!conclude) appendLine(InterviewQuestions.QUESTION_SHAPE)
            appendLine(BRIEF_SHAPE)
            if (retry) {
                appendLine()
                appendLine("Your previous answer could not be read. Answer with exactly one JSON object as shown.")
            }
        }
    }
}
