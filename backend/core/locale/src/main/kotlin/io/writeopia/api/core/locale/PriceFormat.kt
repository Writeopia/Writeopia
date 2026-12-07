package io.writeopia.api.core.locale

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Writes an amount of money the way a language writes it: "R$ 24,90" for pt-BR, "$5.00" for
 * en-US, "5,00 €" for de-DE. The apps show this text as it is, so every platform agrees and none
 * keeps tables of currency symbols and decimals.
 */
object PriceFormat {

    /** For a request without languages. */
    private val DEFAULT_LOCALE: Locale = Locale.US

    /**
     * [cents] is in the minor unit of [currency] (centavos for BRL, yen for JPY: the decimals are
     * those of the currency). Written for the first of [languages] that is a known language.
     */
    fun format(cents: Long, currency: String, languages: List<LanguageTag>): String {
        val code = currency.uppercase()
        val unit = runCatching { Currency.getInstance(code) }.getOrNull()
        val decimals = unit?.defaultFractionDigits?.takeIf { it >= 0 } ?: 2
        val amount = BigDecimal.valueOf(cents, decimals)
        // An unknown code still shows a number that is right.
        if (unit == null) return "${amount.toPlainString()} $code"

        val format = NumberFormat.getCurrencyInstance(localeOf(languages)).apply {
            this.currency = unit
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }
        return format.format(amount)
    }

    private fun localeOf(languages: List<LanguageTag>): Locale =
        languages.firstNotNullOfOrNull { tag ->
            runCatching {
                Locale.Builder().setLanguage(tag.language).apply { tag.region?.let(::setRegion) }.build()
            }.getOrNull()?.takeIf { it.language in KNOWN_LANGUAGES }
        } ?: DEFAULT_LOCALE

    private val KNOWN_LANGUAGES: Set<String> = Locale.getISOLanguages().toSet()
}
