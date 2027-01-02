package io.writeopia.api.core.auth.routing

import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.writeopia.api.core.auth.models.LoginResult
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.models.toApi
import io.writeopia.api.core.auth.repository.userExistsByUsernameOrEmail
import io.writeopia.api.core.auth.repository.usernameExists
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.deleteEmailVerification
import io.writeopia.api.core.auth.service.AccountDeletionService
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleTokenRevocation
import io.writeopia.api.core.auth.service.apple.NotConfiguredAppleAuthorization
import io.writeopia.api.core.auth.service.AuthService
import io.writeopia.api.core.auth.service.EmailVerificationService
import io.writeopia.api.core.auth.service.RefreshTokenService
import io.writeopia.api.core.auth.utils.ACCOUNT_SUSPENDED_MESSAGE
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.api.core.auth.utils.JwtConfig
import io.writeopia.api.core.auth.utils.getUserIdFromApiGateway
import io.writeopia.api.core.auth.utils.isUniqueViolation
import io.writeopia.connection.logger
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.serialization.data.auth.AuthResponse
import io.writeopia.sdk.serialization.data.auth.DeleteAccountResponse
import io.writeopia.sdk.serialization.data.auth.LoginRequest
import io.writeopia.sdk.serialization.data.auth.RegisterRequest
import io.writeopia.api.core.auth.legal.LegalDocuments
import io.writeopia.api.core.auth.repository.recordLegalAcceptance
import io.writeopia.api.core.auth.repository.insertUserSignedUpEvent
import io.writeopia.sdk.serialization.data.auth.RefreshTokenRequest
import io.writeopia.sdk.serialization.data.auth.RegisterResponse
import io.writeopia.sdk.serialization.data.auth.ResetPasswordRequest
import io.writeopia.sdk.serialization.data.auth.TokenRefreshResponse
import io.writeopia.sdk.serialization.data.auth.UsernameAvailabilityResponse
import io.writeopia.sdk.serialization.data.toApi
import io.writeopia.sql.WriteopiaDbBackend


/**
 * @param provisionWorkspaceForNewUser Creates the workspace for a newly registered user and adds
 * them as its admin, run inside the same transaction as user creation - a failure here throws and
 * rolls back the whole transaction, so a workspace can never persist without its owner.
 * Workspace logic lives in the `backend:core:workspaces` module, which depends on this module for
 * user lookups, so this is injected from the composition root to avoid a circular dependency.
 * @param onWorkspaceProvisioned Seeds the new workspace's tutorial documents, run inside the same
 * transaction as [provisionWorkspaceForNewUser] (right after it) - a failure here also throws and
 * rolls back the whole transaction, so a workspace can never persist without its tutorials either.
 * Plain (non-suspend) on purpose so it can run inside the synchronous transaction block; the
 * underlying TutorialsService call is `suspend` only because it *can* notify the AI hub, which
 * never happens for tutorial seeding, so callers bridge it with `runBlocking` at the composition
 * root. Injected for the same circular-dependency reason as `provisionWorkspaceForNewUser` above
 * (tutorials live in `backend:documents:documents`).
 */
