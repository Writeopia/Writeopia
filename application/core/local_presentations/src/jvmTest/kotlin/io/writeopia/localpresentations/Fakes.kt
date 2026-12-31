package io.writeopia.localpresentations

import io.writeopia.structured.LocalAiUnreachableException
import io.writeopia.structured.StructuredAi
import io.writeopia.structured.StructuredAnswerException
import io.writeopia.structured.StructuredRequest

/** Answers in order; keeps what it was asked. Without answers left it can't be reached. */
internal class FakeModel(
    vararg answers: String,
    private val onAsked: () -> Unit = {},
    override val otherComputer: String? = null
) : StructuredAi {
    private val answers = ArrayDeque(answers.toList())
    val requests = mutableListOf<StructuredRequest>()

    override suspend fun generate(request: StructuredRequest): String {
        requests += request
        onAsked()
        val answer = answers.removeFirstOrNull() ?: throw LocalAiUnreachableException(Exception("refused"))
        if (answer == TOO_LONG) throw StructuredAnswerException("The answer was too long.")
        return answer
    }

    override suspend fun prewarm() = Unit

    companion object {
        const val TOO_LONG = "too long"
    }
}

internal const val OUTLINE =
    """{"language":"pt","title":"Horta","theme":"mono","cover":{"layout":"cover","title":"Uma horta"},""" +
        """"slides":[{"layout":"timeline","title":"O plano"},{"layout":"timeline","title":"As pessoas"}],""" +
        """"closing":{"layout":"closing","title":"Vamos"}}"""
internal const val NO_COUNT = """{"slides":"none"}"""
internal const val STEPS =
    """{"step":[{"label":"Um","text":"Cavar"},{"label":"Dois","text":"Semear"},{"label":"Três","text":"Regar"}]}"""
internal const val SUBTITLE = """{"subtitle":"Já"}"""
internal const val POINTS = """{"point":["a","b","c"]}"""
internal const val CLOSING = """{"text":"Já"}"""

internal val garden = PresentationRequest(source = "Uma horta na escola", language = "pt")
internal val catalog = SlidesFramework.catalog

internal fun fields(vararg fields: Pair<String, String>) = fields.map { (key, text) -> Slide.Field(key, text) }
