package io.writeopia.api.core.locale

import kotlin.test.Test
import kotlin.test.assertEquals

class LocaleCurrencyTest {

    private val all = listOf("BRL", "EUR", "USD")

    private fun preferred(languages: String, available: List<String> = all) =
        LocaleCurrency.preferred(LanguageTag.parseList(languages), available, fallback = "USD")

    @Test
    fun `the currency is guessed from the languages`() {
        assertEquals("BRL", preferred("pt-BR"))
        assertEquals("BRL", preferred("pt_BR"))
        assertEquals("EUR", preferred("pt-PT"))
        assertEquals("EUR", preferred("sr-Latn-ME"))
        assertEquals("USD", preferred("es-MX,es"))
        assertEquals("EUR", preferred("en,fr"))
        assertEquals("BRL", preferred("pt"))
        assertEquals("USD", preferred("en"))
        assertEquals("USD", preferred(""))
    }

    @Test
    fun `the first tag with a country decides`() {
        assertEquals("EUR", preferred("de-AT,pt-BR"))
        assertEquals("USD", preferred("en-GB,pt-BR"))
    }

    @Test
    fun `only a currency the price has is answered`() {
        assertEquals("USD", preferred("pt-BR", available = listOf("USD", "EUR")))
    }
}
