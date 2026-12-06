package io.writeopia.auth.paywall

/** The countries that pay in euros (2026). */
private val EURO_REGIONS: Set<String> =
    "AT BE BG CY DE EE ES FI FR GR HR IE IT LT LU LV MT NL PT SI SK AD MC SM VA ME XK".split(" ").toSet()

/** Languages spoken (almost) only in the euro area, for a language tag without a country. */
private val EURO_LANGUAGES: Set<String> = "de fr it nl fi el sk sl et lv lt ga mt hr lb".split(" ").toSet()

/**
 * The currency to show, guessed from the languages of the device, like the web paywall: Brazil
 * pays in BRL, the euro area in EUR, the rest in [fallback] (the default currency of the price).
 * The first language that names a country decides; one without a country counts only when it is
 * spoken in a single currency ("pt" is taken as Brazil). Only a currency in [available] is
 * answered.
 */
internal fun preferredCurrency(
    available: List<String>,
    fallback: String,
    languageTags: List<String>,
): String {
    fun offered(currency: String) = if (currency in available) currency else fallback

    for (tag in languageTags) {
        val parts = tag.split('-', '_').filter { it.isNotEmpty() }
        val language = parts.firstOrNull()?.lowercase() ?: continue
        // The country: two letters (or three digits) after the language, past a script ("Latn").
        val region = parts.drop(1)
            .firstOrNull { (it.length == 2 && it.all(Char::isLetter)) || (it.length == 3 && it.all(Char::isDigit)) }
            ?.uppercase()

        if (region != null) {
            return when {
                region == "BR" -> offered("BRL")
                region in EURO_REGIONS -> offered("EUR")
                region == "US" -> offered("USD")
                else -> fallback
            }
        }
        if (language == "pt") return offered("BRL")
        if (language in EURO_LANGUAGES) return offered("EUR")
    }

    return fallback
}
