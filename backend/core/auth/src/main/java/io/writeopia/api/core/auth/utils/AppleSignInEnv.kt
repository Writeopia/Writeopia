package io.writeopia.api.core.auth.utils

import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleHttpAuthorizationClient
import io.writeopia.api.core.auth.service.apple.NotConfiguredAppleAuthorization
import io.writeopia.connection.logger

/**
 * Sign in with Apple configuration.
 *
 * The accepted audiences of identity tokens are public: the bundle id of the native iOS/macOS
 * app, overridable with `APPLE_CLIENT_IDS` (comma separated). The team id is public as well.
 *
 * The Sign in with Apple key (a `.p8` from Certificates, Identifiers & Profiles -> Keys) signs the
 * client secret used to exchange authorization codes and revoke tokens. It comes only from
 * `APPLE_KEY_ID` and `APPLE_PRIVATE_KEY` (the PEM text of the `.p8`). Without them sign-in still
 * works, but nothing can be revoked when an account is deleted, which the App Store requires.
 */
object AppleSignInEnv {
    const val BUNDLE_ID = "io.writeopia.WriteopiaNative"
    const val TEAM_ID = "XS9T33P62D"

    fun allowedClientIds(): List<String> = parseList(System.getenv("APPLE_CLIENT_IDS")) ?: listOf(BUNDLE_ID)

    fun teamId(): String = System.getenv("APPLE_TEAM_ID")?.trim()?.takeIf { it.isNotEmpty() } ?: TEAM_ID

    fun authorizationClient(): AppleAuthorizationClient {
        val keyId = System.getenv("APPLE_KEY_ID")?.trim()?.takeIf { it.isNotEmpty() }
        val privateKey = System.getenv("APPLE_PRIVATE_KEY")?.takeIf { it.isNotBlank() }
        if (keyId == null || privateKey == null) return NotConfiguredAppleAuthorization

        return try {
            AppleHttpAuthorizationClient(teamId = teamId(), keyId = keyId, privateKeyPem = privateKey)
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
