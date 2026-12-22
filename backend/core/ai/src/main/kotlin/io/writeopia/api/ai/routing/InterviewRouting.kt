package io.writeopia.api.ai.routing

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.writeopia.api.ai.model.AiRequestResult
import io.writeopia.api.ai.service.AiService
import io.writeopia.api.genai.model.TokenUsage
import io.writeopia.connection.logger
import io.writeopia.sql.WriteopiaDbBackend

/**
 * One turn of an AI interview (the workspace assistant, the presentation assistant), at [path]:
 * the answers so far go in, the next question or the conclusion comes out. Gated like the other
 * cloud AI routes: premium account and monthly quota, unless in debug; the tokens are recorded
 * under [operation]. Must be mounted inside the `auth-jwt` authentication.
 *
 * [failure] makes the response that carries an error; [invalidReason] refuses a request before the
 * model is asked; [next] asks it; [errorOf] reads the error of its response; [answers] counts the
 * answers for the log.
 */
inline fun <reified Req : Any, reified Res : Any> Route.interviewTurnRoute(
    path: String,
    operation: String,
    debugMode: Boolean,
    writeopiaDb: WriteopiaDbBackend?,
    crossinline failure: (String) -> Res,
    crossinline invalidReason: (Req) -> String?,
    crossinline answers: (Req) -> Int,
    crossinline errorOf: (Res) -> String?,
    crossinline next: suspend (Req) -> Pair<Res, TokenUsage>,
) {
    post(path) {
        val userId = call.principal<JWTPrincipal>()?.payload?.getClaim("userId")?.asString()
        val effectiveUserId = userId ?: if (debugMode) "debug-user" else null

        if (effectiveUserId == null) {
            call.respond(HttpStatusCode.Unauthorized, failure("User not authenticated"))
            return@post
        }

        if (!debugMode && writeopiaDb != null) {
            when (val authResult = AiService.checkAuthorization(effectiveUserId, operation, writeopiaDb)) {
                is AiRequestResult.Forbidden -> {
                    call.respond(HttpStatusCode.Forbidden, failure(authResult.message))
                    return@post
                }

                is AiRequestResult.QuotaExceeded -> {
                    call.respond(HttpStatusCode.TooManyRequests, failure(authResult.message))
                    return@post
                }

                else -> {}
            }
        }

        val request = try {
            call.receive<Req>()
        } catch (e: ContentTransformationException) {
            logger.warn("Bad request in {}: {}", operation, e::class.simpleName)
            call.respond(HttpStatusCode.BadRequest, failure("Invalid request format"))
            return@post
        }

        invalidReason(request)?.let { reason ->
            call.respond(HttpStatusCode.BadRequest, failure(reason))
            return@post
        }

        logger.info("{} - user: {}, answers: {}", operation, effectiveUserId, answers(request))

        val (response, usage) = next(request)

        // The provider's total, thinking tokens included.
        AiService.saveUsage(
            userId = effectiveUserId,
            endpointName = operation,
            modelName = "gemini",
            tokenUsage = usage,
            writeopiaDb = writeopiaDb
        )

        val error = errorOf(response)
        if (error != null) {
            logger.warn("{} failed for user {}: {}", operation, effectiveUserId, error)
            call.respond(HttpStatusCode.ServiceUnavailable, response)
            return@post
        }

        call.respond(HttpStatusCode.OK, response)
    }
}
