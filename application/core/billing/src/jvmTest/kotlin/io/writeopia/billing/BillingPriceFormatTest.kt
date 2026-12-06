package io.writeopia.billing

import kotlin.test.Test
import kotlin.test.assertEquals

class BillingPriceFormatTest {

    @Test
    fun `prices are formatted with two decimals`() {
        assertEquals("$5.00", formatPrice(500, "USD"))
        assertEquals("€12.99", formatPrice(1299, "EUR"))
        assertEquals("R$ 29.90", formatPrice(2990, "BRL"))
        assertEquals("7.05 CHF", formatPrice(705, "CHF"))
    }

    @Test
    fun `prices follow the minor unit of their currency`() {
        assertEquals("¥500", formatPrice(500, "JPY"))
        assertEquals("5000 KRW", formatPrice(5000, "KRW"))
        assertEquals("1.500 KWD", formatPrice(1500, "KWD"))
    }
}
