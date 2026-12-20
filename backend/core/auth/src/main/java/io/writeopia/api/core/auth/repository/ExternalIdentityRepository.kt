@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.auth.repository

import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

const val PROVIDER_GOOGLE = "GOOGLE"
const val PROVIDER_APPLE = "APPLE"

/** A provider refresh token stored to revoke the link later, and the client it was issued to. */
data class StoredRefreshToken(val subject: String, val refreshToken: String, val clientId: String?)

fun WriteopiaDbBackend.getUserIdByExternalIdentity(provider: String, subject: String): String? =
    this.externalIdentityQueries
        .selectUserIdByProviderAndSubject(provider, subject)
        .executeAsOneOrNull()

fun WriteopiaDbBackend.insertExternalIdentity(provider: String, subject: String, userId: String) {
    this.externalIdentityQueries.insertExternalIdentity(
        provider = provider,
        subject = subject,
        user_id = userId,
        created_at = Clock.System.now().toEpochMilliseconds(),
    )
}

fun WriteopiaDbBackend.setExternalIdentityRefreshToken(
    provider: String,
    subject: String,
    refreshToken: String?,
    clientId: String?,
) {
    this.externalIdentityQueries.setRefreshToken(refreshToken, clientId, provider, subject)
}

/**
 * Stores [refreshToken] only when the identity has no token yet. False when another one is there
 * (a sign-in racing this one stored its own): the caller then revokes [refreshToken], which would
 * otherwise be kept nowhere and never revoked.
 */
fun WriteopiaDbBackend.setExternalIdentityRefreshTokenIfEmpty(
    provider: String,
    subject: String,
    refreshToken: String,
    clientId: String?,
): Boolean =
    this.externalIdentityQueries
        .setRefreshTokenIfEmpty(refreshToken, clientId, provider, subject)
        .executeAsOneOrNull() != null

/** Clears the stored token only while it is still [refreshToken]: a newer one is kept. */
fun WriteopiaDbBackend.clearExternalIdentityRefreshToken(provider: String, subject: String, refreshToken: String) {
    this.externalIdentityQueries.clearRefreshToken(provider, subject, refreshToken)
}

fun WriteopiaDbBackend.hasExternalIdentityRefreshToken(provider: String, subject: String): Boolean =
    this.externalIdentityQueries.hasRefreshToken(provider, subject).executeAsOneOrNull() == true

fun WriteopiaDbBackend.getExternalIdentityRefreshTokens(userId: String, provider: String): List<StoredRefreshToken> =
    this.externalIdentityQueries
        .selectRefreshTokensByUser(userId, provider)
        .executeAsList()
        .mapNotNull { row -> row.refresh_token?.let { StoredRefreshToken(row.subject, it, row.client_id) } }
