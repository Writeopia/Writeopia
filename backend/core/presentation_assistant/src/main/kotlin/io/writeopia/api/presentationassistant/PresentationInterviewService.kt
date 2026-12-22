package io.writeopia.api.presentationassistant

import io.writeopia.api.aiinterview.InterviewRunner
import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.api.genai.service.GenerationOptions
import io.writeopia.app.dto.ai.PresentationInterviewRequest
import io.writeopia.app.dto.ai.PresentationInterviewResponse

/**
 * The next step of the presentation interview: the model reads the explanation and the answers so
 * far and asks one more question or writes the brief. Asked once more when its answer can't be
 * read ([InterviewRunner]). The model is reached through [generate], [GenAiService] in production.
 */
class PresentationInterviewService(
    private val generate: suspend (prompt: String, model: String?) -> Pair<AiGenerateResponse, TokenUsage>,
) {

    constructor(genAiService: GenAiService) : this({ prompt, model ->
        genAiService.generateWithOptionsAndUsage(prompt, model, OPTIONS)
    })

    /** Why a request is refused before the model is asked, or null when it is fine. */
    fun invalidReason(request: PresentationInterviewRequest): String? = InterviewRunner.invalidReason(
        request.answers,
        maxAnswers = PresentationInterviewPrompt.MAX_REQUEST_ANSWERS,
        maxTextLength = PresentationInterviewPrompt.MAX_TEXT_LENGTH,
    )

    suspend fun next(
        request: PresentationInterviewRequest,
        model: String? = null
    ): Pair<PresentationInterviewResponse, TokenUsage> {
        val conclude = PresentationInterviewPrompt.mustConclude(request.answers)
        val languages = request.languages.take(InterviewRunner.MAX_LANGUAGES)

        return InterviewRunner.turn(
            name = "Presentation interview",
            prompt = { retry -> PresentationInterviewPrompt.build(request.answers, languages, retry) },
            generate = { prompt -> generate(prompt, model) },
            parse = { answer -> PresentationInterviewParser.parse(answer, conclude) },
            error = { message -> PresentationInterviewResponse(error = message) },
        )
    }

    companion object {
        /** JSON answers, little thinking, and a timeout under the gateway's 60 s. */
        val OPTIONS = GenerationOptions(
            json = true,
            thinkingBudget = 512,
            maxOutputTokens = 4_096,
            timeoutMs = 45_000,
        )
    }
}
