@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.documents.documents.service

import io.writeopia.pubsub.AccountDeletionEventPayload
import io.writeopia.pubsub.AccountDeletionTopics
import io.writeopia.api.core.workspaces.repository.countAdminsInWorkspace
import io.writeopia.api.core.workspaces.repository.getUserRoleInWorkspace
import io.writeopia.api.core.workspaces.repository.getWorkspaceStatus
import io.writeopia.api.core.workspaces.service.WorkspaceService
import io.writeopia.api.documents.documents.repository.AccountDeletionWorkspaceAction
import io.writeopia.api.documents.documents.repository.AccountDeletionWorkspaceRow
import io.writeopia.api.documents.documents.repository.getAccountDeletionWorkspaceRows
import io.writeopia.api.documents.documents.repository.getIncompleteAccountDeletionWorkspaceRows
import io.writeopia.api.embeddings.EmbeddingStore
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.api.documents.documents.repository.insertAccountDeletionWorkspace
import io.writeopia.api.documents.documents.repository.markAccountDeletionWorkspaceCompleted
import io.writeopia.api.documents.documents.repository.removeUserFromWorkspaceContents
import io.writeopia.api.documents.documents.repository.sweepRemainingUserAccountData
import io.writeopia.connection.logger
import io.writeopia.pubsub.PubsubPublisher
import io.writeopia.sdk.models.workspace.Role
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Documents-side handler for the account-deletion saga's account-deletion-requested event.
 * See the plan/PR for the full design; in short: enumerate the user's workspaces once
 * (idempotently - a redelivered event resumes rather than re-enumerates), tear each one down
 * (or just remove the user's membership, per the sole-admin rule), then publish the
 * completion event. The caller (AccountDeletionEventsRouting) only acks the inbound Pub/Sub
 * message after this function returns successfully - any exception here must propagate so the
 * message stays unacked and Pub/Sub redelivers.
 *
 * [handleAccountDeletionRequested] takes its publish function as a parameter (defaulting to
 * PubsubPublisher::publish) rather than calling that object directly, so tests can substitute
 * a fake without touching real Pub/Sub.
 */
object AccountDeletionWorkspaceService {

    private const val DELETION_PENDING = "DELETION_PENDING"

    suspend fun handleAccountDeletionRequested(
        userId: String,
        writeopiaDb: WriteopiaDbBackend,
        debugMode: Boolean = false,
        publish: suspend (topicId: String, orderingKey: String, payload: String, debugMode: Boolean) -> Unit =
            PubsubPublisher::publish,
        /** Where the workspace's document and folder embeddings are, to go with the rest. */
        embeddingStore: EmbeddingStore? = null,
        /** Where the workspace's published presentation pages are, to take them down. */
        webPresentationStorage: WebPresentationStorage? = null,
    ) {
        logger.info("[AccountDeletion] documents workspace teardown started for user $userId")

        if (writeopiaDb.getAccountDeletionWorkspaceRows(userId).isEmpty()) {
            enumerateWorkspaces(userId, writeopiaDb)
        }

        writeopiaDb.getIncompleteAccountDeletionWorkspaceRows(userId).forEach { row ->
            processRow(row, writeopiaDb, embeddingStore, webPresentationStorage)
        }

        if (writeopiaDb.getIncompleteAccountDeletionWorkspaceRows(userId).isNotEmpty()) {
            // Shouldn't happen (processRow either completes a row or throws), but guard
            // against publishing a false completion signal if it somehow does.
            logger.error("[AccountDeletion] rows still incomplete for user $userId after processing")
            error("account_deletion_workspace rows still incomplete for user $userId")
        }

        writeopiaDb.sweepRemainingUserAccountData(userId)

        val payload = writeopiaJson.encodeToString(
            AccountDeletionEventPayload.serializer(),
            AccountDeletionEventPayload(userId = userId)
        )

        publish(AccountDeletionTopics.WORKSPACES_COMPLETED, userId, payload, debugMode)

        logger.info(
            "[AccountDeletion] outbox event ${AccountDeletionTopics.WORKSPACES_COMPLETED} " +
                "published for user $userId"
        )
    }

    private fun enumerateWorkspaces(userId: String, writeopiaDb: WriteopiaDbBackend) {
        val workspaces = WorkspaceService.getWorkspacesByUserId(userId, writeopiaDb)

        workspaces.forEach { workspace ->
            val role = writeopiaDb.getUserRoleInWorkspace(workspace.id, userId)
            val isSoleAdmin = role.equals(Role.ADMIN.value, ignoreCase = true) &&
                writeopiaDb.countAdminsInWorkspace(workspace.id) <= 1

            val action = if (isSoleAdmin) {
                AccountDeletionWorkspaceAction.DELETE_WORKSPACE
            } else {
                AccountDeletionWorkspaceAction.REMOVE_MEMBERSHIP
            }

            writeopiaDb.insertAccountDeletionWorkspace(userId, workspace.id, action)
        }
    }

    private suspend fun processRow(
        row: AccountDeletionWorkspaceRow,
        writeopiaDb: WriteopiaDbBackend,
        embeddingStore: EmbeddingStore?,
        webPresentationStorage: WebPresentationStorage?,
    ) {
        when (row.action) {
            AccountDeletionWorkspaceAction.DELETE_WORKSPACE -> {
                // A failure throws, so the event is redelivered and the teardown runs again
                // (completed stays false until the transaction that deletes the rows commits).
                WorkspaceDeletionService.tearDown(
                    row.workspaceId,
                    writeopiaDb,
                    embeddingStore,
                    webPresentationStorage,
                ) {
                    writeopiaDb.markAccountDeletionWorkspaceCompleted(
                        row.userId,
                        row.workspaceId,
                        Clock.System.now().toEpochMilliseconds(),
                    )
                }
            }

            AccountDeletionWorkspaceAction.REMOVE_MEMBERSHIP -> {
                // Leaving a workspace that is being deleted could take away the last member able
                // to finish that deletion, so the deletion is finished here instead. The status is
                // read with the workspace row locked, so a deletion can't start in between.
                val left = writeopiaDb.transactionWithResult {
                    writeopiaDb.workspaceEntityQueries.lockWorkspace(row.workspaceId).executeAsOneOrNull()
                    if (writeopiaDb.getWorkspaceStatus(row.workspaceId) == DELETION_PENDING) {
                        return@transactionWithResult false
                    }

                    writeopiaDb.removeUserFromWorkspaceContents(row.userId, row.workspaceId)
                    writeopiaDb.markAccountDeletionWorkspaceCompleted(
                        row.userId,
                        row.workspaceId,
                        Clock.System.now().toEpochMilliseconds(),
                    )
                    true
                }

                if (!left) {
                    WorkspaceDeletionService.tearDown(
                        row.workspaceId,
                        writeopiaDb,
                        embeddingStore,
                        webPresentationStorage,
                    ) {
                        writeopiaDb.markAccountDeletionWorkspaceCompleted(
                            row.userId,
                            row.workspaceId,
                            Clock.System.now().toEpochMilliseconds(),
                        )
                    }
                }
            }

            else -> logger.error("[AccountDeletion] unknown action '${row.action}' for workspace ${row.workspaceId}")
        }
    }
}
