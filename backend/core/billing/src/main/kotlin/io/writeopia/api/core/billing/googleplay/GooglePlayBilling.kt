package io.writeopia.api.core.billing.googleplay

import io.writeopia.api.core.billing.AccountTier
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sql.WriteopiaDbBackend
import org.slf4j.LoggerFactory

/**
 * Subscriptions bought on Google Play in the Android app. The app only reports a purchase; what
 * counts is what Google answers for its token, read again on each report and each real-time
 * developer notification, so a purchase can be reported any number of times, in any order.
 *
 * The app sets the Writeopia user id as the purchase's obfuscated account id: a purchase only ever
 * counts for that user, whoever reports it.
 *
 * The calls block (database and Google): run them off the request thread.
 */
class GooglePlayBilling(
    private val db: WriteopiaDbBackend,
    private val play: GooglePlayGateway,
    private val productIds: Set<String> = setOf(GooglePlayConfig.DEFAULT_PRODUCT_ID),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val logger = LoggerFactory.getLogger(GooglePlayBilling::class.java)
    private val tiers = AccountTier(db, clock)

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
    fun confirm(userId: String, productId: String, purchaseToken: String): ConfirmResult {
        if (productId !in productIds || purchaseToken.isBlank()) return ConfirmResult.InvalidPurchase
        val user = db.userEntityQueries.selectUserById(userId).executeAsOneOrNull()
            ?: return ConfirmResult.UnknownUser

        val subscription = try {
            play.subscription(purchaseToken)
        } catch (e: PlayPurchaseNotFoundException) {
            logger.warn("User {} reported a Play purchase Google doesn't know: {}", userId, e.message)
            return ConfirmResult.InvalidPurchase
        }

        if (productId !in subscription.productIds) return ConfirmResult.InvalidPurchase
        if (subscription.accountId != userId) {
            logger.warn("User {} reported a Play purchase made for {}", userId, subscription.accountId)
            return ConfirmResult.OwnedElsewhere
        }

        if (user.status == DELETION_PENDING) {
            // Bought on a paywall left open during the account deletion: it must not renew.
            stopRenewing(productId, purchaseToken, subscription)
            return ConfirmResult.UnknownUser
        }

        record(userId, productId, purchaseToken, subscription)

        val tier = Tier.fromName(db.userEntityQueries.selectAccountTypeById(userId).executeAsOneOrNull())
        return ConfirmResult.Confirmed(tier)
    }

    /**
     * A real-time developer notification about [purchaseToken] (bought, renewed, cancelled,
     * expired, refunded…): the subscription is read again from Google. A purchase the app never
     * reported (closed before it could) is linked to the user it was bought for. Throws when Google
     * or the database fail, so that Pub/Sub delivers the notification again.
     */
    fun handleNotification(purchaseToken: String) {
        val stored = db.googlePlaySubscriptionQueries.selectByToken(purchaseToken).executeAsOneOrNull()

        val subscription = try {
            play.subscription(purchaseToken)
        } catch (e: PlayPurchaseNotFoundException) {
            logger.warn("Play notification for a token Google doesn't know: {}", e.message)
            if (stored != null) {
                db.transaction {
                    db.googlePlaySubscriptionQueries.updateState(PlaySubscriptionState.EXPIRED, clock(), purchaseToken)
                    tiers.sync(stored.user_id)
                }
            }
            return
        }

        val productId = stored?.product_id ?: subscription.productIds.firstOrNull { it in productIds }
        if (productId == null) {
            logger.info("Play notification for products {}: not sold by the app", subscription.productIds)
            return
        }

        val userId = stored?.user_id ?: subscription.accountId
        val user = userId?.let { db.userEntityQueries.selectUserById(it).executeAsOneOrNull() }
        if (user == null) {
            logger.warn("Play purchase for account {}, which is no Writeopia user", subscription.accountId)
            return
        }

        if (user.status == DELETION_PENDING) {
            stopRenewing(productId, purchaseToken, subscription)
            return
        }

        record(user.id, productId, purchaseToken, subscription)
    }

    /**
     * The user asked to delete their account: their Play subscriptions stop renewing, so they are
     * never charged again, and their rows go. Safe to run twice. Throws when Google fails, so that
     * Pub/Sub delivers the event again and the saga keeps the user meanwhile.
     */
    fun handleAccountDeletion(userId: String) {
        db.googlePlaySubscriptionQueries.selectByUserId(userId).executeAsList().forEach { row ->
            val subscription = try {
                play.subscription(row.purchase_token)
            } catch (e: PlayPurchaseNotFoundException) {
                null
            }

            if (subscription != null) stopRenewing(row.product_id, row.purchase_token, subscription)
            db.googlePlaySubscriptionQueries.deleteByToken(row.purchase_token)
        }
        logger.info("[AccountDeletion] Google Play subscriptions of user {} cancelled", userId)
    }

    /** Acknowledges the purchase if it needs it, then stores its state and decides the account type. */
    private fun record(userId: String, productId: String, purchaseToken: String, subscription: PlaySubscription) {
        val paid = subscription.state == PlaySubscriptionState.ACTIVE ||
            subscription.state == PlaySubscriptionState.IN_GRACE_PERIOD

        if (paid && !subscription.acknowledged) acknowledge(productId, purchaseToken)

        db.transaction {
            db.googlePlaySubscriptionQueries.upsert(
                purchase_token = purchaseToken,
                user_id = userId,
                product_id = productId,
                state = subscription.state,
                expiry_time = subscription.expiryTimeMs,
                updated_at = clock(),
            )

            // A resubscription or a plan change: the purchase it replaced no longer counts.
            subscription.linkedPurchaseToken?.let { linked ->
                val replaced = db.googlePlaySubscriptionQueries.selectByToken(linked).executeAsOneOrNull()
                if (replaced?.user_id == userId) {
                    db.googlePlaySubscriptionQueries.updateState(PlaySubscriptionState.REPLACED, clock(), linked)
                }
            }

            tiers.sync(userId)
        }

        logger.info("User {}: Play subscription is {}", userId, subscription.state)
    }

    /**
     * The app and a notification may acknowledge the same purchase at once: when Google refuses,
     * the purchase is read again, and an acknowledged one is fine.
     */
    private fun acknowledge(productId: String, purchaseToken: String) {
        try {
            play.acknowledge(productId, purchaseToken)
        } catch (e: Exception) {
            if (!play.subscription(purchaseToken).acknowledged) throw e
        }
    }

    private fun stopRenewing(productId: String, purchaseToken: String, subscription: PlaySubscription) {
        if (subscription.state !in PlaySubscriptionState.RENEWING) return
        try {
            play.cancel(productId, purchaseToken)
        } catch (e: PlayPurchaseNotFoundException) {
            logger.info("Play subscription already gone: {}", e.message)
        }
    }

    private companion object {
        /** user_entity.status while the account-deletion saga runs. */
        const val DELETION_PENDING = "DELETION_PENDING"
    }
}
