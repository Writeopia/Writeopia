package io.writeopia.api.core.billing

import io.writeopia.api.core.billing.appstore.model.AppStoreStatus
import io.writeopia.api.core.billing.googleplay.model.PlaySubscriptionState
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sql.WriteopiaDbBackend
import org.slf4j.LoggerFactory

/**
 * Decides `user_entity.account_type` from every way a user pays: the Stripe subscription
 * (`billing_customer`), the Google Play ones (`google_play_subscription`) and the App Store ones
 * (`app_store_subscription`). A user is premium while any of them is, so the end of one never
 * takes premium from a user who pays another way.
 *
 * Billing takes premium back only when it gave it (`premium_granted` on the source that grants
 * it): a user made premium by hand keeps it.
 */
class AccountTier(
    private val db: WriteopiaDbBackend,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val logger = LoggerFactory.getLogger(AccountTier::class.java)

    /**
     * Brings the user's account type in step with their subscriptions. Call it inside a
     * transaction, after writing the state of the subscription that changed, with the locks taken
     * in the order of [lockAccount]: it updates the rows of both sources, so a transaction that
     * took them in another order could wait on this one while it waits on that one.
     */
    fun sync(userId: String) {
        val user = db.userEntityQueries.lockBillingById(userId).executeAsOneOrNull() ?: return
        val tier = Tier.fromName(user.account_type)
        val now = clock()

        val customer = db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
        val plays = db.googlePlaySubscriptionQueries.selectByUserId(userId).executeAsList()
        val apps = db.appStoreSubscriptionQueries.selectByUserId(userId).executeAsList()

        val stripeGrants = customer?.status in BillingService.PREMIUM_STATUSES
        val playGrants = plays.any { PlaySubscriptionState.grantsPremium(it.state, it.expiry_time, now) }
        val appGrants = apps.any { AppStoreStatus.grantsPremium(it.status) }
        val grants = stripeGrants || playGrants || appGrants
        val billingGaveIt = customer?.premium_granted == true || plays.any { it.premium_granted } || apps.any { it.premium_granted }

        if (listOf(stripeGrants, playGrants, appGrants).count { it } > 1) {
            logger.warn("User {} pays more than one way (Stripe: {}, Google Play: {}, App Store: {})", userId, stripeGrants, playGrants, appGrants)
        }

        when {
            grants && (tier != Tier.PREMIUM || billingGaveIt) -> {
                if (tier != Tier.PREMIUM) {
                    db.userEntityQueries.updateAccountType(Tier.PREMIUM.tierName(), userId)
                    logger.info("User {} is PREMIUM (Stripe: {}, Google Play: {}, App Store: {})", userId, stripeGrants, playGrants, appGrants)
                }
                // The sources paying now are the ones that gave it: the end of the last one takes it back.
                markGranted(userId, stripe = stripeGrants, play = playGrants, app = appGrants, now = now)
            }

            !grants && billingGaveIt -> {
                db.userEntityQueries.updateAccountType(Tier.FREE.tierName(), userId)
                markGranted(userId, stripe = false, play = false, app = false, now = now)
                logger.info("User {} is FREE: no subscription is paying", userId)
            }
        }
    }

    /**
     * Locks what [sync] writes, in the one order every billing transaction uses: the Stripe
     * customer row (if any), then the user row. Stripe events lock the customer first too, then
     * reach the user row through [sync]. Answers the user's status, null when there is no user.
     * Never call it around a request to Stripe, Google or Apple.
     */
    fun lockAccount(userId: String): String? {
        db.billingCustomerQueries.lockByUserId(userId).executeAsOneOrNull()
        return db.userEntityQueries.lockBillingById(userId).executeAsOneOrNull()?.status
    }

    private fun markGranted(userId: String, stripe: Boolean, play: Boolean, app: Boolean, now: Long) {
        db.billingCustomerQueries.updatePremiumGranted(stripe, now, userId)
        db.googlePlaySubscriptionQueries.updatePremiumGranted(play, now, userId)
        db.appStoreSubscriptionQueries.updatePremiumGranted(app, now, userId)
    }
}
