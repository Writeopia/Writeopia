package io.writeopia.api.core.locale

/**
 * A language tag of a client, such as `pt-BR`, read leniently: `pt_BR`, `sr-Latn-ME` (a script
 * before the country) and `es-419` (a region number) are understood too.
 *
 * @property language Lower case, such as "pt".
 * @property region The country, upper case ("BR"), or a UN M.49 region number ("419"); null when
 * the tag names none.
 */
data class LanguageTag(val language: String, val region: String?) {

    companion object {
        /** Tags longer than this are no language tag. */
        private const val MAX_LENGTH = 35

        /** At most this many tags are read from a list: the first ones decide anyway. */
        const val MAX_TAGS = 10

        private val LANGUAGE = Regex("[A-Za-z]{2,3}")

        /** The tag, or null when [value] is no language tag. */
        fun parse(value: String): LanguageTag? {
            val trimmed = value.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_LENGTH) return null

            val parts = trimmed.split('-', '_').filter { it.isNotEmpty() }
            val language = parts.firstOrNull()?.takeIf { LANGUAGE.matches(it) }?.lowercase() ?: return null
            // The region comes after the language, past an optional four-letter script ("Latn").
            val region = parts.drop(1).firstOrNull { part ->
                (part.length == 2 && part.all(Char::isLetter)) || (part.length == 3 && part.all(Char::isDigit))
            }?.uppercase()

            return LanguageTag(language, region)
        }

        /**
         * The tags of a list such as `pt-BR,en` or an `Accept-Language` value (`pt-BR,en;q=0.8`),
         * in the order given; the ones that can't be read are skipped.
         */
        fun parseList(value: String?): List<LanguageTag> =
            value.orEmpty()
                .split(',')
                .asSequence()
                .map { it.substringBefore(';') }
                .mapNotNull(::parse)
                .take(MAX_TAGS)
                .toList()
    }
}
