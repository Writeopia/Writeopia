package io.writeopia.api.core.billing.appstore

import io.writeopia.api.core.billing.appstore.model.AppStoreEnvironment
import io.writeopia.api.core.billing.appstore.model.AppStoreSubscription
import io.writeopia.sdk.models.user.Tier
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.time.Instant

/**
 * Subscriptions bought on the App Store in the native iOS/macOS app. The app only says which
 * transaction it bought; what counts is what the App Store Server API answers for it, read again
 * on each report and each App Store Server Notification, so a purchase can be reported any number
 * of times, in any order.
 *
 * The app sets the Writeopia user id as the purchase's `appAccountToken`: such a purchase only
 * ever counts for that user. One bought without it (outside the app) counts for the first user who
 * reports it.
 *
 * Apple has no API to cancel a subscription: the user cancels it in the App Store, and the account
 * deletion only removes the rows.
 *
 * The database work blocks: run the calls on the IO dispatcher. No lock is held during a call to
 * Apple.
 */
object AppStoreBillingService {
    private val logger = LoggerFactory.getLogger(AppStoreBillingService::class.java)

    sealed interface ConfirmResult {
        /** The purchase is recorded; the user's account type after it. */
        data class Confirmed(val tier: Tier) : ConfirmResult

        /** The purchase was bought for, or claimed by, another Writeopia account. */
        data object OwnedElsewhere : ConfirmResult

        /** Not a purchase of a product the app sells, or a transaction Apple doesn't know. */
        data object InvalidPurchase : ConfirmResult

        /** No such user, or one whose account is being deleted. */
        data object UnknownUser : ConfirmResult
    }

    /**
     * A purchase [userId] made in the app, by any of its transaction ids: read from Apple and
     * recorded. Throws when Apple or the database fail; the app reports it again later.
     */
    suspend fun confirm(store: AppStoreContext, userId: String, transactionId: String): ConfirmResult {
        if (transactionId.isBlank()) return ConfirmResult.InvalidPurchase
        if (store.db.userEntityQueries.selectUserById(userId).executeAsOneOrNull() == null) return ConfirmResult.UnknownUser

        val observedAt = store.clock()
        val subscriptions = try {
            read(store, transactionId, environment = null)
        } catch (e: AppStoreTransactionNotFoundException) {
            logger.warn("User {} reported an App Store transaction Apple doesn't know", userId)
            return ConfirmResult.InvalidPurchase
        }
        if (subscriptions.isEmpty()) return ConfirmResult.InvalidPurchase

        // Apple answers every subscription of the customer, which can't tell which one the app
        // meant: each is recorded on its own, for the user it belongs to.
        var recorded = 0
        var ownedElsewhere = 0
        for (subscription in subscriptions) {
            val stored = store.db.appStoreSubscriptionQueries
                .selectByOriginalTransactionId(subscription.originalTransactionId).executeAsOneOrNull()
            val owner = subscription.appAccountToken ?: stored?.user_id
            if (owner != null && !owner.equals(userId, ignoreCase = true)) {
                ownedElsewhere++
                continue
            }

            when (record(store, userId, subscription, observedAt)) {
                Recorded.YES -> recorded++
                Recorded.OWNED_ELSEWHERE -> ownedElsewhere++
                Recorded.NO_USER -> return ConfirmResult.UnknownUser
            }
        }
        if (recorded == 0) {
            logger.warn("User {} reported an App Store purchase of another account", userId)
            return ConfirmResult.OwnedElsewhere
        }

        val tier = Tier.fromName(store.db.userEntityQueries.selectAccountTypeById(userId).executeAsOneOrNull())
        return ConfirmResult.Confirmed(tier)
    }

    /**
     * An App Store Server Notification about [transactionId] (subscribed, renewed, expired,
     * refunded…): the subscription is read again from Apple, in [environment] when the
     * notification says it. A purchase the app never reported (closed before it could) is linked to
     * the user of its `appAccountToken`. Throws when Apple or the database fail, so that Apple
     * sends the notification again.
     */
    suspend fun handleNotification(store: AppStoreContext, transactionId: String, environment: AppStoreEnvironment?) {
        val observedAt = store.clock()
        val subscriptions = try {
            read(store, transactionId, environment)
        } catch (e: AppStoreTransactionNotFoundException) {
            logger.warn("App Store notification for a transaction Apple doesn't know")
            return
        }
        if (subscriptions.isEmpty()) {
            logger.info("App Store notification for a product the app doesn't sell")
            return
        }

        for (subscription in subscriptions) {
            val stored = store.db.appStoreSubscriptionQueries
                .selectByOriginalTransactionId(subscription.originalTransactionId).executeAsOneOrNull()
            val userId = stored?.user_id ?: subscription.appAccountToken?.let { userWithId(store, it) }
            if (userId == null) {
                logger.info("App Store purchase {} for no Writeopia user (not reported yet)", subscription.originalTransactionId)
                continue
            }
            record(store, userId, subscription, observedAt)
        }
    }

