package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * The body of `POST /api/billing/checkout`.
 *
 * @property currency ISO 4217 code of the price to pay, one of the currencies of
 * `GET /api/billing/prices`. Null: the default currency of the price.
 */
@Serializable
data class BillingCheckoutRequest(val currency: String? = null)
