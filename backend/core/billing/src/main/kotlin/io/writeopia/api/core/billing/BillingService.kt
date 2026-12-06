package io.writeopia.api.core.billing

import io.writeopia.api.core.billing.stripe.StripeEvent
import io.writeopia.api.core.billing.stripe.StripeGateway
import io.writeopia.api.core.billing.stripe.StripePrice
import io.writeopia.api.core.billing.stripe.StripeSubscription
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sql.Billing_customer
import io.writeopia.sql.WriteopiaDbBackend
import org.slf4j.LoggerFactory

/**
 * Subscriptions paid with Stripe. Starts Checkout and the Customer Portal for a user, and keeps
 * `user_entity.account_type` in step with the subscription from the Stripe webhook: the webhook
 * is the only thing that makes a user PREMIUM, the redirect back from Checkout proves nothing.
 *
 * The calls block (database and Stripe): run them off the request thread.
 */
class BillingService(
    private val db: WriteopiaDbBackend,
    private val stripe: StripeGateway,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pricesTtlMs: Long = PRICES_TTL_MS,
) {
    private val logger = LoggerFactory.getLogger(BillingService::class.java)

    /** The price as last read from Stripe, and when. */
    @Volatile
    private var cachedPrice: Pair<Long, StripePrice>? = null

    sealed interface CheckoutResult {
        data class Redirect(val url: String) : CheckoutResult

        /** Already premium: nothing to buy, the portal manages a subscription. */
        data object AlreadyPremium : CheckoutResult

        /** No such user, or one whose account is being deleted. */
        data object UnknownUser : CheckoutResult

        /** The price has no amount in that currency. */
        data object UnsupportedCurrency : CheckoutResult

        /** The user already paid Stripe in [currency], and Stripe keeps a customer in one currency. */
        data class CurrencyLocked(val currency: String) : CheckoutResult
    }

    /**
     * The subscription price in each currency, read from Stripe: the prices are kept only there.
     * Kept for a few minutes; when Stripe can't be reached, the last price read is answered.
     */
    fun prices(): StripePrice {
        val now = clock()
        val cached = cachedPrice
        if (cached != null && now - cached.first < pricesTtlMs) return cached.second

        return try {
            stripe.retrievePrice().also { cachedPrice = now to it }
        } catch (e: Exception) {
            if (cached == null) throw e
            logger.warn("Could not read the price from Stripe, answering the one read before", e)
            cached.second
        }
    }

    /**
     * A Checkout page where the user subscribes, paying in [currency] (ISO 4217); null: the default
     * currency of the price.
     */
    fun checkout(userId: String, currency: String? = null): CheckoutResult {
        val user = db.userEntityQueries.selectUserById(userId).executeAsOneOrNull()
            ?: return CheckoutResult.UnknownUser
        // Being deleted: billing may already have cancelled; a new subscription would outlive them.
        if (user.status == DELETION_PENDING) return CheckoutResult.UnknownUser

        if (Tier.fromName(user.account_type) == Tier.PREMIUM) return CheckoutResult.AlreadyPremium

        val price = prices()
        val chosen = currency?.trim()?.uppercase() ?: price.defaultCurrency
        if (chosen !in price.amounts) return CheckoutResult.UnsupportedCurrency

        // A user who paid before (and cancelled) stays in the currency they paid in.
        val existing = db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
        if (existing != null) {
            val locked = stripe.customerCurrency(existing.stripe_customer_id)
            if (locked != null && locked != chosen) return CheckoutResult.CurrencyLocked(locked)
        }

        val customerId = existing?.stripe_customer_id ?: customerIdOf(userId, user.email)
        return CheckoutResult.Redirect(stripe.createCheckoutSession(customerId, userId, chosen))
    }

    /** A Customer Portal page for the user; null when they never went to Checkout. */
    fun portal(userId: String): String? =
        db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
            ?.let { customer -> stripe.createPortalSession(customer.stripe_customer_id) }

    /**
     * The user asked to delete their account: their Stripe customer is deleted, which cancels
     * the subscription at once, so they are never charged again. Called from the
     * account-deletion saga (`account-deletion-requested`); safe to run twice. Throws when Stripe
     * fails, so that Pub/Sub delivers the event again and the saga keeps the user meanwhile.
     */
    fun handleAccountDeletion(userId: String) {
        val customer = db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
        if (customer == null) {
            logger.info("[AccountDeletion] user {} never went to Stripe: nothing to cancel", userId)
            return
        }

        stripe.deleteCustomer(customer.stripe_customer_id)
        db.billingCustomerQueries.deleteByUserId(userId)
        logger.info(
            "[AccountDeletion] Stripe customer {} of user {} deleted, subscription cancelled",
            customer.stripe_customer_id,
            userId,
        )
    }

    /**
     * Applies a webhook event. Handling an event twice does no harm: the subscription is read
     * again from Stripe each time. An event already handled is skipped to spare the Stripe call.
     * Throws when Stripe or the database fail, so that the route answers 5xx and Stripe retries.
     */
    fun handle(event: StripeEvent) {
        if (db.billingEventQueries.isProcessed(event.id).executeAsOne()) {
            logger.info("Stripe event {} already handled", event.id)
            return
        }

        if (event.type in SUBSCRIPTION_EVENTS) {
            syncSubscription(event)
        } else {
            logger.info("Stripe event {} of type {} ignored", event.id, event.type)
        }

        db.billingEventQueries.insertEvent(event.id, event.type, clock())
    }

    private fun syncSubscription(event: StripeEvent) {
        val subscriptionId = event.subscriptionId
        if (subscriptionId == null) {
            // A checkout that is not a subscription, or not completed yet.
            logger.info("Stripe event {} has no subscription", event.id)
            return
        }

        val subscription = stripe.retrieveSubscription(subscriptionId)
        val customer = customerOf(subscription.customerId, event.clientReferenceId)
        if (customer == null) {
            logger.warn(
                "Stripe event {}: customer {} is no Writeopia user",
                event.id,
                subscription.customerId,
            )
            return
        }

        if (subscription.status in PREMIUM_STATUSES && isBeingDeleted(customer.user_id)) {
            // Paid on a Checkout page opened before the account deletion: cancel at once.
            logger.warn(
                "[AccountDeletion] subscription {} of user {} started during the deletion: cancelling",
                subscription.id,
                customer.user_id,
            )
            handleAccountDeletion(customer.user_id)
            return
        }

        apply(customer, subscription)
    }

    private fun isBeingDeleted(userId: String): Boolean =
        db.userEntityQueries.selectUserById(userId).executeAsOneOrNull()?.status == DELETION_PENDING

    /**
     * The customer row of a Stripe customer. A customer is linked to a user when Checkout starts;
     * the user id that Checkout carries back links it otherwise.
     */
    private fun customerOf(stripeCustomerId: String, userId: String?): Billing_customer? {
        db.billingCustomerQueries.selectByCustomerId(stripeCustomerId).executeAsOneOrNull()?.let { return it }
        if (userId == null) return null
        if (db.userEntityQueries.selectUserById(userId).executeAsOneOrNull() == null) return null

        db.billingCustomerQueries.insertCustomer(userId, stripeCustomerId, clock())
        return db.billingCustomerQueries.selectByCustomerId(stripeCustomerId).executeAsOneOrNull()
    }

    private fun apply(customer: Billing_customer, subscription: StripeSubscription) {
        val grants = subscription.status in PREMIUM_STATUSES
        val userId = customer.user_id

        // A user who subscribed twice: the end of the old subscription must not end the new one.
        val current = customer.stripe_subscription_id
        if (!grants && current != null && current != subscription.id && customer.status in PREMIUM_STATUSES) {
            logger.info(
                "Subscription {} of user {} is {}, but {} is still {}: kept",
                subscription.id,
                userId,
                subscription.status,
                current,
                customer.status,
            )
            return
        }

        db.transaction {
            val now = clock()
            db.billingCustomerQueries.updateSubscription(
                subscription.id,
                subscription.status,
                subscription.currentPeriodEnd,
                now,
                userId,
            )

            val tier = Tier.fromName(db.userEntityQueries.selectAccountTypeById(userId).executeAsOneOrNull())

            when {
                grants && tier != Tier.PREMIUM -> {
                    db.userEntityQueries.updateAccountType(Tier.PREMIUM.tierName(), userId)
                    db.billingCustomerQueries.updatePremiumGranted(true, now, userId)
                    logger.info("User {} is PREMIUM: subscription {} is {}", userId, subscription.id, subscription.status)
                }

                // Only a premium that billing gave is taken back: one given by hand stays.
                !grants && customer.premium_granted -> {
                    db.userEntityQueries.updateAccountType(Tier.FREE.tierName(), userId)
                    db.billingCustomerQueries.updatePremiumGranted(false, now, userId)
                    logger.info("User {} is FREE: subscription {} is {}", userId, subscription.id, subscription.status)
                }
            }
        }
    }

    private fun customerIdOf(userId: String, email: String): String {
        db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
            ?.let { return it.stripe_customer_id }

        val created = stripe.createCustomer(userId, email)
        db.billingCustomerQueries.insertCustomer(userId, created, clock())

        // Another request may have linked a customer first: that one is kept.
        return db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id
    }

    companion object {
        /** user_entity.status while the account-deletion saga runs. */
        private const val DELETION_PENDING = "DELETION_PENDING"

        /** How long the price read from Stripe is kept: a change in Stripe shows within this. */
        const val PRICES_TTL_MS = 5 * 60_000L

        /** The events that can change a subscription; the Stripe webhook should send only these. */
        val SUBSCRIPTION_EVENTS = setOf(
            "checkout.session.completed",
            "customer.subscription.created",
            "customer.subscription.updated",
            "customer.subscription.deleted",
        )

        /**
         * The statuses that keep a user premium. `past_due` too: Stripe retries the payment for a
         * while, then cancels the subscription (or marks it `unpaid`) if it keeps failing.
         */
        val PREMIUM_STATUSES = setOf("active", "trialing", "past_due")
    }
}
