package io.writeopia.api.auth

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.writeopia.api.core.auth.routing.accountDeletionEventsRoute
import io.writeopia.api.core.auth.routing.adminProtectedRoute
import io.writeopia.api.core.auth.routing.adminUsersRoute
import io.writeopia.api.core.auth.routing.appleAuthRoute
import io.writeopia.api.core.auth.routing.authRoute
import io.writeopia.api.core.auth.routing.cookieAuthRoute
import io.writeopia.api.core.auth.routing.emailRoute
import io.writeopia.api.core.auth.routing.googleAuthRoute
import io.writeopia.api.core.auth.routing.jwksRouting
import io.writeopia.api.core.auth.routing.passwordResetRoute
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleTokenVerifier
import io.writeopia.api.core.auth.service.google.GoogleCodeExchanger
import io.writeopia.api.core.auth.service.google.GoogleTokenVerifier
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.api.core.workspaces.routing.workspaceRoute
import io.writeopia.api.core.workspaces.service.WorkspaceService
import io.writeopia.api.documents.documents.TutorialsService
import io.writeopia.connection.logger
import io.writeopia.sql.WriteopiaDbBackend

fun Application.configureRouting(
    writeopiaDb: WriteopiaDbBackend?,
    debugMode: Boolean = false,
    adminKey: String?,
    googleTokenVerifier: GoogleTokenVerifier,
    googleCodeExchanger: GoogleCodeExchanger,
    appleTokenVerifier: AppleTokenVerifier,
    appleAuthorization: AppleAuthorizationClient,
    allowlist: AccountAllowlist = AccountAllowlist.OPEN,
) {
    routing {
        // Health check endpoint for Cloud Run
        get("/health") {
            call.respondText("OK", status = HttpStatusCode.OK)
        }

        // Health check accessible via load balancer
        get("/api/auth/health") {
            call.respondText("OK", status = HttpStatusCode.OK)
        }

        // Version check endpoint
        get("/api/auth/version") {
            call.respondText(
                "Auth Service v0.80.0 - JWKS endpoint included",
                status = HttpStatusCode.OK
            )
        }

        appVersionRoute()

        legalRoute()

        // JWKS (JSON Web Key Set) endpoint for ESPv2 JWT validation
        // ESPv2 uses this to get the public key for JWT signature verification
        jwksRouting()

        if (writeopiaDb != null) {
            val provisionWorkspaceForNewUser: (WriteopiaDbBackend, String, String, String) -> Unit =
                { db, workspaceId, workspaceName, userId ->
                    WorkspaceService.createWorkspaceWithOwner(
                        workspaceId,
                        workspaceName,
                        userId,
                        db
                    )
                }
            val onWorkspaceProvisioned: (String, String) -> Unit = { userId, workspaceId ->
                TutorialsService.initializeTutorialsForUser(
                    userId = userId,
                    workspaceId = workspaceId,
                    writeopiaDb = writeopiaDb
                )
            }

            // Auth routes: login, register, password reset, account deletion, current user
            authRoute(
                writeopiaDb,
                debugMode,
                provisionWorkspaceForNewUser = provisionWorkspaceForNewUser,
                onWorkspaceProvisioned = onWorkspaceProvisioned,
                allowlist = allowlist,
                appleAuthorization = appleAuthorization,
            )

            // Web-specific auth routes using HttpOnly cookies
            cookieAuthRoute(writeopiaDb, debugMode, allowlist)

            // Sign in with Google (token-in-body and cookie variants)
            googleAuthRoute(
                writeopiaDb,
                debugMode,
                verifier = googleTokenVerifier,
                exchanger = googleCodeExchanger,
                provisionWorkspaceForNewUser = provisionWorkspaceForNewUser,
                onWorkspaceProvisioned = onWorkspaceProvisioned,
                allowlist = allowlist,
            )

            // Sign in with Apple (native iOS/macOS app, and the web app with cookies)
            appleAuthRoute(
                writeopiaDb,
                debugMode,
                verifier = appleTokenVerifier,
                authorization = appleAuthorization,
                provisionWorkspaceForNewUser = provisionWorkspaceForNewUser,
                onWorkspaceProvisioned = onWorkspaceProvisioned,
                allowlist = allowlist,
            )

            // Workspace routes: workspace CRUD operations
            workspaceRoute(adminKey, writeopiaDb, debugMode)

            // Admin routes: user management (enable/disable)
            if (adminKey != null || debugMode) {
                logger.info("Admin routes are enabled.")
                adminProtectedRoute(adminKey, writeopiaDb, debugMode)
            } else {
                logger.info("Admin key is null. Admin routes are disabled.")
            }

            // Users management of the admin web app: signed-in users with the system_admin permission
            adminUsersRoute(writeopiaDb, debugMode, appleAuthorization)

            emailRoute(writeopiaDb, allowlist)

            passwordResetRoute(writeopiaDb)

            // Account-deletion saga: internal Pub/Sub-push + Cloud-Scheduler endpoints.
            // Deliberately not mounted in the gateway (see accountDeletionEventsRoute's doc).
            accountDeletionEventsRoute(writeopiaDb)
        }

        // Root endpoint
        get {
            call.respondText("Writeopia Auth Service")
        }
    }
}
