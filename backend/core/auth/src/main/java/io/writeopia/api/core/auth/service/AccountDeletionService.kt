@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.auth.service

import io.writeopia.pubsub.AccountDeletionEventPayload
import io.writeopia.pubsub.ACCOUNT_DELETION_AGGREGATE_TYPE
import io.writeopia.api.core.auth.models.AccountDeletion
import io.writeopia.pubsub.AccountDeletionEventTypes
import io.writeopia.pubsub.AccountDeletionTopics
import io.writeopia.api.core.auth.repository.getAccountDeletionByUserId
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.insertAccountDeletion
import io.writeopia.api.core.auth.repository.deleteUserSignedUpEvents
import io.writeopia.api.core.auth.repository.insertOutboxEvent
import io.writeopia.api.core.auth.repository.setAccountDeletionBillingCompleted
import io.writeopia.api.core.auth.repository.setAccountDeletionMediaCompleted
import io.writeopia.api.core.auth.repository.setAccountDeletionWorkspacesCompleted
import io.writeopia.api.core.auth.repository.tryFinalizeAccountDeletion
import io.writeopia.connection.logger
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Orchestrates the auth side of the account-deletion saga: kicking it off, receiving the three
 * completion legs (documents, media, billing), guarded finalization (hard-deleting the user only
 * once all three legs are done), and weekly reconciliation. The billing leg means the user is
 * never deleted while Stripe may still charge them: billing completes it only once their Stripe
 * customer (and so the subscription) is gone. See the plan/PR description for the full
 * event-flow design; in short:
 *   - requestDeletion: user_entity.status -> DELETION_PENDING, plus an outbox_event insert,
 *     atomically (Debezium picks up the outbox row and publishes account-deletion-requested).
 *   - handleWorkspacesCompleted / handleMediaCompleted / handleBillingCompleted: record each
 *     leg, then try to finalize.
 *   - checkAndFinalize: hard-deletes user_entity and inserts the finalized outbox_event
 *     atomically, guarded so it only ever runs once even if both completion events race.
 *   - reconcileStuckDeletions: the weekly sweep, delegated to AccountDeletionReconciliationService
 *     (a separate, periodic/batch concern from the rest of this per-request saga flow).
 *
 * There is no generated "deletion id" anywhere here - a user has at most one deletion, ever
 * (account_deletion.user_id is the primary key), so userId is the correlation id throughout.
 */
object AccountDeletionService {

    /**
     * Starts the saga for [userId], or returns the already-in-flight/completed deletion if one
     * exists. Atomic and idempotent by construction, not by catching a race: the status flip,
     * the account_deletion insert, and the outbox_event insert all happen in one transaction,
     * and the account_deletion insert is itself an `ON CONFLICT (user_id) DO NOTHING` (see
     * AccountDeletionRepository.insertAccountDeletion) - so a racing duplicate call simply
     * inserts nothing (0 affected rows) and the transaction skips the outbox_event insert too,
     * rather than throwing. No exception-based retry, no window where a race could double-fire
     * the outbox event.
     */
    fun requestDeletion(
        userId: String,
        writeopiaDb: WriteopiaDbBackend,
    ): AccountDeletion? {
        val user = writeopiaDb.getUserById(userId) ?: return null
        val now = Clock.System.now().toEpochMilliseconds()
        val payload = writeopiaJson.encodeToString(
            AccountDeletionEventPayload.serializer(),
            AccountDeletionEventPayload(userId = userId)
        )

        writeopiaDb.transaction {
            writeopiaDb.userEntityQueries.setStatusPendingDeletion(userId)

            val isNewRequest = writeopiaDb.insertAccountDeletion(
                userId = userId,
                userEmail = user.email,
                userName = user.name,
                requestedAt = now,
            )

            if (isNewRequest) {
                writeopiaDb.insertOutboxEvent(
                    id = GenerateId.generate(),
                    aggregateType = ACCOUNT_DELETION_AGGREGATE_TYPE,
                    aggregateId = userId,
                    eventType = AccountDeletionEventTypes.REQUESTED,
                    topic = AccountDeletionTopics.REQUESTED,
                    payload = payload,
                    createdAt = now,
                )
                logger.info(
                    "[AccountDeletion] outbox event ${AccountDeletionEventTypes.REQUESTED} " +
                        "enqueued on topic ${AccountDeletionTopics.REQUESTED} for user $userId"
                )
            } else {
                logger.info(
                    "[AccountDeletion] requestDeletion no-op (already requested) for user $userId"
                )
            }
        }

        return writeopiaDb.getAccountDeletionByUserId(userId)
    }

