package io.writeopia.api.core.billing

import io.writeopia.api.core.billing.stripe.InvalidStripeEventException
import io.writeopia.api.core.billing.stripe.StripeEvent
import io.writeopia.api.core.billing.stripe.StripeWebhook
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StripeWebhookTest {

    private val secret = "whsec_test_secret"
    private val webhook = StripeWebhook(secret)

    @Test
    fun `a subscription event signed with the secret is read`() {
        val payload = subscriptionEventJson("evt_1", "customer.subscription.updated", "sub_1", "cus_1")

        assertEquals(
            StripeEvent("evt_1", "customer.subscription.updated", "sub_1", "cus_1", clientReferenceId = null),
            webhook.parse(payload, stripeSignature(payload, secret)),
        )
    }

    @Test
    fun `a completed checkout carries the subscription and the user`() {
        val payload = checkoutCompletedJson("evt_2", "sub_2", "cus_2", "user-2")

        assertEquals(
            StripeEvent("evt_2", "checkout.session.completed", "sub_2", "cus_2", "user-2"),
            webhook.parse(payload, stripeSignature(payload, secret)),
        )
    }

    @Test
    fun `a payload signed with another secret is rejected`() {
        val payload = subscriptionEventJson("evt_3", "customer.subscription.deleted", "sub_3", "cus_3")

        assertFailsWith<InvalidStripeEventException> {
            webhook.parse(payload, stripeSignature(payload, "whsec_other"))
        }
    }

    @Test
    fun `a payload changed after signing is rejected`() {
        val payload = subscriptionEventJson("evt_4", "customer.subscription.updated", "sub_4", "cus_4")
        val signature = stripeSignature(payload, secret)

        assertFailsWith<InvalidStripeEventException> {
            webhook.parse(payload.replace("cus_4", "cus_attacker"), signature)
        }
    }

    @Test
    fun `an old signature is rejected`() {
        val payload = subscriptionEventJson("evt_5", "customer.subscription.updated", "sub_5", "cus_5")
        val anHourAgo = System.currentTimeMillis() / 1000 - 3600

        assertFailsWith<InvalidStripeEventException> {
            webhook.parse(payload, stripeSignature(payload, secret, anHourAgo))
        }
    }

    @Test
    fun `a malformed signature header is rejected, not an error`() {
        val payload = subscriptionEventJson("evt_bad_header", "customer.subscription.updated", "sub_1", "cus_1")

        listOf("t=invalid,v1=00", "t", "t=", "garbage").forEach { header ->
            assertFailsWith<InvalidStripeEventException>(header) { webhook.parse(payload, header) }
        }
    }

    @Test
    fun `a missing signature or a signed non-event is rejected`() {
        val payload = subscriptionEventJson("evt_6", "customer.subscription.updated", "sub_6", "cus_6")
        assertFailsWith<InvalidStripeEventException> { webhook.parse(payload, null) }

        val notAnEvent = """{"hello":"world"}"""
        assertFailsWith<InvalidStripeEventException> {
            webhook.parse(notAnEvent, stripeSignature(notAnEvent, secret))
        }
    }
}
