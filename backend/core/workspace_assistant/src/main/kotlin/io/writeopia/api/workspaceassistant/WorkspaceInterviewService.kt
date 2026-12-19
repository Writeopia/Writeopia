package io.writeopia.api.workspaceassistant

import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.api.genai.service.GenerationOptions
import io.writeopia.app.dto.ai.WorkspaceInterviewRequest
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.connection.logger

/**
 * The next step of the workspace interview: the model reads the questions and answers so far and
 * asks one more question or summarizes what it learned. Asked once more when its answer can't be
 * read. The model is reached through [generate], [GenAiService] in production.
 */
class WorkspaceInterviewService(
    private val generate: suspend (prompt: String, model: String?) -> Pair<AiGenerateResponse, TokenUsage>,
) {

    constructor(genAiService: GenAiService) : this({ prompt, model ->
        genAiService.generateWithOptionsAndUsage(prompt, model, OPTIONS)
    })

    /** Why a request is refused before the model is asked, or null when it is fine. */
    fun invalidReason(request: WorkspaceInterviewRequest): String? = when {
        request.answers.isEmpty() -> "The interview has no answer yet"
        request.answers.size > WorkspaceInterviewPrompt.MAX_REQUEST_ANSWERS -> "Too many answers"
        request.answers.any { it.question.isBlank() || it.answer.isBlank() } -> "An answer is empty"
        request.answers.any {
            it.question.length > WorkspaceInterviewPrompt.MAX_TEXT_LENGTH ||
                it.answer.length > WorkspaceInterviewPrompt.MAX_TEXT_LENGTH
        } -> "An answer is too long"
        else -> null
    }

    suspend fun next(request: WorkspaceInterviewRequest, model: String? = null): Pair<WorkspaceInterviewResponse, TokenUsage> {
        val conclude = WorkspaceInterviewPrompt.mustConclude(request.answers)
        val languages = request.languages.take(MAX_LANGUAGES)
        var usage = NO_USAGE

        repeat(ATTEMPTS) { attempt ->
            val prompt = WorkspaceInterviewPrompt.build(request.answers, languages, retry = attempt > 0)
            val (answer, callUsage) = generate(prompt, model)
            usage += callUsage

            val error = answer.error
            if (error != null) return WorkspaceInterviewResponse(error = error) to usage

            val parsed = WorkspaceInterviewParser.parse(answer.response, conclude)
            if (parsed != null) return parsed to usage

            logger.info("Workspace interview answer could not be read (attempt {})", attempt + 1)
        }

        return WorkspaceInterviewResponse(error = "The assistant could not answer") to usage
    }

    private operator fun TokenUsage.plus(other: TokenUsage) = TokenUsage(
        inputTokens = inputTokens + other.inputTokens,
        outputTokens = outputTokens + other.outputTokens,
        totalTokens = totalTokens + other.totalTokens,
    )

    companion object {
        private const val ATTEMPTS = 2
        private const val MAX_LANGUAGES = 5
        private val NO_USAGE = TokenUsage(0, 0, 0)

        /**
         * JSON answers, little thinking, and a timeout under the gateway's 60 s: the person waits
         * between questions. The output limit leaves room for the workspace and its templates.
         */
        val OPTIONS = GenerationOptions(
            json = true,
            thinkingBudget = 512,
            maxOutputTokens = 8_192,
            timeoutMs = 45_000,
        )
    }
}
