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
        val subscription = try {
            read(store, transactionId, environment = null)
        } catch (e: AppStoreTransactionNotFoundException) {
            logger.warn("User {} reported an App Store transaction Apple doesn't know", userId)
            return ConfirmResult.InvalidPurchase
        } ?: return ConfirmResult.InvalidPurchase

        val stored = store.db.appStoreSubscriptionQueries
            .selectByOriginalTransactionId(subscription.originalTransactionId).executeAsOneOrNull()
        val owner = subscription.appAccountToken ?: stored?.user_id
        if (owner != null && !owner.equals(userId, ignoreCase = true)) {
            logger.warn("User {} reported an App Store purchase of another account", userId)
            return ConfirmResult.OwnedElsewhere
        }

        when (record(store, userId, subscription, observedAt)) {
            Recorded.YES -> Unit
            Recorded.OWNED_ELSEWHERE -> return ConfirmResult.OwnedElsewhere
            Recorded.NO_USER -> return ConfirmResult.UnknownUser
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
        val subscription = try {
            read(store, transactionId, environment)
        } catch (e: AppStoreTransactionNotFoundException) {
            logger.warn("App Store notification for a transaction Apple doesn't know")
            return
        }
        if (subscription == null) {
            logger.info("App Store notification for a product the app doesn't sell")
            return
        }

        val stored = store.db.appStoreSubscriptionQueries
            .selectByOriginalTransactionId(subscription.originalTransactionId).executeAsOneOrNull()
        val userId = stored?.user_id ?: subscription.appAccountToken?.let { userWithId(store, it) }
        if (userId == null) {
            logger.info("App Store purchase {} for no Writeopia user (not reported yet)", subscription.originalTransactionId)
            return
        }

        record(store, userId, subscription, observedAt)
    }

    /**
     * Reads again the subscriptions whose paid period is over while their stored status still
     * grants premium: Apple's notification about them was lost or is late. Run every hour by Cloud
     * Scheduler. Answers how many were read and how many failed; a failure is retried at the next run.
     */
    suspend fun reconcileOverdue(store: AppStoreContext, limit: Long = RECONCILE_BATCH): Pair<Int, Int> {
        val overdue = store.db.appStoreSubscriptionQueries.selectOverdue(store.clock(), limit).executeAsList()
        var failed = 0

        overdue.forEach { row ->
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

    /** The subscription of [transactionId] the app sells; null when it is of another product or app. */
    private suspend fun read(
        store: AppStoreContext,
        transactionId: String,
        environment: AppStoreEnvironment?,
    ): AppStoreSubscription? = AppStoreApi.subscriptions(
        client = store.client,
        config = store.config,
        transactionId = transactionId,
        environment = environment,
        now = { Instant.ofEpochMilli(store.clock()) },
    ).firstOrNull { it.bundleId == store.config.bundleId && it.productId in store.config.productIds }

    private fun userWithId(store: AppStoreContext, id: String): String? {
        val queries = store.db.userEntityQueries
        return (queries.selectUserById(id).executeAsOneOrNull() ?: queries.selectUserById(id.lowercase()).executeAsOneOrNull())?.id
    }

    private enum class Recorded { YES, OWNED_ELSEWHERE, NO_USER }

    /**
     * Stores the subscription's state (read from Apple at [observedAt]) and decides the account
     * type, with the account locked: the account deletion and this take turns.
     */
    private fun record(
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
                logger.info("User {}: App Store subscription is {}", userId, subscription.status)
            }
        }

        store.tiers.sync(userId)
        Recorded.YES
    }

    /** user_entity.status while the account-deletion saga runs. */
    private const val DELETION_PENDING = "DELETION_PENDING"

    /** At most this many overdue subscriptions per reconciliation run. */
    private const val RECONCILE_BATCH = 200L
}
