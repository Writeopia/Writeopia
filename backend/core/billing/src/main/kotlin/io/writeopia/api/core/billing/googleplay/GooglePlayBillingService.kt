package io.writeopia.api.core.billing.googleplay

import io.writeopia.api.core.billing.googleplay.model.PlaySubscription
import io.writeopia.api.core.billing.googleplay.model.PlaySubscriptionState
import io.writeopia.sdk.models.user.Tier
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

/**
 * Subscriptions bought on Google Play in the Android app. The app only reports a purchase; what
 * counts is what Google answers for its token, read again on each report and each real-time
 * developer notification, so a purchase can be reported any number of times, in any order.
 *
 * The app sets the Writeopia user id as the purchase's obfuscated account id: a purchase only ever
 * counts for that user, whoever reports it.
 *
 * The database work blocks: run the calls on the IO dispatcher. No lock is held during a call to
 * Google.
 *
 * Each call takes the [GooglePlayContext] it works with: the database, the config, the HTTP
 * client and the clock.
 */
object GooglePlayBillingService {
    private val logger = LoggerFactory.getLogger(GooglePlayBillingService::class.java)

    sealed interface ConfirmResult {
        /** The purchase is recorded; the user's account type after it. */
        data class Confirmed(val tier: Tier) : ConfirmResult

        /** The purchase was bought for another Writeopia account. */
        data object OwnedElsewhere : ConfirmResult

        /** Not a purchase of a product the app sells, or a token Google doesn't know. */
        data object InvalidPurchase : ConfirmResult

        /** No such user, or one whose account is being deleted. */
        data object UnknownUser : ConfirmResult
    }

    /**
     * A purchase [userId] made in the app: checked with Google, acknowledged and recorded.
     * Throws when Google or the database fail; the app reports it again later.
     */
    suspend fun confirm(
        play: GooglePlayContext,
        userId: String,
        productId: String,
        purchaseToken: String,
    ): ConfirmResult {
        if (productId !in play.config.productIds || purchaseToken.isBlank()) return ConfirmResult.InvalidPurchase
        if (play.db.userEntityQueries.selectUserById(userId).executeAsOneOrNull() == null) return ConfirmResult.UnknownUser

        val observedAt = play.clock()
        val subscription = try {
            GooglePlayApi.subscription(play.client, play.config, purchaseToken)
        } catch (e: PlayPurchaseNotFoundException) {
            logger.warn("User {} reported a Play purchase Google doesn't know: {}", userId, e.message)
            return ConfirmResult.InvalidPurchase
        }

        if (productId !in subscription.productIds) return ConfirmResult.InvalidPurchase
        if (subscription.accountId != userId) {
            logger.warn("User {} reported a Play purchase made for {}", userId, subscription.accountId)
            return ConfirmResult.OwnedElsewhere
        }

        // Not recorded: the account is being deleted (bought on a paywall left open meanwhile).
        if (!record(play, userId, productId, purchaseToken, subscription, observedAt)) return ConfirmResult.UnknownUser

        val tier = Tier.fromName(play.db.userEntityQueries.selectAccountTypeById(userId).executeAsOneOrNull())
        return ConfirmResult.Confirmed(tier)
    }

    /**
     * A real-time developer notification about [purchaseToken] (bought, renewed, cancelled,
     * expired, refunded…): the subscription is read again from Google. A purchase the app never
     * reported (closed before it could) is linked to the user it was bought for. Throws when Google
     * or the database fail, so that Pub/Sub delivers the notification again.
     */
    suspend fun handleNotification(play: GooglePlayContext, purchaseToken: String) {
        val stored = play.db.googlePlaySubscriptionQueries.selectByToken(purchaseToken).executeAsOneOrNull()

        val observedAt = play.clock()
        val subscription = try {
            GooglePlayApi.subscription(play.client, play.config, purchaseToken)
        } catch (e: PlayPurchaseNotFoundException) {
            logger.warn("Play notification for a token Google doesn't know: {}", e.message)
            if (stored != null) {
                play.db.transaction {
                    play.tiers.lockAccount(stored.user_id)
                    play.db.googlePlaySubscriptionQueries.updateState(PlaySubscriptionState.EXPIRED, play.clock(), purchaseToken)
                    play.tiers.sync(stored.user_id)
                }
            }
            return
        }

        val productId = stored?.product_id ?: subscription.productIds.firstOrNull { it in play.config.productIds }
        if (productId == null) {
            logger.info("Play notification for products {}: not sold by the app", subscription.productIds)
            return
        }

        val userId = stored?.user_id ?: subscription.accountId
        val user = userId?.let { play.db.userEntityQueries.selectUserById(it).executeAsOneOrNull() }
        if (user == null) {
            logger.warn("Play purchase for account {}, which is no Writeopia user", subscription.accountId)
            return
        }

        record(play, user.id, productId, purchaseToken, subscription, observedAt)
    }

