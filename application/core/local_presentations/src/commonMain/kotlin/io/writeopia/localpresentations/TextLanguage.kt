package io.writeopia.localpresentations

/**
 * Tells the language of a text by its letters and its most common words, for the model to write in
 * it: told by name, because a small model guesses wrong from a short text.
 */
internal object TextLanguage {

    /**
     * The code of the language of [text]; when the text is too short to tell, the first of
     * [preferred] (the languages of the person, like `pt-BR`) it could be.
     */
    fun of(text: String, preferred: List<String>): String {
        val used = preferred.map { it.substringBefore('-').substringBefore('_').lowercase() }
        byLetters(text)?.let { candidates -> return used.firstOrNull { it in candidates } ?: candidates.first() }

        val words = text.lowercase().split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }
        val scores = COMMON_WORDS.mapValues { (_, common) -> words.count { it in common } }
            .entries.sortedByDescending { it.value }
        val (best, second) = scores
        val isClear = best.value >= 3 && best.value * 2 >= second.value * 3
        return when {
            isClear -> best.key
            else -> used.firstOrNull { it !in OTHER_LETTERS } ?: "en"
        }
    }

    /** The name in English, or the code itself. */
    fun name(code: String): String = NAMES[code.substringBefore('-').lowercase()] ?: code

    private fun byLetters(text: String): List<String>? {
        val letters = text.count(Char::isLetter)
        if (letters == 0) return null
        // Japanese is written with Chinese characters too, so its own letters go first.
        val isJapanese = text.any { it in '\u3040'..'\u30ff' }
        return LETTERS.firstOrNull { (ranges, _) -> text.count { char -> ranges.any { char in it } } * 2 > letters }
            ?.second
            ?.let { found -> if (isJapanese && ("zh" in found || "ja" in found)) listOf("ja") else found }
    }

    private val LETTERS: List<Pair<List<CharRange>, List<String>>> = listOf(
        listOf('\u3040'..'\u30ff', '\u4e00'..'\u9fff') to listOf("zh"),
        listOf('\uac00'..'\ud7af') to listOf("ko"),
        listOf('\u0400'..'\u04ff') to listOf("ru", "uk", "bg", "sr"),
        listOf('\u0370'..'\u03ff') to listOf("el"),
        listOf('\u0590'..'\u05ff') to listOf("he"),
        listOf('\u0600'..'\u06ff') to listOf("ar", "fa", "ur"),
        listOf('\u0900'..'\u097f') to listOf("hi", "mr"),
        listOf('\u0e00'..'\u0e7f') to listOf("th"),
    )

    /** The languages not written in the Latin alphabet: a text in it can't be in one of them. */
    private val OTHER_LETTERS = LETTERS.flatMap { it.second }.toSet() + "ja"

    private val COMMON_WORDS: Map<String, Set<String>> = mapOf(
        "en" to "the and of to is that for with are this it on was be as have from our we you your they will not an by",
        "pt" to "o os as um uma de do da dos das em no na nos nas que não para com por é são mais como ao foi ser nosso nossa você",
        "es" to "el los las un una de del en que no para con por es son más como al fue ser nuestro nuestra lo y se su usted",
        "fr" to "le les un une de du des en que ne pas pour avec par est sont plus dans au aux et sur nous vous notre votre ce cette",
        "de" to "der die das und ist nicht ein eine einen mit für von zu auf den dem des im wir sie unsere werden auch sind wie",
        "it" to "il lo gli i un una di del della dei delle che non per con è sono più come al alla nel nella e nostro nostra si",
        "nl" to "de het een en van is niet voor met op te dat zijn aan er ook wij we onze worden bij naar als deze door",
        "pl" to "i w na z do nie się jest że to dla o jak oraz są przez po od nasz nasza które ma może być",
        "sv" to "och att det som en ett är på för med av inte den till vi har om våra från kan ska",
        "da" to "og at det som en et er på for med af ikke den til vi har om vores fra kan skal",
        "tr" to "ve bir bu için ile çok da de olarak daha en gibi olan biz bizim ne kadar sonra değil",
    ).mapValues { (_, words) -> words.split(' ').toSet() }

    private val NAMES = mapOf(
        "ar" to "Arabic",
        "bg" to "Bulgarian",
        "cs" to "Czech",
        "da" to "Danish",
        "de" to "German",
        "el" to "Greek",
        "en" to "English",
        "es" to "Spanish",
        "fa" to "Persian",
        "fi" to "Finnish",
        "fr" to "French",
        "he" to "Hebrew",
        "hi" to "Hindi",
        "hu" to "Hungarian",
        "id" to "Indonesian",
        "it" to "Italian",
        "ja" to "Japanese",
        "ko" to "Korean",
        "mr" to "Marathi",
        "nb" to "Norwegian",
        "nl" to "Dutch",
        "no" to "Norwegian",
        "pl" to "Polish",
        "pt" to "Portuguese",
        "ro" to "Romanian",
        "ru" to "Russian",
        "sr" to "Serbian",
        "sv" to "Swedish",
        "th" to "Thai",
        "tr" to "Turkish",
        "uk" to "Ukrainian",
        "ur" to "Urdu",
        "vi" to "Vietnamese",
        "zh" to "Chinese",
    )
}
