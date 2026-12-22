package io.writeopia.api.documents.documents.service

import io.writeopia.api.core.workspaces.repository.getUserRoleInWorkspace
import io.writeopia.api.core.workspaces.repository.getWorkspaceStatus
import io.writeopia.api.core.workspaces.repository.setWorkspaceStatusDeletionPending
import io.writeopia.api.core.workspaces.repository.setWorkspaceStatusDeletionPendingIfAdmin
import io.writeopia.api.documents.documents.repository.hardDeleteWorkspaceContents
import io.writeopia.api.embeddings.EmbeddingStore
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.sql.WriteopiaDbBackend

/**
 * Deletes a workspace and everything in it, for every member: the same teardown the account
 * deletion does for a workspace whose sole admin leaves, asked for by an admin from the
 * danger zone of the settings.
 */
object WorkspaceDeletionService {

    private const val DELETION_PENDING = "DELETION_PENDING"

    sealed interface Result {
        data object Deleted : Result

        /** The user may not delete the workspace, or it is gone. */
        data object Forbidden : Result
    }

    /**
     * Starting a deletion needs an admin, checked in the same statement that marks the
     * workspace DELETION_PENDING, so a demotion can't slip in between. A deletion already
     * started (left half way by a failure) may be finished by any member still there: an admin
     * already decided it, and the members are kept while it is pending, so someone can always
     * finish it.
     */
    suspend fun deleteWorkspace(
        userId: String,
        workspaceId: String,
        writeopiaDb: WriteopiaDbBackend,
        embeddingStore: EmbeddingStore?,
        webPresentationStorage: WebPresentationStorage?,
    ): Result {
        val started = writeopiaDb.setWorkspaceStatusDeletionPendingIfAdmin(workspaceId, userId)

        if (!started) {
            val pending = writeopiaDb.getWorkspaceStatus(workspaceId) == DELETION_PENDING
            val member = writeopiaDb.getUserRoleInWorkspace(workspaceId, userId) != null
            if (!pending || !member) return Result.Forbidden
        }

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
        // the workspace for the whole teardown, however long it takes. A no-op when the caller
        // already marked it.
        writeopiaDb.setWorkspaceStatusDeletionPending(workspaceId)

        // The published pages are public: they go first, outside the transaction (a bucket
        // can't roll back). A failure throws and leaves the rows, so asking again finishes it;
        // deleting pages already gone is a no-op. An edit that was admitted before the mark
        // and writes its page after this sweep takes it down itself (WebPresentationsService
        // checks the workspace after each write).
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
