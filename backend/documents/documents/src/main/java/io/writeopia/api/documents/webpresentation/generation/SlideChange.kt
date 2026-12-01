package io.writeopia.api.documents.webpresentation.generation

import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi

/**
 * A slide the person adds to a presentation or removes from it. The AI makes the change, since
 * only it knows how the page lays out its slides; [SlideChanges] then checks, without the AI, that
 * the content block changed exactly that way and nothing else.
 */
sealed interface SlideChange {
    /** A new slide right after [afterSlideId] (first when null), saying [instruction] (blank: the AI chooses). */
    data class Add(val afterSlideId: String?, val instruction: String) : SlideChange

    data class Remove(val slideId: String) : SlideChange
}

object SlideChanges {

    const val MAX_INSTRUCTION_LENGTH = 1_000

    private val NUMBERED = Regex("s(\\d{1,6})")

    /** Why [change] can't be made to [content], for the person; null when it can. */
    fun refusal(content: WebPresentationContentApi, change: SlideChange): String? {
        val ids = content.slides.map { it.id }
        return when (change) {
            is SlideChange.Add -> when {
                change.afterSlideId != null && change.afterSlideId !in ids -> GONE
                content.slides.size >= PresentationContent.MAX_SLIDES ->
                    "A presentation has at most ${PresentationContent.MAX_SLIDES} slides."

                change.instruction.length > MAX_INSTRUCTION_LENGTH ->
                    "The description of the slide is longer than $MAX_INSTRUCTION_LENGTH characters."

                else -> null
            }

            is SlideChange.Remove -> when {
                change.slideId !in ids -> GONE
                content.slides.size <= 1 -> "A presentation needs at least one slide."
                else -> null
            }
        }
    }

    /** The id of a new slide of [content]: `s<n>`, n one above the highest in use. */
    fun newSlideId(content: WebPresentationContentApi): String {
        val highest = content.slides.mapNotNull { NUMBERED.matchEntire(it.id)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull()
            ?: 0
        var n = maxOf(highest, content.slides.size) + 1
        val ids = content.slides.map { it.id }.toSet()
        while ("s$n" in ids) n++
        return "s$n"
    }

    /** Where the slide the change is about sits once it is made: the new slide, or the one after the removed one. */
    fun position(original: WebPresentationContentApi, change: SlideChange): Int = when (change) {
        is SlideChange.Add -> change.afterSlideId?.let { id -> original.slides.indexOfFirst { it.id == id } + 1 } ?: 0
        is SlideChange.Remove -> original.slides.indexOfFirst { it.id == change.slideId }.coerceAtLeast(0)
    }

    /**
     * What is wrong with [edited], the content of the page the AI changed, written for the AI that
     * repairs it: empty when it is [original] with exactly [change] made (the new slide being
     * [newId]) and every other slide, key and text exactly as it was.
     */
    fun problems(
        original: WebPresentationContentApi,
        change: SlideChange,
        newId: String,
        edited: WebPresentationContentApi,
    ): List<String> = when (change) {
        is SlideChange.Add -> addProblems(original, change, newId, edited)
        is SlideChange.Remove -> removeProblems(original, change, edited)
    }

    private fun addProblems(
        original: WebPresentationContentApi,
        change: SlideChange.Add,
        newId: String,
        edited: WebPresentationContentApi,
    ): List<String> {
        val problems = mutableListOf<String>()
        val index = edited.slides.indexOfFirst { it.id == newId }
        if (index < 0) {
            problems += "The new slide is not in the content block: it must be there with the id \"$newId\"."
        } else {
            val expected = position(original, change)
            if (index != expected) {
                problems += if (change.afterSlideId == null) {
                    "The new slide \"$newId\" must be the first slide of the content block."
                } else {
                    "The new slide \"$newId\" must come right after \"${change.afterSlideId}\" in the content block."
                }
            }
            val slide = edited.slides[index]
            if (slide.fields.isEmpty() || slide.fields.any { it.text.isBlank() }) {
                problems += "The new slide \"$newId\" must have texts, none of them empty."
            }
        }
        problems += othersProblems(original.slides, edited.slides.filter { it.id != newId })
        return problems
    }

    private fun removeProblems(
        original: WebPresentationContentApi,
        change: SlideChange.Remove,
        edited: WebPresentationContentApi,
    ): List<String> {
        val problems = mutableListOf<String>()
        if (edited.slides.any { it.id == change.slideId }) {
            problems += "The slide \"${change.slideId}\" is still in the content block: remove it."
        }
        problems += othersProblems(
            original.slides.filter { it.id != change.slideId },
            edited.slides.filter { it.id != change.slideId },
        )
        return problems
    }

    /** The slides that weren't to change must be [expected], exactly. */
    private fun othersProblems(expected: List<WebPresentationSlideApi>, actual: List<WebPresentationSlideApi>): List<String> {
        if (expected == actual) return emptyList()
        val expectedIds = expected.map { it.id }
        val actualIds = actual.map { it.id }
        val missing = expectedIds - actualIds.toSet()
        val extra = actualIds - expectedIds.toSet()
        val changed = expected.filter { slide -> actual.firstOrNull { it.id == slide.id }.let { it != null && it != slide } }
            .map { it.id }
        return buildList {
            if (missing.isNotEmpty()) add("These slides must stay in the content block: ${missing.joinToString()}.")
            if (extra.isNotEmpty()) add("These slides must not be in the content block: ${extra.joinToString()}.")
            if (changed.isNotEmpty()) {
                add("The keys and texts of these slides must stay exactly as they were: ${changed.joinToString()}.")
            }
            if (missing.isEmpty() && extra.isEmpty() && changed.isEmpty()) {
                add("The other slides must stay in the order they were: ${expectedIds.joinToString()}.")
            }
        }
    }

    private const val GONE = "This slide is no longer in the presentation. Open it again to edit."
}
