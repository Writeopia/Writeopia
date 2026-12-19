package io.writeopia.api.core.auth.service.external

import io.writeopia.api.core.auth.hash.HashUtils
import io.writeopia.api.core.auth.hash.toBase64
import io.writeopia.api.core.auth.legal.LegalDocuments
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.models.WriteopiaBeUser
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.insertExternalIdentity
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.core.auth.repository.insertUserSignedUpEvent
import io.writeopia.api.core.auth.repository.recordLegalAcceptance
import io.writeopia.connection.logger
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sql.WriteopiaDbBackend
import java.util.UUID

/** Accounts made by signing in with an external provider (Google, Apple). */
internal object ExternalAccounts {
    private const val DEFAULT_WORKSPACE_NAME = "My Workspace"
    private const val WORKSPACE_NAME_MAX_LENGTH = 30
    private const val WORKSPACE_NAME_MIN_LENGTH = 3

    /**
     * Creates an active account linked to the provider's [subject], with a default workspace, the
     * current legal version accepted and the welcome email queued. Call it inside a transaction.
     */
    fun createUser(
        writeopiaDb: WriteopiaDbBackend,
        provider: String,
        subject: String,
        email: String,
        name: String,
        username: String,
        provisionWorkspaceForNewUser: (WriteopiaDbBackend, String, String, String) -> Unit,
        onWorkspaceProvisioned: (String, String) -> Unit,
    ): WriteopiaBeUser {
        val userId = UUID.randomUUID().toString()
        val workspaceId = GenerateId.generate()

        // These accounts never log in with a password, but the column is NOT NULL: store a hash of
        // random bytes nobody knows, so password login for this email can't succeed by accident.
        val salt = HashUtils.generateSalt()
        val unusablePassword = HashUtils.generateSalt().toBase64()
        val passwordHash = HashUtils.hashPassword(unusablePassword, salt).toBase64()

        writeopiaDb.insertUser(
            id = userId,
            name = name,
            username = username,
            email = email,
            password = passwordHash,
            salt = salt.toBase64(),
            status = UserStatus.ACTIVE,
        )

        provisionWorkspaceForNewUser(writeopiaDb, workspaceId, defaultWorkspaceName(name), userId)
        onWorkspaceProvisioned(userId, workspaceId)

        writeopiaDb.insertExternalIdentity(provider, subject, userId)
        writeopiaDb.recordLegalAcceptance(userId, LegalDocuments.VERSION)
        // The welcome email: sent by the communication service once this commits.
        writeopiaDb.insertUserSignedUpEvent(userId, email, name)
        logger.info("${provider.lowercase()} login created user $userId")

        return writeopiaDb.getUserById(userId)
            ?: error("User $userId vanished inside its own creation transaction")
    }

    fun defaultWorkspaceName(name: String): String {
        val firstName = name.trim().substringBefore(' ').trim()
        if (firstName.isEmpty()) return DEFAULT_WORKSPACE_NAME

        val candidate = "$firstName's Workspace"
        val clipped = if (candidate.length > WORKSPACE_NAME_MAX_LENGTH) {
            candidate.take(WORKSPACE_NAME_MAX_LENGTH).trimEnd()
        } else {
            candidate
        }
        return if (clipped.length < WORKSPACE_NAME_MIN_LENGTH) DEFAULT_WORKSPACE_NAME else clipped
    }
}
