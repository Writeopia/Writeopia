package io.writeopia.api.documents.documents.service

import io.writeopia.api.core.workspaces.repository.getUserRoleInWorkspace
import io.writeopia.api.core.workspaces.repository.setWorkspaceStatusDeletionPending
import io.writeopia.api.documents.documents.repository.hardDeleteWorkspaceContents
import io.writeopia.api.embeddings.EmbeddingStore
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.sdk.models.workspace.Role
import io.writeopia.sql.WriteopiaDbBackend

/**
 * Deletes a workspace and everything in it, for every member: the same teardown the account
 * deletion does for a workspace whose sole admin leaves, asked for by an admin from the
 * danger zone of the settings.
 */
object WorkspaceDeletionService {

    sealed interface Result {
        data object Deleted : Result

        /** The user isn't an admin of the workspace (or the workspace is gone). */
        data object Forbidden : Result
    }

    /**
     * An admin may delete the workspace. The role is read from the membership, not through
     * runIfAdmin, so a deletion that failed half way (the workspace left DELETION_PENDING)
     * can be asked for again.
     */
    fun canDelete(userId: String, workspaceId: String, writeopiaDb: WriteopiaDbBackend): Boolean =
        writeopiaDb.getUserRoleInWorkspace(workspaceId, userId)
            ?.equals(Role.ADMIN.value, ignoreCase = true) == true

    suspend fun deleteWorkspace(
        userId: String,
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend,
        embeddingStore: EmbeddingStore?,
        webPresentationStorage: WebPresentationStorage?,
    ): Result {
        if (!canDelete(userId, workspaceId, writeopiaDb)) return Result.Forbidden

        tearDown(workspaceId, writeopiaDb, embeddingStore, webPresentationStorage)
        return Result.Deleted
    }

    /**
     * Shared with the account deletion. [afterContents] runs inside the transaction, after the
     * rows are gone (the account deletion marks its row completed there).
     */
    suspend fun tearDown(
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend,
        embeddingStore: EmbeddingStore?,
        webPresentationStorage: WebPresentationStorage?,
        afterContents: () -> Unit = {},
    ) {
        // Standalone, commits immediately: the write guards (runIfMember/runIfAdmin) refuse
        // the workspace for the whole teardown, however long it takes.
        writeopiaDb.setWorkspaceStatusDeletionPending(workspaceId)

        // The published pages are public: they go first, outside the transaction (a bucket
        // can't roll back). A failure throws and leaves the rows, so asking again finishes it;
        // deleting pages already gone is a no-op.
        webPresentationStorage?.deleteWorkspace(workspaceId)

        // One transaction: a crash leaves everything as it was, and a retry runs it again from
        // scratch (deleting rows already gone is a no-op).
        writeopiaDb.transaction {
            writeopiaDb.hardDeleteWorkspaceContents(workspaceId)
            // The embedding tables sit outside the SQLDelight schema (pgvector), same connection.
            embeddingStore?.deleteDocumentsByWorkspace(workspaceId)
            embeddingStore?.deleteFoldersByWorkspace(workspaceId)
            afterContents()
        }
    }
}
