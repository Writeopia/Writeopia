@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.auth.service

import io.writeopia.api.core.auth.models.AdminUserApi
import io.writeopia.api.core.auth.models.AdminUserDetailsApi
import io.writeopia.api.core.auth.models.AdminUsersPageApi
import io.writeopia.api.core.auth.models.AdminWorkspaceApi
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.models.WriteopiaBeUser
import io.writeopia.api.core.auth.repository.escapeLikeWildcards
import io.writeopia.api.core.auth.repository.getAccountDeletionByUserId
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.getUserStatus
import io.writeopia.api.core.auth.repository.updateConfirmationCode
import io.writeopia.api.core.auth.service.RefreshTokenService.revokeAllUserTokens
import io.writeopia.api.core.auth.service.apple.AppleAuthorizationClient
import io.writeopia.api.core.auth.service.apple.AppleTokenRevocation
import io.writeopia.api.core.auth.utils.PERMISSION_SYSTEM_ADMIN
import io.writeopia.api.core.email.EmailService
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

enum class AdminActionResult {
    Done,
    NotFound,

    /** The account is being deleted, or isn't in a state the action applies to. */
    WrongStatus,

    /** System admins can't suspend or delete each other, or themselves, from the web app. */
    TargetIsSystemAdmin,
    EmailNotSent,
}

/**
 * What system admins do to the users of Writeopia. Callers check the permission first
 * (requireSystemAdmin).
 */
object AdminUserService {

    /** @param status and [tier] null for any. */
    fun search(
        writeopiaDb: WriteopiaDbBackend,
        query: String,
        status: UserStatus?,
        tier: Tier?,
        limit: Long,
        offset: Long,
    ): AdminUsersPageApi {
        val search = escapeLikeWildcards(query)
        val statusFilter = status?.value.orEmpty()
        val tierFilter = tier?.tierName().orEmpty()

        val users = writeopiaDb.userEntityQueries
            .adminSearchUsers(
                status = statusFilter,
                accountType = tierFilter,
                search = search,
                exactId = query,
                limit = limit,
                offset = offset,
            )
            .executeAsList()
            .map { row ->
                AdminUserApi(
                    id = row.id,
                    name = row.name,
                    username = row.username,
                    email = row.email,
                    createdAt = row.created_at,
                    tier = row.account_type,
                    status = row.status,
                    systemAdmin = row.is_system_admin,
                )
            }
        val total = writeopiaDb.userEntityQueries
            .adminCountUsers(status = statusFilter, accountType = tierFilter, search = search, exactId = query)
            .executeAsOne()

        return AdminUsersPageApi(users, total)
    }

    fun details(writeopiaDb: WriteopiaDbBackend, userId: String): AdminUserDetailsApi? {
        val row = writeopiaDb.userEntityQueries.selectUserById(userId).executeAsOneOrNull() ?: return null

        return AdminUserDetailsApi(
            user = AdminUserApi(
                id = row.id,
                name = row.name,
                username = row.username,
                email = row.email,
                createdAt = row.created_at,
                tier = row.account_type,
                status = row.status,
                systemAdmin = isSystemAdmin(writeopiaDb, userId),
            ),
            workspaces = writeopiaDb.workspaceEntityQueries.getWorkspacesByUserId(userId).executeAsList()
                .map { workspace ->
                    AdminWorkspaceApi(
                        id = workspace.workspace_id,
                        name = workspace.workspace_name,
                        role = workspace.user_role,
                        status = workspace.workspace_status,
                    )
                },
            signInProviders = writeopiaDb.externalIdentityQueries.selectProvidersByUser(userId).executeAsList(),
            activeSessions = writeopiaDb.refreshTokenEntityQueries
                .countActiveTokensByUserId(userId, Clock.System.now().toEpochMilliseconds())
                .executeAsOne(),
            deletionRequestedAt = writeopiaDb.getAccountDeletionByUserId(userId)?.requestedAt,
        )
    }

