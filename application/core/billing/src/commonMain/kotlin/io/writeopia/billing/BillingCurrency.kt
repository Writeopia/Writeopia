package io.writeopia.billing

import io.writeopia.sdk.serialization.response.BillingPriceResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse

/** The price in the currency the server suggested for the user's languages; null if it lacks it. */
fun BillingPricesResponse.suggestedPrice(): BillingPriceResponse? =
    prices.find { it.currency == suggestedCurrency }
