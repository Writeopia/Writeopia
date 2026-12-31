package io.writeopia.localpresentations

/** What the person wrote, to tell what the model took from it from what it made up. */
internal class SourceText(
    texts: List<String>,
    /** A number about the presentation, not a figure to present. */
    slidesAsked: Int? = null,
) {
    private val numbers: Set<String>
    private val words: String
    private val hasQuote: Boolean

    init {
        val text = texts.joinToString("\n")
        val found = numbersIn(text).toMutableList()
        if (slidesAsked != null) found.remove(slidesAsked.toString())
        numbers = found.toSet()
        words = plain(text)
        hasQuote =
            QUOTED.findAll(text).any { quote -> quote.groupValues[1].count { it.isWhitespace() } >= 2 } ||
            CJK_QUOTE.containsMatchIn(text)
    }

    fun offers(kind: SlideCatalog.SourceKind): Boolean = when (kind) {
        SlideCatalog.SourceKind.NUMBER -> numbers.isNotEmpty()
        SlideCatalog.SourceKind.WORDS -> hasQuote
    }

    fun has(text: String, kind: SlideCatalog.SourceKind): Boolean = when (kind) {
        SlideCatalog.SourceKind.NUMBER -> numbersIn(text).let { used -> used.isNotEmpty() && numbers.containsAll(used) }
        SlideCatalog.SourceKind.WORDS -> plain(text).let { plain -> plain.isNotBlank() && plain in words }
    }

    private companion object {
        // At least three words between quotation marks: fewer is a name or a term.
        const val MARKS = "\"“”„«»「」"

        // The words are counted apart: a pattern for them takes minutes on a long line.
        val QUOTED = Regex("[$MARKS]([^$MARKS\\n]*)[$MARKS]")
        val CJK_QUOTE = Regex("「[^「」\\n]{8,}」")
        val NUMBER = Regex("[0-9]+(?:[.,][0-9]+)*")

        fun numbersIn(text: String): List<String> = NUMBER.findAll(text).map { it.value }.toList()

        /** Letters and digits only, so other quotation marks or spaces don't matter. */
        fun plain(text: String): String =
            text.lowercase()
                .map { if (it.isLetterOrDigit()) it else ' ' }
                .joinToString("")
                .split(' ')
                .filter { it.isNotEmpty() }
                .joinToString(" ", prefix = " ", postfix = " ")
    }
}

/** At most [limit] characters, ending at a word, with "…" when something was left out. */
internal fun String.shortened(limit: Int): String {
    if (length <= limit) return this
    val start = take(limit - 1)
    // Languages written without spaces have no word to end at.
    val end = start.indexOfLast { it.isWhitespace() }.takeIf { it > limit / 2 } ?: start.length
    return start.take(end)
        // Half of an emoji is not a character.
        .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        .trim { it.isWhitespace() || it in ".,;:!?-–—\"'“”«»()[]" } + "…"
}