    /** Blocks every way of signing in and ends the sessions (an access token lasts up to 15 minutes more). */
    fun suspendUser(writeopiaDb: WriteopiaDbBackend, userId: String): AdminActionResult =
        onRegularUser(writeopiaDb, userId) {
            val suspended = writeopiaDb.transactionWithResult {
                val changed = writeopiaDb.userEntityQueries.suspendUser(userId).value > 0
                if (changed) writeopiaDb.revokeAllUserTokens(userId)
                changed
            }
            if (suspended) AdminActionResult.Done else AdminActionResult.WrongStatus
        }

    /**
     * Brings back a suspended account, or confirms one whose email never was. A sign-in that ran
     * while the account was being suspended may have left a token: refused until now, it is
     * revoked here so it doesn't come back with the account.
     */
    fun activateUser(writeopiaDb: WriteopiaDbBackend, userId: String): AdminActionResult =
        onUser(writeopiaDb, userId) {
            val activated = writeopiaDb.transactionWithResult {
                val wasSuspended = writeopiaDb.getUserStatus(userId) == UserStatus.SUSPENDED
                val changed = writeopiaDb.userEntityQueries.activateUser(userId).value > 0
                if (changed && wasSuspended) writeopiaDb.revokeAllUserTokens(userId)
                changed
            }
            if (activated) AdminActionResult.Done else AdminActionResult.WrongStatus
        }

    fun signOutUser(writeopiaDb: WriteopiaDbBackend, userId: String): AdminActionResult =
        onUser(writeopiaDb, userId) {
            writeopiaDb.revokeAllUserTokens(userId)
            AdminActionResult.Done
        }

    /** Emails the user the same code as "Forgot password". The admin never sees it. */
    suspend fun sendPasswordReset(
        writeopiaDb: WriteopiaDbBackend,
        userId: String,
        sendEmail: suspend (email: String, code: String, name: String) -> Boolean =
            EmailService::sendPasswordResetEmail,
    ): AdminActionResult {
        val user = writeopiaDb.getUserById(userId) ?: return AdminActionResult.NotFound
        if (user.status != UserStatus.ACTIVE) return AdminActionResult.WrongStatus

        val code = EmailService.generateConfirmationCode()
        writeopiaDb.updateConfirmationCode(user.email, code, EmailService.getCodeExpiry())

        return if (sendEmail(user.email, code, user.name)) AdminActionResult.Done else AdminActionResult.EmailNotSent
    }

    /** Starts the same deletion as the user's own "Delete account" (AccountDeletionService), and signs them out. */
    suspend fun deleteUser(
        writeopiaDb: WriteopiaDbBackend,
        userId: String,
        appleAuthorization: AppleAuthorizationClient,
    ): AdminActionResult {
        val result = onRegularUser(writeopiaDb, userId) {
            if (AccountDeletionService.requestDeletion(userId, writeopiaDb) == null) {
                AdminActionResult.NotFound
            } else {
                writeopiaDb.revokeAllUserTokens(userId)
                AdminActionResult.Done
            }
        }
        if (result == AdminActionResult.Done) {
            AppleTokenRevocation.revokeAll(writeopiaDb, userId, appleAuthorization)
        }
        return result
    }

    private fun isSystemAdmin(writeopiaDb: WriteopiaDbBackend, userId: String): Boolean =
        writeopiaDb.userPermissionQueries.isGranted(userId, PERMISSION_SYSTEM_ADMIN).executeAsOne()

    private inline fun onUser(
        writeopiaDb: WriteopiaDbBackend,
        userId: String,
        action: (WriteopiaBeUser) -> AdminActionResult,
    ): AdminActionResult = writeopiaDb.getUserById(userId)?.let(action) ?: AdminActionResult.NotFound

    private inline fun onRegularUser(
        writeopiaDb: WriteopiaDbBackend,
        userId: String,
        action: (WriteopiaBeUser) -> AdminActionResult,
    ): AdminActionResult = onUser(writeopiaDb, userId) { user ->
        if (isSystemAdmin(writeopiaDb, userId)) AdminActionResult.TargetIsSystemAdmin else action(user)
    }
}
