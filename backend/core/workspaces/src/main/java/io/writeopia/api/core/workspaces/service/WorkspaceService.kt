@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.workspaces.service

import com.google.cloud.run.v2.EnvVar
import com.google.cloud.run.v2.JobName
import com.google.cloud.run.v2.JobsClient
import com.google.cloud.run.v2.RunJobRequest
import io.writeopia.api.core.auth.repository.getUserByEmail
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.getUserByUsernameOrEmail
import io.writeopia.api.core.workspaces.models.AddUserResult
import io.writeopia.api.core.workspaces.repository.countUsersInWorkspace
import io.writeopia.api.core.workspaces.repository.isUserInWorkspace
import io.writeopia.api.core.workspaces.repository.isUserAdminInWorkspace
import io.writeopia.api.core.workspaces.repository.getUserRoleInWorkspace
import io.writeopia.api.core.workspaces.repository.changeWorkspaceRoleForUser
import io.writeopia.api.core.workspaces.repository.countAdminsInWorkspace
import io.writeopia.api.core.workspaces.repository.getUserInWorkspace
import io.writeopia.api.core.workspaces.repository.getUsersInWorkspace
import io.writeopia.api.core.workspaces.repository.getUsersInWorkspacePaginated
import io.writeopia.api.core.workspaces.repository.getWorkspaceById
import io.writeopia.api.core.workspaces.repository.getWorkspaceStatus
import io.writeopia.api.core.workspaces.repository.getWorkspacesByUserId
import io.writeopia.api.core.workspaces.repository.insertUserInWorkspace
import io.writeopia.api.core.workspaces.repository.insertWorkspace
import io.writeopia.connection.logger
import io.writeopia.databse.transactionReadCommitted
import io.writeopia.models.user.PaginatedWorkspaceUsers
import io.writeopia.models.user.WorkspaceUser
import io.writeopia.sdk.models.workspace.Role
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

object WorkspaceService {

    fun getWorkspacesByUserEmail(
        userEmail: String,
        writeopiaDb: WriteopiaDbBackend
    ): List<Workspace> =
        writeopiaDb.getUserByEmail(userEmail)
            ?.id
            ?.let(writeopiaDb::getWorkspacesByUserId)
            ?: emptyList()

    fun getWorkspacesByUserId(
        userId: String,
        writeopiaDb: WriteopiaDbBackend
    ): List<Workspace> = writeopiaDb.getWorkspacesByUserId(userId)

    fun getUsersInWorkspace(
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend
    ): List<WorkspaceUser> = writeopiaDb.getUsersInWorkspace(workspaceId)

    fun getUsersInWorkspacePaginated(
        workspaceId: String,
        page: Int,
        pageSize: Int,
        writeopiaDb: WriteopiaDbBackend
    ): PaginatedWorkspaceUsers {
        val safePage = page.coerceAtLeast(1)
        val safePageSize = pageSize.coerceIn(1, 100)
        val offset = (safePage - 1) * safePageSize
        val users = writeopiaDb.getUsersInWorkspacePaginated(
            workspaceId,
            safePageSize.toLong(),
            offset.toLong()
        )
        val totalCount = writeopiaDb.countUsersInWorkspace(workspaceId)
        val totalPages = ((totalCount + safePageSize - 1) / safePageSize).toInt()

        return PaginatedWorkspaceUsers(
            users = users,
            page = safePage,
            pageSize = safePageSize,
            totalCount = totalCount.toInt(),
            totalPages = totalPages,
            hasNextPage = safePage < totalPages
        )
    }

    fun getUserInWorkspace(
        workspaceId: String,
        username: String,
        writeopiaDb: WriteopiaDbBackend
    ): WorkspaceUser? = writeopiaDb.getUserInWorkspace(workspaceId, username)

    /**
     * Creates a workspace and adds the user as admin in a single transaction.
     * This ensures atomicity - either both operations succeed or neither does.
     *
     * @return the workspace ID if successful
     */
    fun createWorkspaceWithOwner(
        workspaceId: String,
        workspaceName: String,
        userId: String,
        writeopiaDb: WriteopiaDbBackend
    ): String {
        writeopiaDb.transaction {
            writeopiaDb.insertWorkspace(
                Workspace(
                    id = workspaceId,
                    userId = "",
                    name = workspaceName,
                    lastSync = Instant.DISTANT_PAST,
                    selected = false,
                    role = ""
                )
            )
            writeopiaDb.insertUserInWorkspace(workspaceId, userId, Role.ADMIN.value)
        }
        return workspaceId
    }

