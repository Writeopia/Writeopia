package io.writeopia.api.core.billing.stripe

import io.writeopia.api.core.billing.CheckoutReturn

/**
 * The few Stripe API calls billing makes. [StripeApiGateway] makes them over the network; the
 * tests use a fake, so no test talks to Stripe.
 *
 * The calls block: run them off the request thread.
 */
interface StripeGateway {

    /**
     * Creates the Stripe customer of a user and answers its id (`cus_…`). Asking twice for the
     * same user within a day answers the same customer.
     */
    fun createCustomer(userId: String, email: String): String

    /**
     * A Checkout page where [customerId] subscribes to the price, paying in [currency] (ISO 4217,
     * one of the currencies of [retrievePrice]), sending the browser back to [returnTo].
     */
    fun createCheckoutSession(
        customerId: String,
        userId: String,
        currency: String,
        returnTo: CheckoutReturn = CheckoutReturn.WEB,
    ): StripeCheckoutSession

    /** A Checkout page made before, as Stripe has it now. */
    fun retrieveCheckoutSession(sessionId: String): StripeCheckoutSession

    /** Closes an open Checkout page: it can no longer be paid. */
    fun expireCheckoutSession(sessionId: String)

    /** The subscription price, with its amount in each currency. */
    fun retrievePrice(): StripePrice

    /**
     * The currency [customerId] is billed in (ISO 4217, upper case), or null while they never
     * paid. Stripe keeps a customer in the currency of their first subscription.
     */
    fun customerCurrency(customerId: String): String?

    /**
     * A Customer Portal page where [customerId] manages the subscription: answers its url. It
     * links back to the web app only for [CheckoutReturn.WEB]: the browser an app opens it in
     * isn't signed in there.
     */
    fun createPortalSession(customerId: String, returnTo: CheckoutReturn = CheckoutReturn.WEB): String

    /** The latest paid invoices of [customerId] (at most 100), those of zero included. */
    fun listPaidInvoices(customerId: String): List<StripeInvoice>

    /**
     * Deletes the Stripe customer: Stripe cancels their subscriptions at once and forgets their
     * details (their invoices stay, for the accounting). A customer already deleted is no error.
     */
    fun deleteCustomer(customerId: String)

    /** The subscription as Stripe has it now. */
    fun retrieveSubscription(subscriptionId: String): StripeSubscription

    /** Every subscription of [customerId], whatever its status, as Stripe has them now. */
    fun listSubscriptions(customerId: String): List<StripeSubscription>

    /**
     * Stops the renewal of the subscription: it stays paid until the end of its period, then
     * Stripe ends it (`customer.subscription.deleted`). Answers it as Stripe has it after.
     */
    fun cancelAtPeriodEnd(subscriptionId: String): StripeSubscription
}

/**
 * @property status `open` while it can be paid, then `complete` or `expired`.
 * @property currency ISO 4217, upper case.
 * @property url Null once the page is no longer open.
 */
/**
 * @property version The [CHECKOUT_PAGE_VERSION] the page was made with; null for a page made
 * before versions existed.
 */
data class StripeCheckoutSession(
    val id: String,
    val url: String?,
    val status: String?,
    val currency: String?,
    val version: String? = CHECKOUT_PAGE_VERSION,
    val returnTo: CheckoutReturn = CheckoutReturn.WEB,
)

/**
 * The settings of the Checkout pages made now (in the metadata of each page). Raise it whenever
 * those settings change: an open page made with other settings is then closed and made again,
 * instead of being reused until it expires (24 hours).
 *
 * 2: promotion codes.
 */
const val CHECKOUT_PAGE_VERSION = "2"

/**
 * @property status The Stripe subscription status, such as `active` or `canceled`.
 * @property currentPeriodEnd When the paid period ends, in epoch seconds; null if Stripe did not say.
 * @property created When it was created, in epoch seconds.
 * @property cancelAt When Stripe ends it, in epoch seconds; null while it renews. Set when the
 * renewal was cancelled (`cancel_at_period_end`, or a `cancel_at` from the Customer Portal).
 */
data class StripeSubscription(
    val id: String,
    val customerId: String,
    val status: String,
    val currentPeriodEnd: Long?,
    val created: Long = 0,
    val cancelAt: Long? = null,
) {
    /**
     * Whether Stripe charges it again: no cancellation, or one set after the current period (a
     * `cancel_at` chosen later than the period end still lets it renew until then).
     */
    val renews: Boolean
        get() = cancelAt == null || (currentPeriodEnd != null && cancelAt > currentPeriodEnd)
}

/**
 * A paid invoice.
 *
 * @property amountPaid In the minor unit of [currency] (ISO 4217, upper case).
 * @property paidAt Epoch seconds.
 */
data class StripeInvoice(val id: String, val amountPaid: Long, val currency: String, val paidAt: Long)

/**
 * @property defaultCurrency ISO 4217, upper case.
 * @property amounts The amount per month in the minor unit of each currency, by ISO 4217 code
 * (upper case). Holds [defaultCurrency].
 */
data class StripePrice(
    val id: String,
    val defaultCurrency: String,
    val amounts: Map<String, Long>,
)
