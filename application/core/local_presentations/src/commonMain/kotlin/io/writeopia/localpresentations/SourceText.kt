package io.writeopia.localpresentations

import io.writeopia.localpresentations.SlideCatalog.SourceKind

/**
 * What the person wrote, to tell what the model took from it from what it made up. [slidesAsked] is
 * a number about the presentation, not a figure to present.
 */
internal class SourceText(texts: List<String>, slidesAsked: Int? = null) {
    private val text = texts.joinToString("\n")
    private val numbers: Set<String> = numbersIn(text)
        .toMutableList()
        .apply { if (slidesAsked != null) remove(slidesAsked.toString()) }
        .toSet()
    private val words = plain(text)

    /** At least three words between quotation marks: fewer is a name or a term. */
    private val hasQuote = QUOTE.containsMatchIn(text) || CORNER_QUOTE.containsMatchIn(text)

    fun offers(kind: SourceKind): Boolean = when (kind) {
        SourceKind.NUMBER -> numbers.isNotEmpty()
        SourceKind.WORDS -> hasQuote
    }

    fun has(text: String, kind: SourceKind): Boolean = when (kind) {
        SourceKind.NUMBER -> numbersIn(text).let { used -> used.isNotEmpty() && used.all { it in numbers } }
        SourceKind.WORDS -> plain(text).let { it.isNotBlank() && it in words }
    }

    private companion object {
        val NUMBER = Regex("""\d+(?:[.,]\d+)*""")
        val QUOTE = Regex("[\"“”„«»][^\"“”„«»\\n]*\\s[^\"“”„«»\\n]*\\s[^\"“”„«»\\n]*[\"“”»«]")
        val CORNER_QUOTE = Regex("「[^「」\\n]{8,}」")

        fun numbersIn(text: String): List<String> = NUMBER.findAll(text).map { it.value }.toList()

        /** Letters and digits only, so other quotation marks or spaces don't matter. */
        fun plain(text: String): String = text.lowercase()
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .split(' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ", prefix = " ", postfix = " ")
    }
}
