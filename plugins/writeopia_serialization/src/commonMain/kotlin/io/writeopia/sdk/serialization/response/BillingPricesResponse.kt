package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * The price of the monthly subscription in each currency it can be paid in, as Stripe has it:
 * `GET /api/billing/prices?languages=pt-BR,en`.
 *
 * @property defaultCurrency ISO 4217 code of the currency used when none is chosen.
 * @property suggestedCurrency The currency to show first, guessed by the server from the
 * `languages` of the request ([defaultCurrency] without them). One of [prices].
 */
@Serializable
data class BillingPricesResponse(
    val defaultCurrency: String,
    val suggestedCurrency: String,
    val prices: List<BillingPriceResponse>,
)

/**
 * @property currency ISO 4217 code, such as "BRL".
 * @property monthlyAmountCents In the minor unit of [currency] (centavos for BRL).
 * @property formatted The price as the apps show it, written by the server for the `languages`
 * of the request, such as "R$ 24,90".
 */
@Serializable
data class BillingPriceResponse(
    val currency: String,
    val monthlyAmountCents: Long,
    val formatted: String,
)

/**
 * The answer of `POST /api/billing/checkout` (422) when the user already paid Stripe in another
 * currency: Stripe keeps a customer in one currency, so they must subscribe in [currency].
 */
@Serializable
data class BillingCurrencyLockedResponse(val currency: String)
