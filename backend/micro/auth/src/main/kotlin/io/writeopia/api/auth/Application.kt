package io.writeopia.api.auth

import io.writeopia.api.core.server.logAtInfo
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
import io.writeopia.connection.logger
import io.writeopia.databse.configurePersistence
import io.writeopia.sql.WriteopiaDbBackend

fun main() {
    logAtInfo()
    embeddedServer(
        CIO,
        port = 8080,
        host = "0.0.0.0",
        module = Application::module
    ).start(wait = true)
}

fun Application.module(
    writeopiaDb: WriteopiaDbBackend? = configurePersistence(),
    debugMode: Boolean = System.getenv("WRITEOPIA_DEBUG_MODE")?.toBoolean() ?: false,
    stagingMode: Boolean = System.getenv("WRITEOPIA_STAGING_MODE")?.toBoolean() ?: false,
    adminKey: String? = System.getenv("ADMIN_KEY"),
    googleTokenVerifier: GoogleTokenVerifier = GoogleJwksTokenVerifier(GoogleOAuthEnv.allowedClientIds()),
    googleCodeExchanger: GoogleCodeExchanger = GoogleHttpCodeExchanger(GoogleOAuthEnv.clientSecrets()),
    appleTokenVerifier: AppleTokenVerifier = AppleJwksTokenVerifier(AppleSignInEnv.allowedClientIds()),
    appleAuthorization: AppleAuthorizationClient = AppleSignInEnv.authorizationClient(),
    allowlist: AccountAllowlist = AccountAllowlist.fromEnv(stagingMode),
) {
    logger.info("Auth microservice starting - debug: $debugMode, staging: $stagingMode")
    logger.info("Sign-up and sign-in: $allowlist")
    logger.info(
        "Google sign-in: ${GoogleOAuthEnv.allowedClientIds().size} allowed client id(s), " +
            "${GoogleOAuthEnv.clientSecrets().size} client secret(s) configured"
    )
    logger.info(
        "Apple sign-in: ${AppleSignInEnv.allowedClientIds().size} allowed client id(s), " +
            "web ${if (AppleSignInEnv.servicesId() != null) "configured" else "NOT configured (APPLE_SERVICES_ID)"}, " +
            "apps ${if (AppleSignInEnv.appServicesId() != null) "configured" else "NOT configured (APPLE_APP_SERVICES_ID)"}, " +
            "revocation ${if (appleAuthorization.isConfigured) "configured" else "NOT configured (APPLE_KEY_ID, APPLE_PRIVATE_KEY)"}"
    )
    installCORS(stagingMode)
    installAuth()
    configureRouting(
        writeopiaDb,
        debugMode = debugMode,
        adminKey = adminKey,
        googleTokenVerifier = googleTokenVerifier,
        googleCodeExchanger = googleCodeExchanger,
        appleTokenVerifier = appleTokenVerifier,
        appleAuthorization = appleAuthorization,
        allowlist = allowlist,
    )
    configureSerialization()
}
