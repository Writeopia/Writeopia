package io.writeopia.localpresentations

/**
 * The language a text is written in, told to the model by name: a small one guesses wrong from a
 * short text. A guess from the script and the most common words is enough for that.
 */
internal object Languages {
    private val names = mapOf(
        "ar" to "Arabic",
        "cs" to "Czech",
        "da" to "Danish",
        "de" to "German",
        "el" to "Greek",
        "en" to "English",
        "es" to "Spanish",
        "fi" to "Finnish",
        "fr" to "French",
        "he" to "Hebrew",
        "hi" to "Hindi",
        "hu" to "Hungarian",
        "id" to "Indonesian",
        "it" to "Italian",
        "ja" to "Japanese",
        "ko" to "Korean",
        "nb" to "Norwegian",
        "nl" to "Dutch",
        "no" to "Norwegian",
        "pl" to "Polish",
        "pt" to "Portuguese",
        "ro" to "Romanian",
        "ru" to "Russian",
        "sv" to "Swedish",
        "th" to "Thai",
        "tr" to "Turkish",
        "uk" to "Ukrainian",
        "vi" to "Vietnamese",
        "zh" to "Chinese",
    )

    /** The common words that tell the languages of the app apart. */
    private val words: Map<String, Set<String>> = mapOf(
        "en" to "the and of to in is for on with that this are why how should our it be a an from by what about we",
        "pt" to "o os a as e de do da dos das em no na um uma para por com que não sobre como é ao mais nossa nosso",
        "es" to "el la los las y de del en un una para por con que no sobre como es al más nuestra nuestro lo",
        "fr" to "le la les et de du des en un une pour par avec que ne pas sur comme est au aux nos notre dans",
        "de" to "der die das und von zu in ein eine für mit dass nicht über wie ist im den dem auf unsere warum",
        "it" to "il lo la i gli le e di del della in un una per con che non su come è al più nostra nostro",
        "nl" to "de het en van in een voor met dat niet over hoe is op te onze waarom zijn aan",
    ).mapValues { (_, words) -> words.split(' ').toSet() }

    fun name(tag: String): String? = names[tag.substringBefore('-').lowercase()]

    /** The language of [text], or one of [preferred] (the person's own) when it is too short to tell. */
    fun of(text: String, preferred: List<String>): String {
        ofScript(text)?.let { return it }

        val used = preferred.map { it.substringBefore('-').lowercase() }
        val found = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        val scores = words.mapValues { (_, common) -> found.count { it in common } }
        val best = scores.values.max()
        val winners = scores.filterValues { it == best }.keys
        return when {
            best >= 2 && winners.size == 1 -> winners.first()
            // Of the languages it could be, one the person uses.
            best > 0 -> used.firstOrNull { it in winners } ?: used.firstOrNull() ?: winners.first()
            else -> used.firstOrNull() ?: "en"
        }
    }

    private fun ofScript(text: String): String? {
        val letters = text.count { it.isLetter() }
        if (letters == 0) return null

        fun mostly(vararg ranges: CharRange) = text.count { char -> ranges.any { char in it } } * 2 > letters

        return when {
            mostly('\u3040'..'\u30ff', '\u3400'..'\u9fff') ->
                if (text.any { it in '\u3040'..'\u30ff' }) "ja" else "zh"
            mostly('\uac00'..'\ud7a3') -> "ko"
            mostly('\u0400'..'\u04ff') -> if (text.any { it in "іїєґІЇЄҐ" }) "uk" else "ru"
            mostly('\u0600'..'\u06ff') -> "ar"
            mostly('\u0590'..'\u05ff') -> "he"
            mostly('\u0370'..'\u03ff') -> "el"
            mostly('\u0e00'..'\u0e7f') -> "th"
            mostly('\u0900'..'\u097f') -> "hi"
            else -> null
        }
    }
}
