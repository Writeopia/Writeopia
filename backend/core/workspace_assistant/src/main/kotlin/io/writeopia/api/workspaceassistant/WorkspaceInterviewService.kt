package io.writeopia.api.workspaceassistant

import io.writeopia.api.aiinterview.InterviewRunner
import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.api.genai.service.GenerationOptions
import io.writeopia.app.dto.ai.WorkspaceInterviewRequest
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse

/**
 * The next step of the workspace interview: the model reads the questions and answers so far and
 * asks one more question or summarizes what it learned. Asked once more when its answer can't be
 * read ([InterviewRunner]). The model is reached through [generate], [GenAiService] in production.
 */
class WorkspaceInterviewService(
    private val generate: suspend (prompt: String, model: String?) -> Pair<AiGenerateResponse, TokenUsage>,
) {

    constructor(genAiService: GenAiService) : this({ prompt, model ->
        genAiService.generateWithOptionsAndUsage(prompt, model, OPTIONS)
    })

    /** Why a request is refused before the model is asked, or null when it is fine. */
    fun invalidReason(request: WorkspaceInterviewRequest): String? = InterviewRunner.invalidReason(
        request.answers,
        maxAnswers = WorkspaceInterviewPrompt.MAX_REQUEST_ANSWERS,
        maxTextLength = WorkspaceInterviewPrompt.MAX_TEXT_LENGTH,
    )

    suspend fun next(request: WorkspaceInterviewRequest, model: String? = null): Pair<WorkspaceInterviewResponse, TokenUsage> {
        val conclude = WorkspaceInterviewPrompt.mustConclude(request.answers)
        val languages = request.languages.take(InterviewRunner.MAX_LANGUAGES)

        return InterviewRunner.turn(
            name = "Workspace interview",
            prompt = { retry -> WorkspaceInterviewPrompt.build(request.answers, languages, retry) },
            generate = { prompt -> generate(prompt, model) },
            parse = { answer -> WorkspaceInterviewParser.parse(answer, conclude) },
            error = { message -> WorkspaceInterviewResponse(error = message) },
        )
    }

    companion object {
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
