package io.writeopia.api.core.billing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BillingConfigTest {

    private val complete = mapOf(
        "STRIPE_SECRET_KEY" to "sk_test_123",
        "STRIPE_WEBHOOK_SECRET" to "whsec_123",
        "STRIPE_PRICE_ID" to " price_123 ",
    )

    @Test
    fun `it is read from the environment, with the webapp paywall as default return url`() {
        val config = BillingConfig.fromEnv(complete::get)

        assertEquals(BillingConfig("sk_test_123", "whsec_123", "price_123"), config)
        assertEquals("https://app.writeopia.io/subscribe?checkout=success", config.successUrl)
        assertEquals("https://app.writeopia.io/subscribe?checkout=cancel", config.cancelUrl)
    }

    @Test
    fun `the return url can be changed, for staging`() {
        val env = complete + ("BILLING_RETURN_URL" to "https://staging.writeopia.io/subscribe/")

        assertEquals("https://staging.writeopia.io/subscribe?checkout=success", BillingConfig.fromEnv(env::get).successUrl)
    }

    @Test
    fun `the checkout result is added to the query of the return url`() {
        val config = BillingConfig("sk", "whsec", "price", returnUrl = "https://app.writeopia.io/subscribe?lang=pt&checkout=old#top")

        assertEquals("https://app.writeopia.io/subscribe?lang=pt&checkout=success#top", config.successUrl)
        assertEquals("https://app.writeopia.io/subscribe?lang=pt&checkout=cancel#top", config.cancelUrl)
    }

    @Test
    fun `missing variables are named`() {
        val error = assertFailsWith<IllegalStateException> {
            BillingConfig.fromEnv(mapOf("STRIPE_SECRET_KEY" to "sk", "STRIPE_PRICE_ID" to "")::get)
        }

        assertTrue(error.message!!.contains("STRIPE_WEBHOOK_SECRET, STRIPE_PRICE_ID"))
    }

    @Test
    fun `the secrets are not printed`() {
        val text = BillingConfig.fromEnv(complete::get).toString()

        assertFalse(text.contains("sk_test_123"))
        assertFalse(text.contains("whsec_123"))
    }
}
