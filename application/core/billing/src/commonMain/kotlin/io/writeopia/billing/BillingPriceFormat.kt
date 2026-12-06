package io.writeopia.billing

/** ISO 4217 currencies whose minor unit is not a hundredth: the number of decimals they have. */
private val CURRENCY_DECIMALS: Map<String, Int> =
    "BIF CLP DJF GNF ISK JPY KMF KRW PYG RWF UGX UYI VND VUV XAF XOF XPF".split(" ").associateWith { 0 } +
        "BHD IQD JOD KWD LYD OMR TND".split(" ").associateWith { 3 }

/**
 * Formats a price in the minor unit of [currency] (cents for USD, yen for JPY), such as `$5.00`,
 * `¥500` or `R$ 29.90`. Common code has no locale-aware currency formatter, so the symbol of the
 * most common currencies is used and the ISO code otherwise.
 */
fun formatPrice(cents: Long, currency: String): String {
    val code = currency.uppercase()
    val decimals = CURRENCY_DECIMALS[code] ?: 2
    val amount = if (decimals == 0) {
        cents.toString()
    } else {
        var divisor = 1L
        repeat(decimals) { divisor *= 10 }
        val minor = (cents % divisor).toString().padStart(decimals, '0')
        "${cents / divisor}.$minor"
    }

    return when (code) {
        "USD" -> "$$amount"
        "EUR" -> "€$amount"
        "GBP" -> "£$amount"
        "JPY" -> "¥$amount"
        "BRL" -> "R$ $amount"
        else -> "$amount $code"
    }
}
