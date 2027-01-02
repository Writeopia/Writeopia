package io.writeopia.api.core.auth.routing

import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.post
import io.writeopia.api.core.auth.models.AppleLoginResult
import io.writeopia.api.core.auth.models.toApi
import io.writeopia.api.core.auth.service.apple.AppleAuthService
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleSignUpTokens
import io.writeopia.api.core.auth.service.apple.AppleTokenVerifier
import io.writeopia.api.core.auth.utils.ACCOUNT_SUSPENDED_MESSAGE
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.connection.logger
import io.writeopia.sdk.serialization.data.auth.AppleLoginRequest
import io.writeopia.sdk.serialization.data.auth.AppleSignUpRequiredResponse
import io.writeopia.sdk.serialization.data.auth.AuthResponse
import io.writeopia.sql.WriteopiaDbBackend

private const val ACCESS_COOKIE_TTL_MS = 15 * 60 * 1000L

/**
 * Sign in with Apple routes, with the same statuses as the Google ones: 403 for an account being
 * deleted, 422 with an [AppleSignUpRequiredResponse] when there is no account yet, 409 for a taken
 * username, 401 for a token that can't be used.
 *
 * - `POST /api/auth/login/apple`: the native iOS/macOS app, answering like `/api/auth/login`
 *   (tokens in the body).
 * - `POST /api/auth/login/apple/web`: the web app (Sign in with Apple JS, whose tokens are for the
 *   Services ID), answering like `/api/auth/login/web`: tokens in HttpOnly cookies, none in the body.
 * - `POST /api/auth/login/apple/callback`: the Return URL of the Compose apps' Services ID, which
 *   relays Apple's answer to the app ([appleSignInRelayRoute]). The apps then call the first route.
 */
fun Routing.appleAuthRoute(
    writeopiaDb: WriteopiaDbBackend,
    debugMode: Boolean = false,
    verifier: AppleTokenVerifier,
    authorization: AppleAuthorizationClient,
    provisionWorkspaceForNewUser: (
        writeopiaDb: WriteopiaDbBackend,
        workspaceId: String,
        workspaceName: String,
        userId: String
    ) -> Unit,
    onWorkspaceProvisioned: (userId: String, workspaceId: String) -> Unit = { _, _ -> },
    allowlist: AccountAllowlist = AccountAllowlist.OPEN,
    signUpTokens: AppleSignUpTokens = AppleSignUpTokens(),
) {
    val secureCookies = !debugMode

    suspend fun RoutingContext.handle(useCookies: Boolean) {
        val request = try {
            call.receive<AppleLoginRequest>()
        } catch (e: ContentTransformationException) {
            logger.warn("Apple login bad request: ${e.message}")
            call.respond(HttpStatusCode.BadRequest, "Invalid request body")
            return
        }

        val result = try {
            AppleAuthService.login(
                writeopiaDb,
                request,
                verifier,
                authorization,
                signUpTokens,
                provisionWorkspaceForNewUser,
                onWorkspaceProvisioned,
                allowlist,
            )
        } catch (e: Exception) {
            logger.error("Apple login error: ${e.message}", e)
            call.respond(HttpStatusCode.InternalServerError, "Apple login failed")
            return
        }

        when (result) {
            is AppleLoginResult.Success -> {
                if (useCookies) {
                    setAuthCookies(
                        accessToken = result.tokenPair.accessToken,
                        refreshToken = result.tokenPair.refreshToken,
                        userId = result.user.id,
                        accessTokenExpiry = System.currentTimeMillis() + ACCESS_COOKIE_TTL_MS,
                        secureCookies = secureCookies
                    )
                }
                call.respond(
                    HttpStatusCode.OK,
                    AuthResponse(
                        accessToken = if (useCookies) null else result.tokenPair.accessToken,
                        refreshToken = if (useCookies) null else result.tokenPair.refreshToken,
                        writeopiaUser = result.user.toApi(),
                        enabled = true
                    )
                )
            }

            AppleLoginResult.DeletionPending ->
                call.respond(HttpStatusCode.Forbidden, "Account is being deleted")

            is AppleLoginResult.SignUpRequired ->
                call.respond(
                    HttpStatusCode.UnprocessableEntity,
                    AppleSignUpRequiredResponse(
                        signUpToken = result.signUpToken,
                        email = result.email,
                        name = result.name,
                        suggestedUsername = result.suggestedUsername,
                    )
                )

            AppleLoginResult.UsernameTaken ->
                call.respond(HttpStatusCode.Conflict, "Username taken")

            is AppleLoginResult.InvalidToken ->
                call.respond(HttpStatusCode.Unauthorized, "Invalid Apple sign-in")

            is AppleLoginResult.BadRequest ->
                call.respond(HttpStatusCode.BadRequest, result.reason)

            // 401, not 403: the apps read a 403 here as account deletion.
            AppleLoginResult.NotAllowed ->
                call.respond(HttpStatusCode.Unauthorized, AccountAllowlist.NOT_ALLOWED_MESSAGE)

            AppleLoginResult.Suspended ->
                call.respond(HttpStatusCode.Unauthorized, ACCOUNT_SUSPENDED_MESSAGE)
        }
    }

    post("/api/auth/login/apple") { handle(useCookies = false) }

    post("/api/auth/login/apple/web") { handle(useCookies = true) }

    appleSignInRelayRoute()
}
