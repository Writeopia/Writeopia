package io.writeopia.api.geteway

import io.ktor.server.application.Application
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.writeopia.api.ai.routing.aiRoute
import io.writeopia.api.ai.routing.localAiConfigRoute
import io.writeopia.api.core.auth.routing.adminProtectedRoute
import io.writeopia.api.core.auth.routing.adminUsersRoute
import io.writeopia.api.core.auth.routing.appleAuthRoute
import io.writeopia.api.core.auth.routing.authRoute
import io.writeopia.api.core.auth.routing.cookieAuthRoute
import io.writeopia.api.core.auth.routing.emailRoute
import io.writeopia.api.core.auth.routing.googleAuthRoute
import io.writeopia.api.core.auth.routing.passwordResetRoute
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleTokenVerifier
import io.writeopia.api.core.auth.service.google.GoogleCodeExchanger
import io.writeopia.api.core.auth.service.google.GoogleTokenVerifier
import io.writeopia.api.core.workspaces.routing.workspaceRoute
import io.writeopia.api.core.workspaces.service.WorkspaceService
import io.writeopia.api.documents.documents.TutorialsService
import io.writeopia.api.documents.embeddings.DocumentEmbeddingService
import io.writeopia.api.documents.routing.documentsRoute
import io.writeopia.api.embeddings.Embedder
import io.writeopia.api.embeddings.EmbeddingStore
import io.writeopia.api.embeddings.Embeddings
import io.writeopia.api.embeddings.EmbeddingsSetup
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.databse.HikariCp
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.connection.logger
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.runBlocking

fun Application.configureRouting(
    writeopiaDb: WriteopiaDbBackend?,
    useAi: Boolean,
    debugMode: Boolean = false,
    adminKey: String?,
    embedder: Embedder? = null,
    embeddingStore: EmbeddingStore? = null,
    googleTokenVerifier: GoogleTokenVerifier,
    googleCodeExchanger: GoogleCodeExchanger,
    appleTokenVerifier: AppleTokenVerifier,
    appleAuthorization: AppleAuthorizationClient,
    allowlist: AccountAllowlist = AccountAllowlist.OPEN,
) {
    val useCloudAi = System.getenv("WRITEOPIA_USE_CLOUD_AI")?.toBoolean() == true
    val genAiService = if (useCloudAi) GenAiService() else null

    // The embeddings of documents and folders: the given fakes, else Gemini + pgvector when configured.
    val embeddings: Embeddings? = when {
        embedder != null && embeddingStore != null -> Embeddings(embedder, embeddingStore)
        writeopiaDb != null -> EmbeddingsSetup.create(genAiService, HikariCp.driver())
        else -> null
    }
    val embeddingService = embeddings?.let { DocumentEmbeddingService(it.embedder, it.store) }

    routing {
        if (writeopiaDb != null) {
            documentsRoute(
                writeopiaDb,
                useAi,
                debugMode,
                genAiService = genAiService,
                embeddingService = embeddingService,
                // Deletions take the embeddings also while new ones aren't made.
                embeddingCleanupStore = embeddingService?.store
                    ?: if (embeddingStore == null) EmbeddingsSetup.cleanupStore(HikariCp.driver()) else null,
            )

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

            workspaceRoute(
                apiKey = adminKey,
                writeopiaDb = writeopiaDb,
                debugMode = debugMode,
                onWorkspaceCreated = { userId, workspaceId ->
                    TutorialsService.initializeTutorialsForUser(
                        userId = userId,
                        workspaceId = workspaceId,
                        writeopiaDb = writeopiaDb
                    )
                }
            )

            // Users management of the admin web app: signed-in users with the system_admin permission
            adminUsersRoute(writeopiaDb, debugMode, appleAuthorization)

            emailRoute(writeopiaDb, allowlist)

            passwordResetRoute(writeopiaDb)

            if (adminKey != null || debugMode) {
                logger.info("Admin routes are enabled.")
                adminProtectedRoute(adminKey, writeopiaDb, debugMode)
            } else {
                logger.info("Admin key is null. Admin routes are disabled.")
            }
        }

        if (useCloudAi) {
            logger.info("Cloud AI routes are enabled.")
            aiRoute(debugMode, writeopiaDb, embeddings)
        } else {
            logger.info("Cloud AI routes are disabled. Set WRITEOPIA_USE_CLOUD_AI=true to enable.")
        }

        // Public, CDN-cacheable Local AI auto-configuration. Independent of Cloud AI.
        localAiConfigRoute()

        get {
            call.respondText("Hi")
        }
    }
}
