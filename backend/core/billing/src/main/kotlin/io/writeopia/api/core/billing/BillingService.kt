package io.writeopia.api.core.billing

import io.writeopia.api.core.billing.appstore.model.AppStoreStatus
import io.writeopia.api.core.billing.googleplay.model.PlaySubscriptionState
import io.writeopia.api.core.billing.stripe.CHECKOUT_PAGE_VERSION
import io.writeopia.api.core.billing.stripe.StripeEvent
import io.writeopia.api.core.billing.stripe.StripeGateway
import io.writeopia.api.core.billing.stripe.StripeInvoice
import io.writeopia.api.core.billing.stripe.StripePrice
import io.writeopia.api.core.billing.stripe.StripeSubscription
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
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
    private val tiers = AccountTier(db, clock)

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
     * currency of the price. The browser goes back to [returnTo] after the page.
     *
     * A user never gets two pages that could both be paid, nor a second subscription: the open page
     * is reused, and a user with a subscription is answered [CheckoutResult.AlreadyPremium] (or the
     * Customer Portal, while their payment is pending). All of it runs with the customer row locked,
     * so two clicks, or a click during the account deletion, take turns.
     */
    fun checkout(
        userId: String,
        currency: String? = null,
        returnTo: CheckoutReturn = CheckoutReturn.WEB,
    ): CheckoutResult {
        val user = db.userEntityQueries.selectUserById(userId).executeAsOneOrNull()
            ?: return CheckoutResult.UnknownUser
        // Being deleted: billing may already have cancelled; a new subscription would outlive them.
        if (user.status == DELETION_PENDING) return CheckoutResult.UnknownUser
        if (Tier.fromName(user.account_type) == Tier.PREMIUM) return CheckoutResult.AlreadyPremium

        val price = prices()
        val chosen = currency?.trim()?.uppercase() ?: price.defaultCurrency
        if (chosen !in price.amounts) return CheckoutResult.UnsupportedCurrency

        val customerId = customerIdOf(userId, user.email) ?: return CheckoutResult.UnknownUser

        return db.transactionWithResult {
            val customer = db.billingCustomerQueries.lockByUserId(userId).executeAsOneOrNull()

            if (isBeingDeleted(userId)) {
                // The account deletion ran before this customer existed, so it could not remove it.
                logger.warn("[AccountDeletion] customer {} made during the deletion of {}: deleted", customerId, userId)
                stripe.deleteCustomer(customerId)
                db.billingCustomerQueries.deleteByUserId(userId)
                return@transactionWithResult CheckoutResult.UnknownUser
            }

            if (customer == null) CheckoutResult.UnknownUser else checkoutLocked(customer, chosen, returnTo)
        }
    }

    /** [checkout], with [customer] locked. */
    private fun checkoutLocked(customer: Billing_customer, currency: String, returnTo: CheckoutReturn): CheckoutResult {
        val customerId = customer.stripe_customer_id
        val subscriptions = stripe.listSubscriptions(customerId)

        // Paid already, the webhook may not have arrived yet.
        if (subscriptions.any { it.status in PREMIUM_STATUSES }) return CheckoutResult.AlreadyPremium
        // A payment pending or failed: settled in the portal, not with a second subscription.
        if (subscriptions.any { it.status in UNSETTLED_STATUSES }) {
            return CheckoutResult.Redirect(stripe.createPortalSession(customerId))
        }

        // A user who paid before (and cancelled) stays in the currency they paid in.
        val locked = stripe.customerCurrency(customerId)
        if (locked != null && locked != currency) return CheckoutResult.CurrencyLocked(locked)

        val previous = customer.checkout_session_id?.let { stripe.retrieveCheckoutSession(it) }
        if (previous?.status == "open") {
            val url = previous.url
            val current = previous.currency == currency &&
                previous.version == CHECKOUT_PAGE_VERSION &&
                previous.returnTo == returnTo
            if (current && url != null) return CheckoutResult.Redirect(url)
            // Another currency, another place to go back to (the web, an app), or a page made with
            // older settings: it must not stay payable.
            stripe.expireCheckoutSession(previous.id)
        }

        val session = stripe.createCheckoutSession(customerId, customer.user_id, currency, returnTo)
        db.billingCustomerQueries.updateCheckoutSession(session.id, clock(), customer.user_id)
        return CheckoutResult.Redirect(checkNotNull(session.url) { "Stripe made a Checkout page without url" })
    }

    /**
     * Who pays the user's subscription and whether it renews: Stripe first (a user who pays both
     * ways can cancel the Stripe one here), then Google Play, else none (free, or premium given by
     * hand). Reads the Stripe subscriptions from Stripe: the database doesn't keep whether one
     * renews. The App Store is asked last, like Google Play.
     */
    fun subscription(userId: String): SubscriptionState {
        val customer = db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
        val stripeState = customer?.let { stripe.listSubscriptions(it.stripe_customer_id).stripeState() }
        if (stripeState?.renews == true) return stripeState

        val now = clock()
        val play = db.googlePlaySubscriptionQueries.selectByUserId(userId).executeAsList()
            .filter { PlaySubscriptionState.grantsPremium(it.state, it.expiry_time, now) }
            .maxByOrNull { it.expiry_time ?: 0 }
            ?.let {
                SubscriptionState(
                    source = SubscriptionState.GOOGLE_PLAY,
                    renews = it.state != PlaySubscriptionState.CANCELED,
                    periodEndMs = it.expiry_time,
                )
            }

        // A renewing one first: one that ends later but won't renew must not hide it.
        val apps = db.appStoreSubscriptionQueries.selectByUserId(userId).executeAsList()
            .filter { AppStoreStatus.grantsPremium(it.status) }
        val app = apps.filter { it.auto_renew }.ifEmpty { apps }
            .maxByOrNull { it.expires_at ?: 0 }
            ?.let {
                SubscriptionState(
                    source = SubscriptionState.APP_STORE,
                    renews = it.auto_renew,
                    periodEndMs = it.expires_at,
                )
            }

        // The one still charging the user is the one to show: a cancelled Stripe subscription must
        // not hide a Google Play or App Store one that renews.
        return play?.takeIf { it.renews }
            ?: app?.takeIf { it.renews }
            ?: stripeState
            ?: play
            ?: app
            ?: SubscriptionState.NONE
    }

    /** What the user paid with Stripe, newest first; empty when they never went to Checkout. */
    fun payments(userId: String): List<StripeInvoice> {
        val customer = db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull() ?: return emptyList()
        return stripe.listPaidInvoices(customer.stripe_customer_id)
            // Nothing was charged: a free trial, or a promotion code for the whole price.
            .filter { it.amountPaid > 0 }
            .sortedByDescending { it.paidAt }
    }

    /**
     * Stops the renewal of every Stripe subscription that pays for the user: they stay premium
     * until the end of the period paid for, then the webhook (`customer.subscription.deleted`)
     * makes them free. Asking twice changes nothing. Null when no Stripe subscription pays (a
     * Google Play one is cancelled in Google Play). Runs with the customer row locked, like
     * checkout and the account deletion.
     */
    fun cancelSubscription(userId: String): SubscriptionState? = db.transactionWithResult {
        val customer = db.billingCustomerQueries.lockByUserId(userId).executeAsOneOrNull()
            ?: return@transactionWithResult null
        val paying = stripe.listSubscriptions(customer.stripe_customer_id)
            .filter { it.status in PREMIUM_STATUSES }
        if (paying.isEmpty()) return@transactionWithResult null

        // Only the ones that would be charged again: a cancellation already at the period end stays.
        val after = paying.map { subscription ->
            if (!subscription.renews) {
                subscription
            } else {
                stripe.cancelAtPeriodEnd(subscription.id).also {
                    logger.info("User {}: Stripe subscription {} will not renew", userId, subscription.id)
                }
            }
        }
        after.stripeState()
    }

    /**
     * The state of all the paying subscriptions together (a user may have two, see [apply]): it
     * renews while any of them does, so the apps keep offering to cancel; the end shown is that of
     * a renewing one, else the last day any of them pays for. Null when none pays.
     */
    private fun List<StripeSubscription>.stripeState(): SubscriptionState? {
        val paying = filter { it.status in PREMIUM_STATUSES }
        if (paying.isEmpty()) return null

        val renewing = paying.filter { it.renews }
        val end = if (renewing.isNotEmpty()) {
            renewing.mapNotNull { it.currentPeriodEnd }.minOrNull()
        } else {
            paying.mapNotNull { it.cancelAt ?: it.currentPeriodEnd }.maxOrNull()
        }
        return SubscriptionState(
            source = SubscriptionState.STRIPE,
            renews = renewing.isNotEmpty(),
            periodEndMs = end?.times(1000),
        )
    }

    /**
     * @property source [STRIPE], [GOOGLE_PLAY], [APP_STORE], or null when no subscription pays.
     * @property renews Whether it renews at [periodEndMs]; false once cancelled.
     * @property periodEndMs When the period paid for ends (or the subscription, once cancelled).
     */
    data class SubscriptionState(val source: String?, val renews: Boolean, val periodEndMs: Long?) {
        companion object {
            const val STRIPE = BillingSubscriptionResponse.STRIPE
            const val GOOGLE_PLAY = BillingSubscriptionResponse.GOOGLE_PLAY
            const val APP_STORE = BillingSubscriptionResponse.APP_STORE
            val NONE = SubscriptionState(source = null, renews = false, periodEndMs = null)
        }
    }

    /** A Customer Portal page for the user; null when they never went to Checkout. */
    fun portal(userId: String, returnTo: CheckoutReturn = CheckoutReturn.WEB): String? =
        db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
            ?.let { customer -> stripe.createPortalSession(customer.stripe_customer_id, returnTo) }

    /**
     * The user asked to delete their account: their Stripe customer is deleted, which cancels
     * the subscription at once, so they are never charged again. Called from the
     * account-deletion saga (`account-deletion-requested`); safe to run twice. Throws when Stripe
     * fails, so that Pub/Sub delivers the event again and the saga keeps the user meanwhile.
     */
    fun handleAccountDeletion(userId: String) {
        db.transaction {
            val customer = db.billingCustomerQueries.lockByUserId(userId).executeAsOneOrNull()
            if (customer == null) {
                logger.info("[AccountDeletion] user {} never went to Stripe: nothing to cancel", userId)
                return@transaction
            }

            stripe.deleteCustomer(customer.stripe_customer_id)
            db.billingCustomerQueries.deleteByUserId(userId)
            logger.info(
                "[AccountDeletion] Stripe customer {} of user {} deleted, subscription cancelled",
                customer.stripe_customer_id,
                userId,
            )
        }
    }

    /**
     * Applies a webhook event. Handling an event twice does no harm: the subscriptions are read
     * again from Stripe each time. An event already handled is skipped to spare the Stripe calls.
     * Throws when Stripe or the database fail, so that the route answers 5xx and Stripe retries.
     */
    fun handle(event: StripeEvent) {
        if (db.billingEventQueries.isProcessed(event.id).executeAsOne()) {
            logger.info("Stripe event {} already handled", event.id)
            return
        }

        if (event.type in SUBSCRIPTION_EVENTS) {
            syncSubscriptions(event)
        } else {
            logger.info("Stripe event {} of type {} ignored", event.id, event.type)
        }

        db.billingEventQueries.insertEvent(event.id, event.type, clock())
    }

    /**
     * Brings the user's tier in step with all the subscriptions of the customer of [event]. They are
     * read from Stripe with the customer row locked: two events handled at once take turns, and the
     * later one reads the later state, whatever order Stripe sent them in.
     */
    private fun syncSubscriptions(event: StripeEvent) {
        val subscriptionId = event.subscriptionId
        if (subscriptionId == null) {
            // A checkout that is not a subscription, or not completed yet.
            logger.info("Stripe event {} has no subscription", event.id)
            return
        }

        val customerId = event.customerId ?: stripe.retrieveSubscription(subscriptionId).customerId
        if (customerOf(customerId, event.clientReferenceId) == null) {
            logger.warn("Stripe event {}: customer {} is no Writeopia user", event.id, customerId)
            return
        }

        db.transaction {
            val customer = db.billingCustomerQueries.lockByCustomerId(customerId).executeAsOneOrNull()
                ?: return@transaction
            val subscriptions = stripe.listSubscriptions(customerId)

            if (subscriptions.any { it.status in PREMIUM_STATUSES } && isBeingDeleted(customer.user_id)) {
                // Paid on a Checkout page opened before the account deletion: cancel at once.
                logger.warn(
                    "[AccountDeletion] subscription of user {} started during the deletion: cancelling",
                    customer.user_id,
                )
                stripe.deleteCustomer(customerId)
                db.billingCustomerQueries.deleteByUserId(customer.user_id)
                return@transaction
            }

            apply(customer, subscriptions)
        }
    }

    private fun isBeingDeleted(userId: String): Boolean {
        val user = db.userEntityQueries.selectUserById(userId).executeAsOneOrNull()
        return user == null || user.status == DELETION_PENDING
    }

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

    /**
     * The user is premium while any of their subscriptions is: a user who subscribed twice keeps it
     * when one of the two ends, and one who also pays on Google Play keeps it ([AccountTier]). The
     * row shows the newest premium subscription, or else the newest.
     */
    private fun apply(customer: Billing_customer, subscriptions: List<StripeSubscription>) {
        val userId = customer.user_id
        val premium = subscriptions.filter { it.status in PREMIUM_STATUSES }
        if (premium.size > 1) {
            logger.error(
                "User {} has {} paying subscriptions: {}",
                userId,
                premium.size,
                premium.joinToString { it.id },
            )
        }

        val shown = premium.maxByOrNull { it.created } ?: subscriptions.maxByOrNull { it.created }

        db.billingCustomerQueries.updateSubscription(
            shown?.id,
            shown?.status,
            shown?.currentPeriodEnd,
            clock(),
            userId,
        )
        logger.info("User {}: Stripe subscription {} is {}", userId, shown?.id, shown?.status)

        tiers.sync(userId)
    }

    /**
     * The Stripe customer of the user, created and linked on their first checkout; null when the
     * user is gone (the account deletion finished meanwhile), in which case the customer made for
     * them is deleted again.
     */
    private fun customerIdOf(userId: String, email: String): String? {
        db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()
            ?.let { return it.stripe_customer_id }

        val created = stripe.createCustomer(userId, email)
        try {
            db.billingCustomerQueries.insertCustomer(userId, created, clock())
        } catch (e: Exception) {
            if (db.userEntityQueries.selectUserById(userId).executeAsOneOrNull() != null) throw e
            logger.warn("[AccountDeletion] user {} deleted during checkout: customer {} deleted", userId, created)
            stripe.deleteCustomer(created)
            return null
        }

        // Another request may have linked a customer first: that one is kept.
        return db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull()?.stripe_customer_id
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

        /** Statuses where a payment is pending or failed: no new subscription while one is there. */
        val UNSETTLED_STATUSES = setOf("incomplete", "unpaid", "paused")
    }
}
