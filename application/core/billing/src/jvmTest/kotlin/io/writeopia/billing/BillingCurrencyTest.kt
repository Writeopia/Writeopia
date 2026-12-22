package io.writeopia.billing

import io.writeopia.sdk.serialization.response.BillingPriceResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BillingCurrencyTest {

    private val prices = BillingPricesResponse(
        defaultCurrency = "USD",
        suggestedCurrency = "BRL",
        prices = listOf(BillingPriceResponse("BRL", 2490, "R$ 24,90"), BillingPriceResponse("USD", 500, "$5.00")),
    )

    @Test
    fun `the price shown is the one in the suggested currency`() {
        assertEquals(BillingPriceResponse("BRL", 2490, "R$ 24,90"), prices.suggestedPrice())
        assertNull(prices.copy(suggestedCurrency = "EUR").suggestedPrice())
    }
}
