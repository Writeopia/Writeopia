package io.writeopia.api.core.auth.utils

import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleHttpAuthorizationClient
import io.writeopia.api.core.auth.service.apple.NotConfiguredAppleAuthorization
import io.writeopia.connection.logger

/**
 * Sign in with Apple configuration.
 *
 * The accepted audiences of identity tokens are public: the bundle id of the native iOS/macOS
 * app, overridable with `APPLE_CLIENT_IDS` (comma separated), and the Services ID of the web app,
 * `APPLE_SERVICES_ID`. The team id is public as well.
 *
 * The web app's codes are exchanged with the Return URL they were issued for,
 * `APPLE_WEB_REDIRECT_URI`, which must be one registered on the Services ID and the one the web
 * app sends to Apple (by default its login page, `https://<domain>/auth/login`).
 *
 * The Compose apps (Android, desktop) have a Services ID of their own, `APPLE_APP_SERVICES_ID`
 * (`io.writeopia.apps`), also an accepted audience. Its only Return URL is the relay of the auth
 * service, `APPLE_APP_REDIRECT_URI` (`https://writeopia.io/api/auth/login/apple/callback`), sent
 * again when their codes are exchanged.
 *
 * The Sign in with Apple key (a `.p8` from Certificates, Identifiers & Profiles -> Keys) signs the
 * client secret used to exchange authorization codes and revoke tokens. It comes only from
 * `APPLE_KEY_ID` and `APPLE_PRIVATE_KEY` (the PEM text of the `.p8`). Without them sign-in still
 * works, but nothing can be revoked when an account is deleted, which the App Store requires.
 */
object AppleSignInEnv {
    const val BUNDLE_ID = "io.writeopia.WriteopiaNative"
    const val TEAM_ID = "XS9T33P62D"

    fun allowedClientIds(): List<String> =
        (
            (parseList(System.getenv("APPLE_CLIENT_IDS")) ?: listOf(BUNDLE_ID)) +
                listOfNotNull(servicesId(), appServicesId())
            ).distinct()

    /** The Services ID of Sign in with Apple on the web; null when the web app has none. */
    fun servicesId(): String? = System.getenv("APPLE_SERVICES_ID")?.trim()?.takeIf { it.isNotEmpty() }

    /** The Services ID of Sign in with Apple in the Compose apps; null when they have none. */
    fun appServicesId(): String? = env("APPLE_APP_SERVICES_ID")

    /** The redirect URI of each Services ID (web app, Compose apps), sent when its codes are exchanged. */
    fun redirectUris(): Map<String, String> =
        redirectUris(
            servicesId = servicesId(),
            webRedirectUri = env("APPLE_WEB_REDIRECT_URI"),
            appServicesId = appServicesId(),
            appRedirectUri = env("APPLE_APP_REDIRECT_URI"),
        )

    internal fun redirectUris(
        servicesId: String?,
        webRedirectUri: String?,
        appServicesId: String?,
        appRedirectUri: String?,
    ): Map<String, String> = buildMap {
        if (servicesId != null) {
            if (webRedirectUri != null) {
                put(servicesId, webRedirectUri)
            } else {
                logger.error("APPLE_SERVICES_ID is set without APPLE_WEB_REDIRECT_URI: Apple refuses the codes of web sign-ins")
            }
        }
        if (appServicesId != null) {
            if (appRedirectUri != null) {
                put(appServicesId, appRedirectUri)
            } else {
                logger.error("APPLE_APP_SERVICES_ID is set without APPLE_APP_REDIRECT_URI: Apple refuses the codes of app sign-ins")
            }
        }
    }

    private fun env(name: String): String? = System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }

    fun teamId(): String = System.getenv("APPLE_TEAM_ID")?.trim()?.takeIf { it.isNotEmpty() } ?: TEAM_ID

    fun authorizationClient(): AppleAuthorizationClient {
        val keyId = System.getenv("APPLE_KEY_ID")?.trim()?.takeIf { it.isNotEmpty() }
        val privateKey = System.getenv("APPLE_PRIVATE_KEY")?.takeIf { it.isNotBlank() }
        if (keyId == null || privateKey == null) return NotConfiguredAppleAuthorization

        return try {
            AppleHttpAuthorizationClient(
                teamId = teamId(),
                keyId = keyId,
                privateKeyPem = privateKey,
                redirectUris = redirectUris(),
            )
        } catch (e: Exception) {
            logger.error("APPLE_PRIVATE_KEY can't be read, Apple tokens won't be revoked: ${e.message}")
            NotConfiguredAppleAuthorization
        }
    }

    internal fun parseList(raw: String?): List<String>? =
        raw?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
}
