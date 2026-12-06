package io.writeopia.api.core.billing.stripe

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
     * one of the currencies of [retrievePrice]).
     */
    fun createCheckoutSession(customerId: String, userId: String, currency: String): StripeCheckoutSession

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

    /** A Customer Portal page where [customerId] manages the subscription: answers its url. */
    fun createPortalSession(customerId: String): String

    /**
     * Deletes the Stripe customer: Stripe cancels their subscriptions at once and forgets their
     * details (their invoices stay, for the accounting). A customer already deleted is no error.
     */
    fun deleteCustomer(customerId: String)

    /** The subscription as Stripe has it now. */
    fun retrieveSubscription(subscriptionId: String): StripeSubscription

    /** Every subscription of [customerId], whatever its status, as Stripe has them now. */
    fun listSubscriptions(customerId: String): List<StripeSubscription>
}

/**
 * @property status `open` while it can be paid, then `complete` or `expired`.
 * @property currency ISO 4217, upper case.
 * @property url Null once the page is no longer open.
 */
data class StripeCheckoutSession(
    val id: String,
    val url: String?,
    val status: String?,
    val currency: String?,
)

/**
 * @property status The Stripe subscription status, such as `active` or `canceled`.
 * @property currentPeriodEnd When the paid period ends, in epoch seconds; null if Stripe did not say.
 * @property created When it was created, in epoch seconds.
 */
data class StripeSubscription(
    val id: String,
    val customerId: String,
    val status: String,
    val currentPeriodEnd: Long?,
    val created: Long = 0,
)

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
