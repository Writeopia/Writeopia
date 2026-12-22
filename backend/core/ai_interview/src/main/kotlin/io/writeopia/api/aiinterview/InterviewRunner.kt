package io.writeopia.api.aiinterview

import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.connection.logger

/**
 * The parts every AI interview shares: the checks of the answers a request carries, and the turn
 * itself, where the model is asked again once when its answer can't be read.
 */
object InterviewRunner {

    const val ATTEMPTS = 2
    const val MAX_LANGUAGES = 5
    val NO_USAGE = TokenUsage(0, 0, 0)

    /** Why [answers] are refused before the model is asked, or null when they are fine. */
    fun invalidReason(answers: List<InterviewAnswer>, maxAnswers: Int, maxTextLength: Int): String? = when {
        answers.isEmpty() -> "The interview has no answer yet"
        answers.size > maxAnswers -> "Too many answers"
        answers.any { it.question.isBlank() || it.answer.isBlank() } -> "An answer is empty"
        answers.any { it.question.length > maxTextLength || it.answer.length > maxTextLength } -> "An answer is too long"
        else -> null
    }

    /**
     * One turn of an interview: [prompt] (told whether it is a retry) goes to [generate] and
     * [parse] reads the answer, at most [ATTEMPTS] times. [error] makes the response of a failure.
     * The tokens of every call are added up. [name] names the interview in the logs.
     */
    suspend fun <R> turn(
        name: String,
        prompt: (retry: Boolean) -> String,
        generate: suspend (prompt: String) -> Pair<AiGenerateResponse, TokenUsage>,
        parse: (String?) -> R?,
        error: (String) -> R,
    ): Pair<R, TokenUsage> {
        var usage = NO_USAGE

        repeat(ATTEMPTS) { attempt ->
            val (answer, callUsage) = generate(prompt(attempt > 0))
            usage += callUsage

            val failure = answer.error
            if (failure != null) return error(failure) to usage

            val parsed = parse(answer.response)
            if (parsed != null) return parsed to usage

            logger.info("{} answer could not be read (attempt {})", name, attempt + 1)
        }

        return error("The assistant could not answer") to usage
    }

    /** The rule about the language every interview prompt gives, from the person's first [language]. */
    fun languageRule(language: String?): String =
        if (language != null) {
            "- Write every text in the language of the tag \"$language\", unless the person answered in " +
                "another language: then use theirs."
        } else {
            "- Write in the language the person answered in."
        }

    /** The questions and answers so far, numbered, for a prompt. */
    fun transcript(answers: List<InterviewAnswer>): String =
        answers.mapIndexed { index, item ->
            "${index + 1}. Question: ${item.question.trim()}\n   Answer: ${item.answer.trim()}"
        }.joinToString("\n").ifEmpty { "(nothing yet)" }

    private operator fun TokenUsage.plus(other: TokenUsage) = TokenUsage(
        inputTokens = inputTokens + other.inputTokens,
        outputTokens = outputTokens + other.outputTokens,
        totalTokens = totalTokens + other.totalTokens,
    )
}
