package io.writeopia.api.geteway

import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleJwksTokenVerifier
import io.writeopia.api.core.auth.service.apple.AppleTokenVerifier
import io.writeopia.api.core.auth.service.google.GoogleCodeExchanger
import io.writeopia.api.core.auth.service.google.GoogleHttpCodeExchanger
import io.writeopia.api.core.auth.service.google.GoogleJwksTokenVerifier
import io.writeopia.api.core.auth.service.google.GoogleTokenVerifier
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.api.core.auth.utils.AppleSignInEnv
import io.writeopia.api.core.auth.utils.GoogleOAuthEnv
import io.writeopia.api.core.auth.utils.installAuth
import io.writeopia.api.core.server.configureSerialization
import io.writeopia.api.core.server.installCORS
import io.writeopia.api.embeddings.Embedder
import io.writeopia.api.embeddings.EmbeddingStore
import io.writeopia.connection.logger
import io.writeopia.databse.configurePersistence
import io.writeopia.plugins.configureEditorSockets
import io.writeopia.sql.WriteopiaDbBackend

fun main() {
    embeddedServer(
        CIO,
        port = 8080,
//        host = "127.0.0.1",
        host = "0.0.0.0",
        module = Application::module
    ).start(wait = true)
}

fun Application.module(
    writeopiaDb: WriteopiaDbBackend? = null,
    useAi: Boolean = System.getenv("WRITEOPIA_USE_AI")?.toBoolean() ?: false,
    debugMode: Boolean = System.getenv("WRITEOPIA_DEBUG_MODE")?.toBoolean() ?: false,
    stagingMode: Boolean = System.getenv("WRITEOPIA_STAGING_MODE")?.toBoolean() ?: false,
    adminKey: String? = System.getenv("ADMIN_KEY"),
    /** The embeddings to use instead of Gemini + pgvector from the environment; tests pass fakes. */
    embedder: Embedder? = null,
    embeddingStore: EmbeddingStore? = null,
    googleTokenVerifier: GoogleTokenVerifier = GoogleJwksTokenVerifier(GoogleOAuthEnv.allowedClientIds()),
    googleCodeExchanger: GoogleCodeExchanger = GoogleHttpCodeExchanger(GoogleOAuthEnv.clientSecrets()),
    appleTokenVerifier: AppleTokenVerifier = AppleJwksTokenVerifier(AppleSignInEnv.allowedClientIds()),
    appleAuthorization: AppleAuthorizationClient = AppleSignInEnv.authorizationClient(),
    allowlist: AccountAllowlist = AccountAllowlist.fromEnv(stagingMode),
) {
    val db = writeopiaDb ?: configurePersistence()
    logger.info("debug: $debugMode, staging: $stagingMode")
    logger.info("Sign-up and sign-in: $allowlist")
    installCORS(stagingMode)
    installAuth()
    configureRouting(
        db,
        useAi,
        debugMode = debugMode,
        adminKey = adminKey,
        embedder = embedder,
        embeddingStore = embeddingStore,
        googleTokenVerifier = googleTokenVerifier,
        googleCodeExchanger = googleCodeExchanger,
        appleTokenVerifier = appleTokenVerifier,
        appleAuthorization = appleAuthorization,
        allowlist = allowlist,
    )
    configureSerialization()
    configureEditorSockets()
    configureHTTP()
}
