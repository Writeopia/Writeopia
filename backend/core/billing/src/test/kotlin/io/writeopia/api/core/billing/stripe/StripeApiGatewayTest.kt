package io.writeopia.api.core.billing.stripe

import io.writeopia.api.core.billing.BillingConfig
import io.writeopia.api.core.billing.CheckoutReturn
import kotlin.test.Test
import kotlin.test.assertEquals

class StripeApiGatewayTest {

    private val config = BillingConfig("sk_test", "whsec_test", "price_123")

    private val params = StripeApiGateway.checkoutSessionParams(config, "cus_1", "user-1", "BRL").toMap()

    @Test
    fun `checkout asks for the billing address and keeps it on the customer`() {
        assertEquals("required", params["billing_address_collection"])
        assertEquals(mapOf("address" to "auto"), params["customer_update"])
    }

    @Test
    fun `checkout takes promotion codes`() {
        assertEquals(true, params["allow_promotion_codes"])
    }

    @Test
    fun `checkout records the version of its settings`() {
        assertEquals(mapOf("checkoutVersion" to CHECKOUT_PAGE_VERSION, "checkoutReturn" to "web"), params["metadata"])
    }

    @Test
    fun `checkout is a subscription of the price, in the currency asked, for the user`() {
        assertEquals("subscription", params["mode"])
        assertEquals("cus_1", params["customer"])
        assertEquals("brl", params["currency"])
        assertEquals("user-1", params["client_reference_id"])
        assertEquals(listOf(mapOf("price" to "price_123", "quantity" to 1L)), params["line_items"])
        assertEquals(mapOf("metadata" to mapOf("userId" to "user-1")), params["subscription_data"])
        assertEquals(config.successUrl, params["success_url"])
        assertEquals(config.cancelUrl, params["cancel_url"])
    }

    @Test
    fun `the portal links back to the web app only when opened there`() {
        val web = StripeApiGateway.portalSessionParams(config, "cus_1", CheckoutReturn.WEB).toMap()
        val app = StripeApiGateway.portalSessionParams(config, "cus_1", CheckoutReturn.APP).toMap()

        assertEquals(mapOf<String, Any>("customer" to "cus_1", "return_url" to config.returnUrl), web)
        assertEquals(mapOf<String, Any>("customer" to "cus_1"), app)
    }

    @Test
    fun `a page opened from an app goes back to the app return page, and records it`() {
        val app = StripeApiGateway.checkoutSessionParams(config, "cus_1", "user-1", "BRL", CheckoutReturn.APP).toMap()

        assertEquals(config.successUrl(CheckoutReturn.APP), app["success_url"])
        assertEquals(config.cancelUrl(CheckoutReturn.APP), app["cancel_url"])
        assertEquals(mapOf("checkoutVersion" to CHECKOUT_PAGE_VERSION, "checkoutReturn" to "app"), app["metadata"])
    }
}
