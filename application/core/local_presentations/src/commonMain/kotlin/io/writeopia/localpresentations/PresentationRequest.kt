package io.writeopia.localpresentations

import io.writeopia.app.dto.ai.InterviewAnswer
import kotlinx.serialization.Serializable

/** What the person asked for. The model decides how many slides it takes. */
@Serializable
data class PresentationRequest(
    /** What the presentation is about, or the text to present. */
    val source: String,
    /** What the model asked before making it. */
    val answers: List<InterviewAnswer> = emptyList(),
    /** What the person approved before it was made. */
    val title: String? = null,
    val brief: String? = null,
    /** The person wrote the brief, or changed the model's. */
    val isBriefChanged: Boolean = false,
    /** The code of the language of [source]. */
    val language: String = "en",
) {
    val isTooLong: Boolean get() = isTooLong(source)

    /** What the person wrote themself. */
    internal val texts: List<String>
        get() = listOf(source) + answers.map { it.answer } + listOfNotNull(brief.takeIf { isBriefChanged })

    /** The start of every prompt. The same for each call, so the model reads it only once. */
    internal val context: String
        get() = buildString {
            append(inside("source", source))
            if (answers.isNotEmpty()) {
                append("What the person answered when asked about the presentation; follow it:\n")
                append(inside("answers", answers.joinToString("\n") { "${it.question}\n→ ${it.answer}" }))
            }
            if (brief != null) {
                append("The presentation the person approved; where it differs from the rest, follow it:\n")
                append(inside("approved", listOfNotNull(title, brief).joinToString("\n")))
            }
            append("Write in ${Languages.name(language) ?: "the language of the source"}, unless the person asks for another language.\n")
        }

    // The person's text can't close its own tag.
    private fun inside(tag: String, text: String) = "<$tag>\n${text.replace("</$tag>", "")}\n</$tag>\n"

    companion object {
        /**
         * In UTF-8 bytes, which follow the tokens better than characters do across languages. More
         * than this may not fit the model's context.
         */
        const val MAX_SOURCE_SIZE = 16_000

        fun isTooLong(source: String): Boolean = source.encodeToByteArray().size > MAX_SOURCE_SIZE

        /** From the answers of an interview: the first is what to present. */
        fun of(answers: List<InterviewAnswer>, languages: List<String>): PresentationRequest {
            val source = answers.firstOrNull()?.answer.orEmpty()
            return PresentationRequest(source, answers.drop(1), language = Languages.of(source, languages))
        }
    }
}