    fun handleWorkspacesCompleted(
        userId: String,
        writeopiaDb: WriteopiaDbBackend
    ) {
        writeopiaDb.setAccountDeletionWorkspacesCompleted(
            userId,
            Clock.System.now().toEpochMilliseconds()
        )
        checkAndFinalize(userId, writeopiaDb)
    }

    fun handleMediaCompleted(
        userId: String,
        writeopiaDb: WriteopiaDbBackend,
    ) {
        writeopiaDb.setAccountDeletionMediaCompleted(
            userId,
            Clock.System.now().toEpochMilliseconds()
        )
        checkAndFinalize(userId, writeopiaDb)
    }

    fun handleBillingCompleted(
        userId: String,
        writeopiaDb: WriteopiaDbBackend,
    ) {
        writeopiaDb.setAccountDeletionBillingCompleted(
            userId,
            Clock.System.now().toEpochMilliseconds()
        )
        checkAndFinalize(userId, writeopiaDb)
    }

    /**
     * Guarded finalize: only actually deletes the user + inserts the finalized outbox event if
     * this call is the one that flips status to COMPLETED. The guard (tryFinalizeAccountDeletion)
     * and the delete+outbox-insert live in the SAME transaction - if they didn't, a crash right
     * after the guard commits but before the delete/outbox-insert would leave status=COMPLETED
     * forever with the user never actually deleted and no FINALIZED event ever queued (so the
     * completion email would never be sent), because a retry's guard UPDATE would then see
     * status already COMPLETED and no-op. Keeping them atomic means either both happen or
     * neither does, so a retry after a crash safely re-attempts the whole thing.
     * Safe to call redundantly - a losing caller (already finalized by someone else,
     * or not all three legs done yet) just no-ops.
     *
     * [afterGuardWon] runs right after the guard succeeds, still inside the transaction - only
     * ever passed by tests, to force a failure at exactly that point and prove the guard rolls
     * back along with everything else (see AccountDeletionServiceTest).
     */
    fun checkAndFinalize(
        userId: String,
        writeopiaDb: WriteopiaDbBackend,
        afterGuardWon: () -> Unit = {},
    ) {
        val now = Clock.System.now().toEpochMilliseconds()

        writeopiaDb.transaction {
            val won = writeopiaDb.tryFinalizeAccountDeletion(userId, now)

            if (won) {
                afterGuardWon()
                val deletion = writeopiaDb.getAccountDeletionByUserId(userId)

                if (deletion != null) {
                    // Cascades refresh_token_entity via its existing FK. Everything else
                    // (workspaces, documents, story steps, favorites, media, the Stripe
                    // customer and billing_customer) was already torn down by the
                    // documents/media/billing legs before their completion events fired.
                    writeopiaDb.userEntityQueries.deleteUser(deletion.userId)
                    // The sign-up event's copy of the email and name goes with the account.
                    writeopiaDb.deleteUserSignedUpEvents(deletion.userId)
                    writeopiaDb.insertOutboxEvent(
                        id = GenerateId.generate(),
                        aggregateType = ACCOUNT_DELETION_AGGREGATE_TYPE,
                        aggregateId = deletion.userId,
                        eventType = AccountDeletionEventTypes.FINALIZED,
                        topic = AccountDeletionTopics.FINALIZED,
                        payload = writeopiaJson.encodeToString(
                            AccountDeletionEventPayload.serializer(),
                            AccountDeletionEventPayload(userId = deletion.userId)
                        ),
                        createdAt = now,
                    )
                } else {
                    logger.error("[AccountDeletion] tryFinalize won for missing deletion, user $userId")
                }
            }
        }
    }

    /**
     * Weekly sweep for account-deletion sagas stuck past a grace period. Delegates to
     * AccountDeletionReconciliationService, which lives outside this object since it's a
     * periodic, batch concern (triggered by Cloud Scheduler) rather than part of the
     * per-request saga flow the rest of this object handles - kept reachable from here too so
     * callers (e.g. the routing layer) don't need to know about that split.
     */
    fun reconcileStuckDeletions(writeopiaDb: WriteopiaDbBackend): Int =
        AccountDeletionReconciliationService.reconcileStuckDeletions(writeopiaDb)
}
