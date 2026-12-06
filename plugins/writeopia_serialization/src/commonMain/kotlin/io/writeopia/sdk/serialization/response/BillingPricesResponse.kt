package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * The price of the monthly subscription in each currency it can be paid in, as Stripe has it:
 * `GET /api/billing/prices`.
 *
 * @property defaultCurrency ISO 4217 code of the currency used when none is chosen.
 */
@Serializable
data class BillingPricesResponse(
    val defaultCurrency: String,
    val prices: List<BillingPriceResponse>,
)

/**
 * @property currency ISO 4217 code, such as "BRL".
 * @property monthlyAmountCents In the minor unit of [currency] (centavos for BRL).
 */
@Serializable
data class BillingPriceResponse(
    val currency: String,
    val monthlyAmountCents: Long,
)

/**
 * The answer of `POST /api/billing/checkout` (422) when the user already paid Stripe in another
 * currency: Stripe keeps a customer in one currency, so they must subscribe in [currency].
 */
@Serializable
data class BillingCurrencyLockedResponse(val currency: String)
