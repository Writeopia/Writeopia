package io.writeopia.api.core.billing.stripe

import com.stripe.StripeClient
import com.stripe.exception.InvalidRequestException
import com.stripe.model.Subscription
import com.stripe.model.checkout.Session
import com.stripe.net.RequestOptions
import com.stripe.param.CustomerCreateParams
import com.stripe.param.InvoiceListParams
import com.stripe.param.PriceRetrieveParams
import com.stripe.param.SubscriptionListParams
import com.stripe.param.SubscriptionUpdateParams
import io.writeopia.api.core.billing.BillingConfig
import io.writeopia.api.core.billing.CheckoutReturn
import com.stripe.param.billingportal.SessionCreateParams as PortalSessionParams
import com.stripe.param.checkout.SessionCreateParams as CheckoutSessionParams

/** [StripeGateway] over the Stripe API. */
class StripeApiGateway(
    private val config: BillingConfig,
    private val client: StripeClient = StripeClient(config.secretKey),
) : StripeGateway {

    override fun createCustomer(userId: String, email: String): String {
        val params = CustomerCreateParams.builder()
            .setEmail(email)
            .putMetadata(USER_ID_METADATA, userId)
            .build()

        // Two clicks at once must not make two customers: Stripe answers the same one.
        val options = RequestOptions.builder().setIdempotencyKey("customer-$userId").build()

        return client.v1().customers().create(params, options).id
    }

    override fun createCheckoutSession(
        customerId: String,
        userId: String,
        currency: String,
        returnTo: CheckoutReturn,
    ): StripeCheckoutSession =
        client.v1().checkout().sessions()
            .create(checkoutSessionParams(config, customerId, userId, currency, returnTo))
            .toCheckoutSession()

    override fun retrieveCheckoutSession(sessionId: String): StripeCheckoutSession =
        client.v1().checkout().sessions().retrieve(sessionId).toCheckoutSession()

    override fun expireCheckoutSession(sessionId: String) {
        client.v1().checkout().sessions().expire(sessionId)
    }

    override fun retrievePrice(): StripePrice {
        val params = PriceRetrieveParams.builder().addExpand("currency_options").build()
        val price = client.v1().prices().retrieve(config.priceId, params)

        val defaultCurrency = price.currency.uppercase()
        val options = price.currencyOptions.orEmpty()
            .mapNotNull { (currency, option) -> option.unitAmount?.let { currency.uppercase() to it } }
            .toMap()
        val default = price.unitAmount?.let { mapOf(defaultCurrency to it) }.orEmpty()

        return StripePrice(id = price.id, defaultCurrency = defaultCurrency, amounts = options + default)
    }

    override fun customerCurrency(customerId: String): String? =
        client.v1().customers().retrieve(customerId).currency?.uppercase()

    override fun createPortalSession(customerId: String, returnTo: CheckoutReturn): String =
        client.v1().billingPortal().sessions().create(portalSessionParams(config, customerId, returnTo)).url

    override fun listPaidInvoices(customerId: String): List<StripeInvoice> {
        val params = InvoiceListParams.builder()
            .setCustomer(customerId)
            .setStatus(InvoiceListParams.Status.PAID)
            .setLimit(100L)
            .build()

        return client.v1().invoices().list(params).data.map { invoice ->
            StripeInvoice(
                id = invoice.id,
                amountPaid = invoice.amountPaid ?: 0,
                currency = invoice.currency.uppercase(),
                paidAt = invoice.statusTransitions?.paidAt ?: invoice.created,
            )
        }
    }

    override fun deleteCustomer(customerId: String) {
        try {
            client.v1().customers().delete(customerId)
        } catch (e: InvalidRequestException) {
            // Deleted before: a retry of the same deletion.
            if (e.code != "resource_missing") throw e
        }
    }

    override fun retrieveSubscription(subscriptionId: String): StripeSubscription =
        client.v1().subscriptions().retrieve(subscriptionId).toSubscription()

    override fun listSubscriptions(customerId: String): List<StripeSubscription> {
        val params = SubscriptionListParams.builder()
            .setCustomer(customerId)
            .setStatus(SubscriptionListParams.Status.ALL)
            .setLimit(100L)
            .build()

        return client.v1().subscriptions().list(params).data.map { it.toSubscription() }
    }

    override fun cancelAtPeriodEnd(subscriptionId: String): StripeSubscription {
        val params = SubscriptionUpdateParams.builder().setCancelAtPeriodEnd(true).build()
        return client.v1().subscriptions().update(subscriptionId, params).toSubscription()
    }

    private fun Subscription.toSubscription(): StripeSubscription {
        // Since the 2025-03-31 API version the period lives on the items.
        val periodEnd = items?.data?.mapNotNull { it.currentPeriodEnd }?.maxOrNull()
        return StripeSubscription(
            id = id,
            customerId = customer,
            status = status,
            currentPeriodEnd = periodEnd,
            created = created ?: 0,
            cancelAt = cancelAt ?: periodEnd.takeIf { cancelAtPeriodEnd == true },
        )
    }

    private fun Session.toCheckoutSession() = StripeCheckoutSession(
        id = id,
        url = url,
        status = status,
        currency = currency?.uppercase(),
        version = metadata?.get(CHECKOUT_VERSION_METADATA),
        returnTo = CheckoutReturn.fromMetadata(metadata?.get(CHECKOUT_RETURN_METADATA)),
    )

    companion object {
        const val USER_ID_METADATA = "userId"
        const val CHECKOUT_VERSION_METADATA = "checkoutVersion"
        const val CHECKOUT_RETURN_METADATA = "checkoutReturn"

        internal fun portalSessionParams(
            config: BillingConfig,
            customerId: String,
            returnTo: CheckoutReturn,
        ): PortalSessionParams = PortalSessionParams.builder()
            .setCustomer(customerId)
            .apply { if (returnTo == CheckoutReturn.WEB) setReturnUrl(config.returnUrl) }
            .build()

        /**
         * The Checkout page of a subscription in [currency]. The billing address is always asked
         * for and kept on the customer: it tells in which country each sale was made, which the
         * taxes need (and Stripe Tax, should it be turned on), renewals included. The page takes
         * promotion codes: in the Stripe Dashboard, a promotion code (what the customer types) is
         * made on a coupon (the discount); Stripe checks the code on the page.
         */
        internal fun checkoutSessionParams(
            config: BillingConfig,
            customerId: String,
            userId: String,
            currency: String,
            returnTo: CheckoutReturn = CheckoutReturn.WEB,
        ): CheckoutSessionParams = CheckoutSessionParams.builder()
            .setMode(CheckoutSessionParams.Mode.SUBSCRIPTION)
            .setCustomer(customerId)
            // Picks the amount of that currency from the currency options of the price.
            .setCurrency(currency.lowercase())
            .setClientReferenceId(userId)
            .putMetadata(CHECKOUT_VERSION_METADATA, CHECKOUT_PAGE_VERSION)
            .putMetadata(CHECKOUT_RETURN_METADATA, returnTo.metadata)
            .setBillingAddressCollection(CheckoutSessionParams.BillingAddressCollection.REQUIRED)
            .setAllowPromotionCodes(true)
            .setCustomerUpdate(
                CheckoutSessionParams.CustomerUpdate.builder()
                    .setAddress(CheckoutSessionParams.CustomerUpdate.Address.AUTO)
                    .build()
            )
            .addLineItem(
                CheckoutSessionParams.LineItem.builder()
                    .setPrice(config.priceId)
                    .setQuantity(1L)
                    .build()
            )
            .setSubscriptionData(
                CheckoutSessionParams.SubscriptionData.builder()
                    .putMetadata(USER_ID_METADATA, userId)
                    .build()
            )
            .setSuccessUrl(config.successUrl(returnTo))
            .setCancelUrl(config.cancelUrl(returnTo))
            .build()
    }
}
