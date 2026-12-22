@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.workspaces.repository

import io.writeopia.models.user.WorkspaceUser
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

internal fun WriteopiaDbBackend.listWorkspaces(): List<Workspace> {
    return this.workspaceEntityQueries.getWorkspaces()
        .executeAsList()
        .map { entity ->
            Workspace(
                id = entity.id,
                userId = "",
                name = entity.name,
                lastSync = Instant.DISTANT_PAST,
                selected = false,
                role = ""
            )
        }
}

internal fun WriteopiaDbBackend.getWorkspaceById(workspaceId: String): Workspace? {
    return this.workspaceEntityQueries.getWorkspaceById(workspaceId)
        .executeAsOneOrNull()
        ?.let { entity ->
            Workspace(
                id = entity.id,
                userId = "",
                name = entity.name,
                lastSync = Instant.DISTANT_PAST,
                selected = false,
                role = ""
            )
        }
}

internal fun WriteopiaDbBackend.insertWorkspace(workspace: Workspace) {
    this.workspaceEntityQueries.insert(
        id = workspace.id,
        name = workspace.name,
        icon = null,
        icon_tint = null
    )
}

internal fun WriteopiaDbBackend.insertUserInWorkspace(
    workspaceId: String,
    userId: String,
    role: String
) {
    this.workspaceToUserQueries.insertWorkspaceToUser(
        workspace_id = workspaceId,
        user_id = userId,
        role = role
    )
}

internal fun WriteopiaDbBackend.getWorkspacesByUserId(userId: String): List<Workspace> =
    this.workspaceEntityQueries
        .getWorkspacesByUserId(userId)
        .executeAsList()
        .map { entity ->
            Workspace(
                id = entity.workspace_id,
                userId = entity.user_id,
                name = entity.workspace_name,
                lastSync = Clock.System.now(),
                selected = false,
                role = entity.user_role
            )
        }

// Excludes workspaces mid-account-deletion (status=DELETION_PENDING): once a workspace is
// flipped to that status, no further writes (or membership checks that gate them) should
// succeed, since the deletion saga is actively tearing it down.
internal fun WriteopiaDbBackend.isUserInWorkspace(userId: String, workspaceId: String): Boolean =
    this.workspaceEntityQueries
        .getWorkspacesByUserId(userId)
        .executeAsList()
        .any { entity -> entity.workspace_id == workspaceId && entity.workspace_status != "DELETION_PENDING" }


internal fun WriteopiaDbBackend.isUserAdminInWorkspace(
    userId: String,
    workspaceId: String
): Boolean =
    this.workspaceEntityQueries
        .getWorkspacesByUserIdIfAdmin(userId)
        .executeAsList()
        .any { entity -> entity.workspace_id == workspaceId && entity.workspace_status != "DELETION_PENDING" }

internal fun WriteopiaDbBackend.getUsersInWorkspace(workspaceId: String): List<WorkspaceUser> =
    this.workspaceToUserQueries
        .getUsersInWorkspace(workspaceId)
        .executeAsList()
        .map { workspaceToUser ->
            WorkspaceUser(
                id = workspaceToUser.user_entity_id,
                email = workspaceToUser.user_email,
                name = workspaceToUser.user_name,
                role = workspaceToUser.role,
                username = workspaceToUser.user_username,
            )
        }

internal fun WriteopiaDbBackend.getUsersInWorkspacePaginated(
    workspaceId: String,
    limit: Long,
    offset: Long
): List<WorkspaceUser> =
    this.workspaceToUserQueries
        .getUsersInWorkspacePaginated(workspaceId, limit, offset)
        .executeAsList()
        .map { workspaceToUser ->
            WorkspaceUser(
                id = workspaceToUser.user_entity_id,
                email = workspaceToUser.user_email,
                name = workspaceToUser.user_name,
                role = workspaceToUser.role,
                username = workspaceToUser.user_username,
            )
        }

internal fun WriteopiaDbBackend.countUsersInWorkspace(workspaceId: String): Long =
    this.workspaceToUserQueries
        .countUsersInWorkspace(workspaceId)
        .executeAsOne()

internal fun WriteopiaDbBackend.getUserInWorkspace(
    workspaceId: String,
    username: String
): WorkspaceUser? =
    this.workspaceToUserQueries
        .getUserInWorkspace(workspaceId, username)
        .executeAsOneOrNull()
        ?.let { workspaceToUser ->
            WorkspaceUser(
                id = workspaceToUser.user_entity_id,
                email = workspaceToUser.user_email,
                name = workspaceToUser.user_name,
                role = workspaceToUser.role,
                username = workspaceToUser.user_username,
            )
        }

internal suspend fun WriteopiaDbBackend.removeUserFromWorkspace(
    workspaceId: String,
    userId: String
) {
    this.workspaceToUserQueries.removeUserFromWorkspace(workspaceId, userId)
}

fun WriteopiaDbBackend.changeWorkspaceName(workspaceId: String, newName: String) {
    this.workspaceEntityQueries.changeName(newName, workspaceId)
}

/** Idempotent: no-op if the workspace is already DELETION_PENDING. Returns true if this call changed it. */
suspend fun WriteopiaDbBackend.setWorkspaceStatusDeletionPending(workspaceId: String): Boolean =
    this.workspaceEntityQueries.setStatusDeletionPending(workspaceId).await() > 0

/** Null when the workspace doesn't exist. */
fun WriteopiaDbBackend.getWorkspaceStatus(workspaceId: String): String? =
    this.workspaceEntityQueries.selectStatus(workspaceId).executeAsOneOrNull()

/** True when it marked the workspace: [userId] was still an admin of it (see the query). */
suspend fun WriteopiaDbBackend.setWorkspaceStatusDeletionPendingIfAdmin(workspaceId: String, userId: String): Boolean =
    this.workspaceEntityQueries.setStatusDeletionPendingIfAdmin(workspaceId, userId).await() > 0

fun WriteopiaDbBackend.deleteWorkspace(workspaceId: String) {
    this.workspaceEntityQueries.delete(workspaceId)
}

fun WriteopiaDbBackend.changeWorkspaceRoleForUser(
    workspaceId: String,
    userId: String,
    newRole: String
) {
    this.workspaceToUserQueries.changeRole(
        workspace_id = workspaceId,
        user_id = userId,
        role = newRole
    )
}

fun WriteopiaDbBackend.countAdminsInWorkspace(workspaceId: String): Long =
    this.workspaceToUserQueries.countAdminsInWorkspace(workspaceId).executeAsOne()

fun WriteopiaDbBackend.getUserRoleInWorkspace(workspaceId: String, userId: String): String? =
    this.workspaceToUserQueries.getUserRoleInWorkspace(workspaceId, userId).executeAsOneOrNull()