    /**
     * Reads again the subscriptions whose paid period is over while their stored state still grants
     * premium: Google's notification about them was lost or is late. Run every hour by Cloud
     * Scheduler, so an expired subscription never grants premium for long. Answers how many were
     * read and how many failed; a failure is retried at the next run.
     */
    suspend fun reconcileOverdue(play: GooglePlayContext, limit: Long = RECONCILE_BATCH): Pair<Int, Int> {
        val tokens = play.db.googlePlaySubscriptionQueries.selectOverdue(play.clock(), limit).executeAsList()
        var failed = 0

        tokens.forEach { token ->
            try {
                handleNotification(play, token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
                logger.error("Could not read an overdue Play subscription again", e)
            }
        }

        if (tokens.isNotEmpty()) logger.info("Play reconciliation: {} read, {} failed", tokens.size, failed)
        return tokens.size to failed
    }

    /**
     * The user asked to delete their account: their Play subscriptions stop renewing, so they are
     * never charged again, and their rows go. Safe to run twice. Throws when Google fails, so that
     * Pub/Sub delivers the event again and the saga keeps the user meanwhile.
     */
    suspend fun handleAccountDeletion(play: GooglePlayContext, userId: String) {
        play.db.googlePlaySubscriptionQueries.selectByUserId(userId).executeAsList().forEach { row ->
            val subscription = try {
                GooglePlayApi.subscription(play.client, play.config, row.purchase_token)
            } catch (e: PlayPurchaseNotFoundException) {
                null
            }

            if (subscription != null) stopRenewing(play, row.product_id, row.purchase_token, subscription)
            play.db.googlePlaySubscriptionQueries.deleteByToken(row.purchase_token)
        }
        logger.info("[AccountDeletion] Google Play subscriptions of user {} cancelled", userId)
    }

    /**
     * Acknowledges the purchase if it needs it, then stores its state (read from Google at
     * [observedAt]) and decides the account type, with the account locked: the account deletion
     * and this take turns. Answers false, and stops the renewals, when the account is being
     * deleted or gone: nothing is recorded then.
     */
    private suspend fun record(
        play: GooglePlayContext,
        userId: String,
        productId: String,
        purchaseToken: String,
        subscription: PlaySubscription,
        observedAt: Long,
    ): Boolean {
        // A cancelled subscription with time left was paid for, and is refunded too if never
        // acknowledged; a pending payment isn't acknowledged until it's paid.
        val paid = PlaySubscriptionState.grantsPremium(subscription.state, subscription.expiryTimeMs, play.clock())
        if (paid && !subscription.acknowledged) acknowledge(play, productId, purchaseToken)

        val recorded = play.db.transactionWithResult {
            val status = play.tiers.lockAccount(userId)
            if (status == null || status == DELETION_PENDING) return@transactionWithResult false

            val stored = play.db.googlePlaySubscriptionQueries.selectByToken(purchaseToken).executeAsOneOrNull()
            when {
                // A later purchase took its place: a late read of this one changes nothing.
                stored?.state == PlaySubscriptionState.REPLACED ->
                    logger.info("User {}: read of a replaced Play subscription ignored", userId)

                // Another read of the same token started after this one and was stored already.
                stored != null && stored.observed_at > observedAt ->
                    logger.info("User {}: older read of a Play subscription ignored", userId)

                else -> store(play, userId, productId, purchaseToken, subscription, observedAt)
            }

            play.tiers.sync(userId)
            true
        }

        if (!recorded) {
            logger.warn("Play purchase for user {}, whose account is being deleted: not renewing", userId)
            stopRenewing(play, productId, purchaseToken, subscription)
        }
        return recorded
    }

    private fun store(
        play: GooglePlayContext,
        userId: String,
        productId: String,
        purchaseToken: String,
        subscription: PlaySubscription,
        observedAt: Long,
    ) {
        play.db.googlePlaySubscriptionQueries.upsert(
            purchase_token = purchaseToken,
            user_id = userId,
            product_id = productId,
            state = subscription.state,
            expiry_time = subscription.expiryTimeMs,
            updated_at = play.clock(),
            observed_at = observedAt,
        )

        // A resubscription or a plan change: the purchase it replaced no longer counts.
        subscription.linkedPurchaseToken?.let { linked ->
            val replaced = play.db.googlePlaySubscriptionQueries.selectByToken(linked).executeAsOneOrNull()
            if (replaced?.user_id == userId) {
                play.db.googlePlaySubscriptionQueries.updateState(PlaySubscriptionState.REPLACED, play.clock(), linked)
            }
        }

        logger.info("User {}: Play subscription is {}", userId, subscription.state)
    }

    /**
     * The app and a notification may acknowledge the same purchase at once: when Google refuses,
     * the purchase is read again, and an acknowledged one is fine.
     */
    private suspend fun acknowledge(play: GooglePlayContext, productId: String, purchaseToken: String) {
        try {
            GooglePlayApi.acknowledge(play.client, play.config, productId, purchaseToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!GooglePlayApi.subscription(play.client, play.config, purchaseToken).acknowledged) throw e
        }
    }

    private suspend fun stopRenewing(
        play: GooglePlayContext,
        productId: String,
        purchaseToken: String,
        subscription: PlaySubscription,
    ) {
        if (subscription.state !in PlaySubscriptionState.RENEWING) return
        try {
            GooglePlayApi.cancel(play.client, play.config, productId, purchaseToken)
        } catch (e: PlayPurchaseNotFoundException) {
            logger.info("Play subscription already gone: {}", e.message)
        }
    }

    /** user_entity.status while the account-deletion saga runs. */
    private const val DELETION_PENDING = "DELETION_PENDING"

    /** At most this many overdue subscriptions per reconciliation run. */
    private const val RECONCILE_BATCH = 200L
}
