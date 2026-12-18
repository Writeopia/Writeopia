package io.writeopia.api.ai.routing

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.post
import io.writeopia.api.ai.model.AiRequestResult
import io.writeopia.api.ai.service.AiService
import io.writeopia.api.workspaceassistant.WorkspaceFromInterviewService
import io.writeopia.api.workspaceassistant.WorkspaceInterviewService
import io.writeopia.app.dto.ai.CreateWorkspaceFromInterviewRequest
import io.writeopia.app.dto.ai.CreateWorkspaceFromInterviewResponse
import io.writeopia.app.dto.ai.WorkspaceInterviewRequest
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.connection.logger
import io.writeopia.sql.WriteopiaDbBackend

private const val INTERVIEW_OPERATION = "workspace-interview"
private const val MIN_WORKSPACE_NAME = 3
private const val MAX_WORKSPACE_NAME = 30

/**
 * The workspace interview of a person creating a workspace: the questions and answers so far go
 * in, the next question or the workspace it proposes comes out. Gated like the other cloud AI
 * routes: premium account and monthly quota, unless in debug.
 *
 * Then the workspace itself: its name and the structure the interview proposed go in, and
 * [creator] makes the workspace, its Tutorials folder, folders and documents. No AI is used there,
 * so any signed-in person may call it.
 */
fun Routing.workspaceInterviewRoute(
    service: WorkspaceInterviewService,
    debugMode: Boolean = false,
    writeopiaDb: WriteopiaDbBackend? = null,
    creator: WorkspaceFromInterviewService? = writeopiaDb?.let(::WorkspaceFromInterviewService),
) {
    authenticate("auth-jwt", optional = debugMode) {
        post("/${EndPoints.aiWorkspaceInterview()}") {
            val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
            val effectiveUserId = userId ?: if (debugMode) "debug-user" else null

            if (effectiveUserId == null) {
                call.respond(HttpStatusCode.Unauthorized, WorkspaceInterviewResponse(error = "User not authenticated"))
                return@post
            }

            if (!debugMode && writeopiaDb != null) {
                when (val authResult = AiService.checkAuthorization(effectiveUserId, INTERVIEW_OPERATION, writeopiaDb)) {
                    is AiRequestResult.Forbidden -> {
                        call.respond(HttpStatusCode.Forbidden, WorkspaceInterviewResponse(error = authResult.message))
                        return@post
                    }

                    is AiRequestResult.QuotaExceeded -> {
                        call.respond(HttpStatusCode.TooManyRequests, WorkspaceInterviewResponse(error = authResult.message))
                        return@post
                    }

                    else -> {}
                }
            }

            val request = try {
                call.receive<WorkspaceInterviewRequest>()
            } catch (e: ContentTransformationException) {
                logger.warn("Bad request in workspace interview: {}", e::class.simpleName)
                call.respond(HttpStatusCode.BadRequest, WorkspaceInterviewResponse(error = "Invalid request format"))
                return@post
            }

            service.invalidReason(request)?.let { reason ->
                call.respond(HttpStatusCode.BadRequest, WorkspaceInterviewResponse(error = reason))
                return@post
            }

            logger.info("Workspace interview - user: {}, answers: {}", effectiveUserId, request.answers.size)

            val (response, usage) = service.next(request)

            if (usage.inputTokens > 0 || usage.outputTokens > 0) {
                AiService.saveUsage(
                    userId = effectiveUserId,
                    endpointName = INTERVIEW_OPERATION,
                    modelName = "gemini",
                    inputTokens = usage.inputTokens,
                    outputTokens = usage.outputTokens,
                    writeopiaDb = writeopiaDb
                )
            }

            if (response.error != null) {
                logger.warn("Workspace interview failed for user {}: {}", effectiveUserId, response.error)
                call.respond(HttpStatusCode.ServiceUnavailable, response)
                return@post
            }

            call.respond(HttpStatusCode.OK, response)
        }

        post("/${EndPoints.aiWorkspaceInterviewCreate()}") {
            val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
                ?: if (debugMode) "debug-user" else null

            if (userId == null) {
                call.respond(HttpStatusCode.Unauthorized, CreateWorkspaceFromInterviewResponse(error = "User not authenticated"))
                return@post
            }

            if (creator == null) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    CreateWorkspaceFromInterviewResponse(error = "Workspaces can't be created here")
                )
                return@post
            }

            val request = try {
                call.receive<CreateWorkspaceFromInterviewRequest>()
            } catch (e: ContentTransformationException) {
                logger.warn("Bad request in workspace from interview: {}", e::class.simpleName)
                call.respond(HttpStatusCode.BadRequest, CreateWorkspaceFromInterviewResponse(error = "Invalid request format"))
                return@post
            }

            val name = request.name.trim()
            if (name.length !in MIN_WORKSPACE_NAME..MAX_WORKSPACE_NAME) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    CreateWorkspaceFromInterviewResponse(error = "The name must have 3 to 30 characters")
                )
                return@post
            }

            val workspaceId = creator.create(userId, name, request.structure)
            call.respond(HttpStatusCode.Created, CreateWorkspaceFromInterviewResponse(workspaceId = workspaceId))
        }
    }
}
