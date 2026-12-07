package io.writeopia.api.core.locale

import kotlin.test.Test
import kotlin.test.assertEquals

class PriceFormatTest {

    private fun format(cents: Long, currency: String, languages: String?) =
        PriceFormat.format(cents, currency, LanguageTag.parseList(languages))

    @Test
    fun `the price is written the way the first language writes money`() {
        assertEquals("R$ 24,90", format(2490, "BRL", "pt-BR,en"))
        assertEquals("$5.00", format(500, "USD", "en-US"))
        assertEquals("5,00 €", format(500, "EUR", "de-DE"))
        assertEquals("€5.00", format(500, "EUR", "en-IE"))
    }

    @Test
    fun `without a known language it is written in American English`() {
        assertEquals("$5.00", format(500, "USD", null))
        assertEquals("€4.99", format(499, "EUR", "zz-ZZ"))
    }

    @Test
    fun `the decimals are those of the currency`() {
        assertEquals("¥500", format(500, "JPY", "en-US"))
        assertEquals("KWD1.500", format(1500, "KWD", "en-US"))
    }

    @Test
    fun `an unknown currency still shows the right number`() {
        assertEquals("24.90 XYZ", format(2490, "xyz", "en-US"))
    }
}
