package io.writeopia.api.core.billing.stripe

import io.writeopia.api.core.billing.BillingConfig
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
        assertEquals(mapOf("checkoutVersion" to CHECKOUT_PAGE_VERSION), params["metadata"])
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
}
