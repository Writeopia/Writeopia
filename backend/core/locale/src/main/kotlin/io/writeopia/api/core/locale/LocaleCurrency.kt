package io.writeopia.api.core.locale

/**
 * The currency a client most likely pays in, guessed from its languages. Kept on the server so
 * that every app (web, Compose, iOS) shows the same currency and none needs an update to change it.
 */
object LocaleCurrency {

    /** The countries that pay in euros (2026). */
    private val EURO_REGIONS: Set<String> =
        "AT BE BG CY DE EE ES FI FR GR HR IE IT LT LU LV MT NL PT SI SK AD MC SM VA ME XK".split(" ").toSet()

    /** Languages spoken (almost) only in the euro area, for a tag without a country. */
    private val EURO_LANGUAGES: Set<String> = "de fr it nl fi el sk sl et lv lt ga mt hr lb".split(" ").toSet()

    /** The currency of a country (ISO 3166-1 alpha-2, upper case), among the ones we sell in. */
    fun ofRegion(region: String): String? = when {
        region == "BR" -> "BRL"
        region in EURO_REGIONS -> "EUR"
        region == "US" -> "USD"
        else -> null
    }

    /** The currency of a language spoken (almost) in a single currency area: "pt" is taken as Brazil. */
    fun ofLanguage(language: String): String? = when {
        language == "pt" -> "BRL"
        language in EURO_LANGUAGES -> "EUR"
        else -> null
    }

    /**
     * The currency to offer first: the first tag that names a country decides (its currency, or
     * [fallback] for a country we have no currency for); a tag without a country counts only when
     * its language is spoken in a single currency. Only a currency in [available] is answered,
     * [fallback] otherwise.
     */
    fun preferred(languages: List<LanguageTag>, available: Collection<String>, fallback: String): String {
        fun offered(currency: String?) = currency?.takeIf { it in available } ?: fallback

        for (tag in languages) {
            val region = tag.region
            if (region != null) return offered(ofRegion(region))
            ofLanguage(tag.language)?.let { return offered(it) }
        }

        return fallback
    }
}