    /**
     * The stored form of [value]: one of [Role]'s values, whatever its case, or null for anything
     * else. Every role written goes through it, because the admin checks in SQL compare with
     * 'ADMIN' exactly: an "admin" stored as it came would be an admin to nobody. "USER", which
     * the native app sends for a member, is stored as [Role.EDITOR].
     */
    fun canonicalRole(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.equals(NATIVE_MEMBER_ROLE, ignoreCase = true)) return Role.EDITOR.value
        return Role.entries.find { it.value.equals(trimmed, ignoreCase = true) }?.value
    }

    /** The native app's name for a member that isn't an admin (Swift `WorkspaceRole.user`). */
    private const val NATIVE_MEMBER_ROLE = "USER"

    /**
     * Puts [username] (a username or an email) in [workspaceId] with [role], for the admin-key
     * route. A member already there gets [role], but never when that would leave the workspace
     * without an admin, nor in a workspace being deleted. Locked like [changeMemberRole].
     */
    fun addUserToWorkspaceAdmin(
        username: String,
        workspaceId: String,
        role: String,
        writeopiaDb: WriteopiaDbBackend
    ): AddUserResult {
        val newRole = canonicalRole(role) ?: return AddUserResult.INVALID_ROLE

        return writeopiaDb.transactionReadCommitted {
            writeopiaDb.workspaceEntityQueries.lockWorkspace(workspaceId).executeAsOneOrNull()
                ?: return@transactionReadCommitted AddUserResult.USER_NOT_FOUND
            if (writeopiaDb.getWorkspaceStatus(workspaceId) == DELETION_PENDING) {
                return@transactionReadCommitted AddUserResult.WORKSPACE_DELETING
            }
            val user = writeopiaDb.getUserByUsernameOrEmail(username)
                ?: return@transactionReadCommitted AddUserResult.USER_NOT_FOUND

            if (demotesLastAdmin(writeopiaDb, workspaceId, user.id, newRole)) {
                return@transactionReadCommitted AddUserResult.LAST_ADMIN
            }

            writeopiaDb.insertUserInWorkspace(workspaceId, user.id, newRole)
            AddUserResult.SUCCESS
        }
    }

    /**
     * Adds [username] (a username or an email) to [workspaceId] with [role]. Only adds: a member
     * already there is refused whichever way they are named, since the insert would otherwise
     * overwrite their role (and could demote the last admin, bypassing [changeMemberRole]).
     * Nothing is added to a workspace being deleted.
     */
    fun addUserToWorkspaceSecure(
        username: String,
        workspaceId: String,
        role: String,
        writeopiaDb: WriteopiaDbBackend
    ): AddUserResult {
        val newRole = canonicalRole(role) ?: return AddUserResult.INVALID_ROLE

        return writeopiaDb.transactionReadCommitted {
            writeopiaDb.workspaceEntityQueries.lockWorkspace(workspaceId).executeAsOneOrNull()
            if (writeopiaDb.getWorkspaceStatus(workspaceId) == DELETION_PENDING) {
                return@transactionReadCommitted AddUserResult.WORKSPACE_DELETING
            }

            val userId = writeopiaDb.getUserByUsernameOrEmail(username)?.id
                ?: return@transactionReadCommitted AddUserResult.USER_NOT_FOUND

            if (writeopiaDb.getUserRoleInWorkspace(workspaceId, userId) != null) {
                return@transactionReadCommitted AddUserResult.USER_ALREADY_IN_WORKSPACE
            }

            writeopiaDb.insertUserInWorkspace(workspaceId, userId, newRole)
            AddUserResult.SUCCESS
        }
    }

    /**
     * Whether giving [userId] [newRole] would leave [workspaceId] with no admin. The current role
     * is compared exactly, like [countAdminsInWorkspace]: a legacy "admin" row isn't counted as
     * an admin, so demoting it never takes one away.
     */
    private fun demotesLastAdmin(
        writeopiaDb: WriteopiaDbBackend,
        workspaceId: String,
        userId: String,
        newRole: String
    ): Boolean {
        val currentRole = writeopiaDb.getUserRoleInWorkspace(workspaceId, userId) ?: return false
        return currentRole == Role.ADMIN.value &&
            newRole != Role.ADMIN.value &&
            writeopiaDb.countAdminsInWorkspace(workspaceId) <= 1
    }

    sealed interface RemoveMemberResult {
        data object Removed : RemoveMemberResult

        /** The requester is neither an admin of the workspace nor removing themselves. */
        data object Forbidden : RemoveMemberResult

        /** The user to remove isn't a member of the workspace. */
        data object NotMember : RemoveMemberResult

        /** The user is the workspace's last admin: removing them would leave it without one. */
        data object LastAdmin : RemoveMemberResult
    }

    /**
     * Removes [userId] from [workspaceId] for [requesterId]: an admin may remove anyone, any
     * member may remove themselves (leave). Never the last admin, and nothing in a workspace
     * being deleted (its members are who can finish the deletion). Runs in one transaction with
     * the workspace row locked, so two removals (or a removal and a demotion, see
     * [changeMemberRole]) can't both pass the admin count.
     */
    fun removeMember(
        requesterId: String,
        userId: String,
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend
    ): RemoveMemberResult =
        writeopiaDb.transactionReadCommitted {
            writeopiaDb.workspaceEntityQueries.lockWorkspace(workspaceId).executeAsOneOrNull()

            // Both read only workspaces not being deleted.
            val requesterIsAdmin = writeopiaDb.isUserAdminInWorkspace(requesterId, workspaceId)
            val leaving = requesterId == userId && writeopiaDb.isUserInWorkspace(requesterId, workspaceId)
            if (!requesterIsAdmin && !leaving) return@transactionReadCommitted RemoveMemberResult.Forbidden

            val role = writeopiaDb.getUserRoleInWorkspace(workspaceId, userId)
                ?: return@transactionReadCommitted RemoveMemberResult.NotMember

            // Exact, like the count (see demotesLastAdmin).
            if (role == Role.ADMIN.value && writeopiaDb.countAdminsInWorkspace(workspaceId) <= 1) {
                return@transactionReadCommitted RemoveMemberResult.LastAdmin
            }

            writeopiaDb.workspaceToUserQueries.removeUserFromWorkspace(workspaceId, userId)
            RemoveMemberResult.Removed
        }

    sealed interface ChangeRoleResult {
        data object Changed : ChangeRoleResult

        /** The requester isn't an admin of the workspace (or it is being deleted). */
        data object Forbidden : ChangeRoleResult

        /** The user isn't a member of the workspace. */
        data object NotMember : ChangeRoleResult

        /** The user is the workspace's last admin: demoting them would leave it without one. */
        data object LastAdmin : ChangeRoleResult

        /** The new role isn't one of [Role]'s. */
        data object InvalidRole : ChangeRoleResult
    }

    /**
     * Gives [userId] the role [newRole] in [workspaceId], for [requesterId], who must be an admin.
     * Never demotes the last admin. Locked like [removeMember] (same workspace row), so two admins
     * demoting each other at the same moment can't both succeed, nor a demotion race a removal.
     */
    fun changeMemberRole(
        requesterId: String,
        userId: String,
        workspaceId: String,
        newRole: String,
        writeopiaDb: WriteopiaDbBackend,
        /** Skips the requester's admin check, like runIfAdmin does in debug mode. */
        debugMode: Boolean = false
    ): ChangeRoleResult {
        val role = canonicalRole(newRole) ?: return ChangeRoleResult.InvalidRole

        return writeopiaDb.transactionReadCommitted {
            writeopiaDb.workspaceEntityQueries.lockWorkspace(workspaceId).executeAsOneOrNull()

            if (!debugMode && !writeopiaDb.isUserAdminInWorkspace(requesterId, workspaceId)) {
                return@transactionReadCommitted ChangeRoleResult.Forbidden
            }

            if (writeopiaDb.getUserRoleInWorkspace(workspaceId, userId) == null) {
                return@transactionReadCommitted ChangeRoleResult.NotMember
            }

            if (demotesLastAdmin(writeopiaDb, workspaceId, userId, role)) {
                return@transactionReadCommitted ChangeRoleResult.LastAdmin
            }

            writeopiaDb.changeWorkspaceRoleForUser(workspaceId = workspaceId, userId = userId, newRole = role)
            ChangeRoleResult.Changed
        }
    }

    suspend fun removeUserFromWorkspace(
        userId: String,
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend
    ): Boolean = removeUnlessDeleting(userId, workspaceId, writeopiaDb)

    /**
     * A workspace being deleted keeps its members: they are who can finish the deletion. The
     * status is read with the workspace row locked, in the transaction of the removal, so a
     * deletion starting at the same moment (an UPDATE of that row) waits for the removal to end
     * instead of slipping in between the check and the delete.
     */
    private fun removeUnlessDeleting(
        userId: String,
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend
    ): Boolean = writeopiaDb.transactionReadCommitted {
        writeopiaDb.workspaceEntityQueries.lockWorkspace(workspaceId).executeAsOneOrNull()
        if (writeopiaDb.getWorkspaceStatus(workspaceId) == DELETION_PENDING) return@transactionReadCommitted false

        writeopiaDb.workspaceToUserQueries.removeUserFromWorkspace(workspaceId, userId)
        true
    }

    suspend fun removeUserFromWorkspaceByEmail(
        userEmail: String,
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend
    ): Boolean {
        val user = writeopiaDb.getUserByEmail(userEmail) ?: return false
        return removeUnlessDeleting(user.id, workspaceId, writeopiaDb)
    }

    // Cloud Run Job configuration - read from environment variables
    private val gcpProject: String? = System.getenv("GCP_PROJECT")
    private val gcpRegion: String? = System.getenv("GCP_REGION")
    private val exportJobName: String = System.getenv("EXPORT_JOB_NAME") ?: "writeopia-export"

    /**
     * Triggers a workspace export job.
     * This will start a Cloud Run job that exports all documents and folders
     * from the workspace and sends a download link to the user's email.
     *
     * @param userId The ID of the user requesting the export
     * @param workspaceId The ID of the workspace to export
     * @param writeopiaDb The database connection
     * @return true if the export job was started successfully, false otherwise
     */
    fun triggerWorkspaceExport(
        userId: String,
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend
    ): Boolean {
        return try {
            val user = writeopiaDb.getUserById(userId)
            if (user == null) {
                logger.error("[Export] User not found: $userId")
                return false
            }

            val workspace = writeopiaDb.getWorkspaceById(workspaceId)
            if (workspace == null) {
                logger.error("[Export] Workspace not found: $workspaceId")
                return false
            }

            // Check if GCP configuration is available
            if (gcpProject == null || gcpRegion == null) {
                logger.error("[Export] GCP_PROJECT or GCP_REGION environment variables not set")
                logger.error("[Export] GCP_PROJECT: $gcpProject, GCP_REGION: $gcpRegion")
                return false
            }

            logger.info("[Export] Triggering Cloud Run Job...")
            logger.info("[Export] Project: $gcpProject, Region: $gcpRegion, Job: $exportJobName")
            logger.info("[Export] User: ${user.email}, Workspace: $workspaceId")

            // Create the job client and run the job
            JobsClient.create().use { jobsClient ->
                val jobName = JobName.of(gcpProject, gcpRegion, exportJobName)

                // Build environment variable overrides
                val envVars = listOf(
                    EnvVar.newBuilder().setName("EXPORT_WORKSPACE_ID").setValue(workspaceId).build(),
                    EnvVar.newBuilder().setName("EXPORT_USER_ID").setValue(userId).build(),
                    EnvVar.newBuilder().setName("EXPORT_USER_EMAIL").setValue(user.email).build(),
                    EnvVar.newBuilder().setName("EXPORT_USER_NAME").setValue(user.name).build()
                )

                // Create the run job request with environment overrides
                val request = RunJobRequest.newBuilder()
                    .setName(jobName.toString())
                    .setOverrides(
                        RunJobRequest.Overrides.newBuilder()
                            .addContainerOverrides(
                                RunJobRequest.Overrides.ContainerOverride.newBuilder()
                                    .addAllEnv(envVars)
                                    .build()
                            )
                            .build()
                    )
                    .build()

                // Execute the job asynchronously (non-blocking)
                val operation = jobsClient.runJobAsync(request)
                logger.info("[Export] Job triggered successfully. Operation name: ${operation.name}")
            }

            true
        } catch (e: Exception) {
            logger.error("[Export] Failed to trigger workspace export", e)
            false
        }
    }


    private const val DELETION_PENDING = "DELETION_PENDING"
}
