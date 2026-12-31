package io.writeopia.api.core.auth.utils

import com.auth0.jwt.JWT
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.writeopia.backend.models.ServerResponse
import kotlin.random.Random

private const val COOKIE_ACCESS_TOKEN = "writeopia_access"

/**
 * Extract userId from X-Forwarded-Authorization header (from API Gateway).
 * API Gateway already validated the JWT, so we just decode it to extract the userId claim.
 *
 * @param debugMode If true, reads userId from cookie for testing without API Gateway
 * @return userId if found, null otherwise
 */
fun ApplicationCall.getUserIdFromApiGateway(debugMode: Boolean = false): String? {
    val token = getForwardedToken(debugMode)
    return try {
        val decodedJWT = JWT.decode(token)
        decodedJWT.getClaim("userId").asString()
    } catch (e: Exception) {
        if (debugMode) return Random.nextInt().toString() else null
    }
}

/** The caller's access token as the API Gateway forwards it, not verified; null when there is none. */
internal fun ApplicationCall.getForwardedToken(debugMode: Boolean = false): String? {
    val forwardedAuth = run {
        if (!debugMode) {
            return@run request.headers["X-Forwarded-Authorization"]
        }
        request.headers["X-Forwarded-Authorization"]
            ?: request.headers[HttpHeaders.Authorization]
            ?: request.cookies[COOKIE_ACCESS_TOKEN]
    }

    return if (forwardedAuth?.startsWith("Bearer ", ignoreCase = true) == true) {
        forwardedAuth.substring(7).trim()
    } else {
        forwardedAuth
    }
}

/**
 * Get userId from API Gateway header or respond with 401 Unauthorized.
 * Use this in endpoints that require authentication.
 *
 * @param debugMode If true, reads userId from cookie for testing without API Gateway
 * @return userId if authenticated, null if not (and sends 401 response)
 */
suspend fun ApplicationCall.requireUserId(debugMode: Boolean = false): String? {
    val userId = getUserIdFromApiGateway(debugMode)
    if (userId.isNullOrEmpty()) {
        respond(
            HttpStatusCode.Unauthorized,
            ServerResponse("Authentication required")
        )
        return null
    }
    return userId
}