    /**
     * Reads again the subscriptions whose paid period is over while their stored status still
     * grants premium: Apple's notification about them was lost or is late. Run every hour by Cloud
     * Scheduler. Answers how many were read and how many failed; a failure is retried at the next run.
     */
    suspend fun reconcileOverdue(store: AppStoreContext, limit: Long = RECONCILE_BATCH): Pair<Int, Int> {
        val now = store.clock()
        val overdue = store.db.appStoreSubscriptionQueries.selectOverdue(now, limit).executeAsList()
        var failed = 0

        overdue.forEach { row ->
            // Noted before the read, whatever comes of it: the next run starts with the others, so
            // rows that keep failing or stay overdue can't hold the batch for good.
            store.db.appStoreSubscriptionQueries.markReconciled(now, row.original_transaction_id)
            try {
                handleNotification(store, row.original_transaction_id, AppStoreEnvironment.fromApple(row.environment))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                logger.error("Could not read an overdue App Store subscription again", e)
            }
        }

        if (overdue.isNotEmpty()) logger.info("App Store reconciliation: {} read, {} failed", overdue.size, failed)
        return overdue.size to failed
    }

    /**
     * The user asked to delete their account: their App Store rows go. Apple can't cancel the
     * subscription for us; the app tells the user to cancel it in the App Store. Safe to run twice.
     */
    fun handleAccountDeletion(store: AppStoreContext, userId: String) {
        store.db.appStoreSubscriptionQueries.deleteByUserId(userId)
        logger.info("[AccountDeletion] App Store subscriptions of user {} removed", userId)
    }

    /** The subscriptions of the customer of [transactionId] that the app sells; empty when none. */
    private suspend fun read(
        store: AppStoreContext,
        transactionId: String,
        environment: AppStoreEnvironment?,
    ): List<AppStoreSubscription> = AppStoreApi.subscriptions(
        client = store.client,
        config = store.config,
        transactionId = transactionId,
        environment = environment,
        now = { Instant.ofEpochMilli(store.clock()) },
    ).filter { it.bundleId == store.config.bundleId && it.productId in store.config.productIds }

    private fun userWithId(store: AppStoreContext, id: String): String? {
        val queries = store.db.userEntityQueries
        return (queries.selectUserById(id).executeAsOneOrNull() ?: queries.selectUserById(id.lowercase()).executeAsOneOrNull())?.id
    }

    private enum class Recorded { YES, OWNED_ELSEWHERE, NO_USER }

    /**
     * [recordOnce], run again when PostgreSQL refuses it as a serialization failure: two users
     * reporting the same purchase without `appAccountToken` for the first time both find no row,
     * and the second one's insert then meets the first one's row outside its snapshot. Run again
     * with a new snapshot it sees that row, and answers [Recorded.OWNED_ELSEWHERE].
     */
    private fun record(
        store: AppStoreContext,
        userId: String,
        subscription: AppStoreSubscription,
        observedAt: Long,
    ): Recorded {
        var attempt = 1
        while (true) {
            try {
                return recordOnce(store, userId, subscription, observedAt)
            } catch (e: Exception) {
                if (attempt >= RECORD_ATTEMPTS || !e.isSerializationFailure()) throw e
                attempt++
            }
        }
    }

    private fun Throwable.isSerializationFailure(): Boolean =
        generateSequence(this) { it.cause }.any { (it as? java.sql.SQLException)?.sqlState == SERIALIZATION_FAILURE }

    /**
     * Stores the subscription's state (read from Apple at [observedAt]) and decides the account
     * type, with the account locked: the account deletion and this take turns.
     */
    private fun recordOnce(
        store: AppStoreContext,
        userId: String,
        subscription: AppStoreSubscription,
        observedAt: Long,
    ): Recorded = store.db.transactionWithResult {
        val status = store.tiers.lockAccount(userId)
        if (status == null || status == DELETION_PENDING) {
            logger.warn("App Store purchase for user {}, whose account is gone or being deleted: not recorded", userId)
            return@transactionWithResult Recorded.NO_USER
        }

        val queries = store.db.appStoreSubscriptionQueries
        val stored = queries.selectByOriginalTransactionId(subscription.originalTransactionId).executeAsOneOrNull()
        when {
            // Another user claimed it meanwhile (two first reports at once).
            stored != null && stored.user_id != userId -> return@transactionWithResult Recorded.OWNED_ELSEWHERE

            // Another read of the same subscription started after this one and was stored already.
            stored != null && stored.observed_at > observedAt ->
                logger.info("User {}: older read of an App Store subscription ignored", userId)

            else -> {
                queries.upsert(
                    original_transaction_id = subscription.originalTransactionId,
                    user_id = userId,
                    product_id = subscription.productId,
                    status = subscription.status,
                    expires_at = subscription.expiresAtMs,
                    auto_renew = subscription.autoRenew,
                    environment = subscription.environment.appleName,
                    updated_at = store.clock(),
                    observed_at = observedAt,
                )
                // Another user's first claim committed while this one waited on its row. At
                // REPEATABLE READ (production) the upsert fails and [record] runs it again; at
                // READ COMMITTED (debug mode) it updated their row: undo it.
                val owner = queries.selectByOriginalTransactionId(subscription.originalTransactionId).executeAsOneOrNull()?.user_id
                if (owner != userId) rollback(Recorded.OWNED_ELSEWHERE)
                logger.info("User {}: App Store subscription is {}", userId, subscription.status)
            }
        }

        store.tiers.sync(userId)
        Recorded.YES
    }

    /** user_entity.status while the account-deletion saga runs. */
    private const val DELETION_PENDING = "DELETION_PENDING"

    /** How often [record] runs a transaction refused as a serialization failure. */
    private const val RECORD_ATTEMPTS = 3

    /** PostgreSQL's SQLSTATE for "could not serialize access". */
    private const val SERIALIZATION_FAILURE = "40001"

    /** At most this many overdue subscriptions per reconciliation run. */
    private const val RECONCILE_BATCH = 200L
}