fun Routing.authRoute(
    writeopiaDb: WriteopiaDbBackend,
    debugMode: Boolean = false,
    provisionWorkspaceForNewUser: (
        writeopiaDb: WriteopiaDbBackend,
        workspaceId: String,
        workspaceName: String,
        userId: String
    ) -> Unit,
    onWorkspaceProvisioned: (userId: String, workspaceId: String) -> Unit = { _, _ -> },
    allowlist: AccountAllowlist = AccountAllowlist.OPEN,
    appleAuthorization: AppleAuthorizationClient = NotConfiguredAppleAuthorization,
) {
    post("/api/auth/login") {
        val credentials = call.receive<LoginRequest>()

        when (val result = AuthService.authenticate(writeopiaDb, credentials, debugMode, allowlist)) {
            is LoginResult.Success -> call.respond(
                HttpStatusCode.OK,
                AuthResponse(
                    accessToken = result.tokenPair.accessToken,
                    refreshToken = result.tokenPair.refreshToken,
                    writeopiaUser = result.user.toApi(),
                    enabled = true
                )
            )

            is LoginResult.NotConfirmed -> call.respond(
                HttpStatusCode.OK,
                AuthResponse(
                    accessToken = null,
                    refreshToken = null,
                    writeopiaUser = result.user.toApi(),
                    enabled = false
                )
            )

            // Forbidden (not Unauthorized) so the client can tell this apart from
            // invalid credentials and route the user to the account-deletion screen.
            LoginResult.DeletionPending ->
                call.respond(HttpStatusCode.Forbidden, "Account is being deleted")

            LoginResult.InvalidCredentials ->
                call.respond(HttpStatusCode.Unauthorized, "Invalid credentials")

            LoginResult.NotAllowed ->
                call.respond(HttpStatusCode.Unauthorized, AccountAllowlist.NOT_ALLOWED_MESSAGE)

            LoginResult.Suspended ->
                call.respond(HttpStatusCode.Unauthorized, ACCOUNT_SUSPENDED_MESSAGE)
        }
    }

    post("/api/auth/refresh") {
        try {
            val request = call.receive<RefreshTokenRequest>()
            val tokenPair = with(RefreshTokenService) {
                writeopiaDb.validateAndRotate(request.refreshToken, allowlist)
            }

            if (tokenPair != null) {
                call.respond(
                    HttpStatusCode.OK,
                    TokenRefreshResponse(
                        accessToken = tokenPair.accessToken,
                        refreshToken = tokenPair.refreshToken
                    )
                )
            } else {
                call.respond(HttpStatusCode.Unauthorized, "Invalid or expired refresh token")
            }
        } catch (e: ContentTransformationException) {
            logger.warn("Token refresh bad request: ${e.message}")
            call.respond(HttpStatusCode.BadRequest, "Invalid request body")
        } catch (e: Exception) {
            logger.error("Token refresh error: ${e.message}")
            call.respond(HttpStatusCode.InternalServerError, "Token refresh failed")
        }
    }

    post("/api/auth/logout") {
        try {
            val request = call.receive<RefreshTokenRequest>()
            val revoked = with(RefreshTokenService) {
                writeopiaDb.revokeToken(request.refreshToken)
            }

            if (revoked) {
                call.respond(HttpStatusCode.OK, "Logged out successfully")
            } else {
                call.respond(HttpStatusCode.BadRequest, "Invalid token")
            }
        } catch (e: ContentTransformationException) {
            logger.warn("Logout bad request: ${e.message}")
            call.respond(HttpStatusCode.BadRequest, "Invalid request body")
        } catch (e: Exception) {
            logger.error("Logout error: ${e.message}")
            call.respond(HttpStatusCode.InternalServerError, "Logout failed")
        }
    }

    post("/api/auth/logout-all") {
        val userId = call.getUserIdFromApiGateway(debugMode) ?: run {
            call.respond(HttpStatusCode.Unauthorized, "Token is not valid or has expired")
            return@post
        }

        with(RefreshTokenService) {
            writeopiaDb.revokeAllUserTokens(userId)
        }
        call.respond(HttpStatusCode.OK, "All sessions logged out")
    }

    post("/api/auth/register") {
        try {
            logger.info("register request received")
            val rawRequest = call.receive<RegisterRequest>()
            val request = rawRequest.copy(
                email = rawRequest.email.trim().lowercase()
            )
            request.validate()

            if (!allowlist.allows(request.email)) {
                logger.info("register request - email not on the allowlist")
                call.respond(HttpStatusCode.Forbidden, AccountAllowlist.NOT_ALLOWED_MESSAGE)
                return@post
            }

            // The email must be verified before an account exists for it - see
            // EmailVerificationService. Older clients that don't send a code are rejected.
            val verificationCode = request.verificationCode
            if (verificationCode.isNullOrBlank()) {
                logger.info("register request - missing email verification code")
                call.respond(HttpStatusCode.BadRequest, "Email verification required")
                return@post
            }

            if (!EmailVerificationService.checkCode(writeopiaDb, request.email, verificationCode)) {
                logger.info("register request - invalid or expired email verification code")
                call.respond(HttpStatusCode.BadRequest, "Invalid or expired verification code")
                return@post
            }

            // The Terms of Service and Privacy Policy must be accepted at their current version.
            if (request.acceptedLegalVersion != LegalDocuments.VERSION) {
                logger.info("register request - terms and privacy policy not accepted at the current version")
                call.respond(HttpStatusCode.BadRequest, "Terms and Privacy Policy must be accepted")
                return@post
            }

            // since we are not allowing email probing and we don't need user data in this case
            if (writeopiaDb.userExistsByUsernameOrEmail(username = request.username, email = request.email)) {
                logger.info("register request - user or workspace already exist")
                call.respond(HttpStatusCode.Conflict, "Not Created")
                return@post
            }

            val workspaceId = GenerateId.generate()

            // Run user creation, workspace, membership, tutorial seeding and consuming the
            // verification code in one atomic transaction: a failure anywhere here rolls
            // everything back, so a user can never end up with a workspace missing its owner
            // or its tutorials, and the code stays usable for a retry.
            val wUser = writeopiaDb.transactionWithResult {
                val user = AuthService.createUser(
                    writeopiaDb,
                    request,
                    status = UserStatus.ACTIVE
                )

                provisionWorkspaceForNewUser(
                    writeopiaDb,
                    workspaceId,
                    request.workspaceName,
                    user.id
                )

                onWorkspaceProvisioned(user.id, workspaceId)

                writeopiaDb.recordLegalAcceptance(user.id, LegalDocuments.VERSION)

                // The welcome email: sent by the communication service once this commits.
                writeopiaDb.insertUserSignedUpEvent(user.id, user.email, user.name)

                writeopiaDb.deleteEmailVerification(request.email)

                user
            }

            val tokenPair = with(RefreshTokenService) {
                writeopiaDb.generateAndStoreTokens(wUser.id)
            }

            call.respond(
                HttpStatusCode.Created,
                RegisterResponse(
                    writeopiaUser = wUser.toApi(),
                    emailConfirmationRequired = false,
                    accessToken = tokenPair.accessToken,
                    refreshToken = tokenPair.refreshToken,
                ),
            )
        } catch (e: IllegalArgumentException) {
            logger.warn("register request validation failed: ${e.message}")
            call.respond(HttpStatusCode.BadRequest, e.message ?: "Invalid request")
        } catch (e: Exception) {
            /*
            If we want to solve the concurrency issue between `.userExistsByUsernameOrEmail` and `.createUser`,
            which fools the server into throwing "HttpStatusCode.InternalServerError" instead of "HttpStatusCode.Conflict",
            and we are not doing any locking on read.
            This is enough to solve that.
            */
            if (e.isUniqueViolation()) {
                logger.info("register request - user or workspace already exist: ${e.message}")
                call.respond(HttpStatusCode.Conflict, "Not Created")
                return@post
            }
            e.printStackTrace()
            logger.info("register request error message: ${e.message}")
            call.respond(HttpStatusCode.InternalServerError, "Unknown error")
        }
    }

    // Lets the sign-up form tell the user a username is taken while they type, instead of only
    // when they submit. Usernames are case-sensitive, like the unique constraint behind them.
    get("/api/auth/username/available") {
        val username = call.request.queryParameters["username"]

        if (username == null) {
            call.respond(HttpStatusCode.BadRequest, "Missing username")
            return@get
        }

        try {
            validateUsername(username)
        } catch (e: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, e.message ?: "Invalid username")
            return@get
        }

        call.respond(
            HttpStatusCode.OK,
            UsernameAvailabilityResponse(available = !writeopiaDb.usernameExists(username))
        )
    }

    delete("/api/auth/account") {
        val userId = call.getUserIdFromApiGateway(debugMode) ?: run {
            call.respond(HttpStatusCode.Unauthorized, "Token is not valid or has expired")
            return@delete
        }

        // Starts the account-deletion saga rather than deleting synchronously: flips
        // user_entity.status to DELETION_PENDING and inserts an outbox event (atomically),
        // which Debezium picks up and publishes to account-deletion-requested. The actual
        // user_entity row is deleted later, once documents/media both confirm their legs are
        // done - see AccountDeletionService. Idempotent: a repeated call for a user who
        // already has a deletion in flight returns the existing one, not an error.
        val deletion = AccountDeletionService.requestDeletion(userId, writeopiaDb)
        if (deletion != null) {
            // Sign in with Apple is undone with the account, as the App Store requires.
            AppleTokenRevocation.revokeAll(writeopiaDb, userId, appleAuthorization)
            call.respond(HttpStatusCode.Accepted, DeleteAccountResponse(true))
        } else {
            call.respond(HttpStatusCode.NotFound, "User not found")
        }
    }

    put("/api/auth/password/reset") {
        val userId = call.getUserIdFromApiGateway(debugMode) ?: run {
            call.respond(HttpStatusCode.Unauthorized, "Token is not valid or has expired")
            return@put
        }

        val request = call.receive<ResetPasswordRequest>()
        val user = writeopiaDb.getUserById(userId)

        if (user != null) {
            AuthService.resetPassword(writeopiaDb, user, request.newPassword)
            call.respond(HttpStatusCode.OK)
        } else {
            call.respond(HttpStatusCode.NotFound)
        }
    }

    subscriptionRoute(writeopiaDb, debugMode)

    get("/api/auth/user/current") {
        val userId = call.getUserIdFromApiGateway(debugMode) ?: run {
            call.respond(HttpStatusCode.Unauthorized, "Token is not valid or has expired")
            return@get
        }

        val user = writeopiaDb.getUserById(userId)

        if (user != null) {
            call.respond(HttpStatusCode.OK, user.toApi())
        } else {
            call.respond(HttpStatusCode.NotFound)
        }
    }

    get("/api/auth/hello-auth") {
        val userId = call.getUserIdFromApiGateway(debugMode) ?: run {
            call.respond(HttpStatusCode.Unauthorized, "Token is not valid or has expired")
            return@get
        }

        val principal = call.principal<JWTPrincipal>()
        val username = principal!!.payload.getClaim("username").asString()
        val expiresAt = principal.expiresAt?.time?.minus(System.currentTimeMillis())
        call.respondText("Hello, $username! Token is expired at $expiresAt ms.")
    }
}

fun RoutingContext.getUserId(): String? {
    val principal = call.principal<JWTPrincipal>()

    if (principal == null) {
        logger.warn("principal is null")
    }

    return principal?.payload?.getClaim("userId")?.asString()
}


private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

private fun RegisterRequest.validate() {
    require(name.isNotBlank()) { "Name cannot be blank" }

    require(workspaceName.isNotBlank()) { "Workspace name cannot be blank" }
    require(workspaceName.length in 3..30) {
        "Workspace name must be 3-30 characters"
    }

    validateUsername(username)

    require(password.length >= 8) { "Password must be at least 8 characters" }

    require(EMAIL_REGEX.matches(email)) { "Invalid email address format" }
}

internal fun validateUsername(username: String) {
    require(username.length in 3..30) {
        "Username must be 3-30 characters"
    }
    require(username.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
        "Username can only contain letters, numbers, '-' and '_'"
    }
}
