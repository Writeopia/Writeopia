package io.writeopia.api.ai.routing

import io.ktor.server.auth.authenticate
import io.ktor.server.routing.Routing
import io.writeopia.api.presentationassistant.PresentationInterviewService
import io.writeopia.app.dto.ai.PresentationInterviewRequest
import io.writeopia.app.dto.ai.PresentationInterviewResponse
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sql.WriteopiaDbBackend

private const val PRESENTATION_INTERVIEW_OPERATION = "presentation-interview"

/**
 * The presentation interview of the "+" menu's Presentation: the person's explanation and the
 * answers so far go in, the next question or the brief of the presentation comes out. The
 * documents service then makes the presentation from the brief.
 */
fun Routing.presentationInterviewRoute(
    service: PresentationInterviewService,
    debugMode: Boolean = false,
    writeopiaDb: WriteopiaDbBackend? = null,
) {
    authenticate("auth-jwt", optional = debugMode) {
        interviewTurnRoute<PresentationInterviewRequest, PresentationInterviewResponse>(
            path = "/${EndPoints.aiPresentationInterview()}",
            operation = PRESENTATION_INTERVIEW_OPERATION,
            debugMode = debugMode,
            writeopiaDb = writeopiaDb,
            failure = { PresentationInterviewResponse(error = it) },
            invalidReason = service::invalidReason,
            answers = { it.answers.size },
            errorOf = { it.error },
            next = { service.next(it) },
        )
    }
}
