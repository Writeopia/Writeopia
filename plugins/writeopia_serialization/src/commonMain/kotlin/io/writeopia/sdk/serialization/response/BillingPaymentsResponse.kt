package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * What the signed-in user paid with Stripe, newest first (`GET /api/billing/payments`). Payments
 * made with Google Play are not here: Google shows them.
 */
@Serializable
data class BillingPaymentsResponse(val payments: List<BillingPaymentResponse> = emptyList())

/**
 * @property amountCents In the minor unit of [currency] (ISO 4217, upper case).
 * @property amountText The amount written by the backend for the languages the app sent
 * ("R$ 24,90"): the apps show it as it is.
 * @property paidAt Epoch milliseconds.
 * @property paidAtText The day of [paidAt], written for those languages and the time zone sent.
 */
@Serializable
data class BillingPaymentResponse(
    val id: String,
    val amountCents: Long,
    val currency: String,
    val amountText: String,
    val paidAt: Long,
    val paidAtText: String,
)
