package io.writeopia.api.documents.webpresentation.generation

import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi
import io.writeopia.sdk.serialization.request.EditedSlideApi

/** A slide of the presentation once the person's changes are made. */
sealed interface PlannedSlide {
    val id: String

    /** A slide that was there, with its texts as the person left them. */
    data class Kept(val slide: WebPresentationSlideApi) : PlannedSlide {
        override val id: String get() = slide.id
    }

    /** A slide the AI adds, given the id [id]; [instruction] says how it should look (blank: the AI chooses). */
    data class New(override val id: String, val instruction: String) : PlannedSlide
}

/**
 * What the presentation must become: [slides] in order, and the [removed] slides of the original.
 * The AI makes it, since only it knows how the page lays out its slides; [SlideChanges.problems]
 * then checks, without the AI, that the content block is exactly this.
 */
data class SlidePlan(val slides: List<PlannedSlide>, val removed: List<WebPresentationSlideApi>) {
    val added: List<PlannedSlide.New> get() = slides.filterIsInstance<PlannedSlide.New>()

    /** [original] with the texts of the kept slides as the person left them (removed slides still there). */
    fun withTexts(original: WebPresentationContentApi): WebPresentationContentApi {
        val kept = slides.filterIsInstance<PlannedSlide.Kept>().associate { it.id to it.slide }
        return original.copy(slides = original.slides.map { kept[it.id] ?: it })
    }

    /** Where the slides around a change sit once it is made: each new slide, and the slide after each removed one. */
    fun changedPositions(original: WebPresentationContentApi): List<Int> {
        val ids = slides.map { it.id }
        val removedIds = removed.map { it.id }.toSet()
        val afterRemoved = original.slides.withIndex()
            .filter { it.value.id in removedIds }
            .map { (index, _) ->
                original.slides.drop(index + 1).firstOrNull { it.id in ids }?.let { ids.indexOf(it.id) } ?: (ids.size - 1)
            }
        return (slides.withIndex().filter { it.value is PlannedSlide.New }.map { it.index } + afterRemoved).distinct().sorted()
    }
}

object SlideChanges {

    const val MAX_INSTRUCTION_LENGTH = 1_000

    private val NUMBERED = Regex("s(\\d{1,6})")

    sealed interface Planned {
        data class Ok(val plan: SlidePlan) : Planned

        /** [message] is for the person. */
        data class Refused(val message: String) : Planned
    }

    /**
     * The plan of [requested] (the slides as the person left them) for the presentation whose
     * content is [original]: refused when it isn't the original with slides added, removed and
     * texts changed, or when nothing but texts changed (that needs no AI).
     */
    fun plan(original: WebPresentationContentApi, requested: List<EditedSlideApi>): Planned {
        if (requested.isEmpty()) return Planned.Refused("A presentation needs at least one slide.")
        if (requested.size > PresentationContent.MAX_SLIDES) {
            return Planned.Refused("A presentation has at most ${PresentationContent.MAX_SLIDES} slides.")
        }
        val byId = original.slides.associateBy { it.id }
        val keptIds = requested.mapNotNull { it.id }
        // The slides kept are the original's, each once, in their order, with all their keys.
        if (keptIds.any { it !in byId } || keptIds.toSet().size != keptIds.size ||
            keptIds != original.slides.map { it.id }.filter { it in keptIds }
        ) {
            return Planned.Refused(CHANGED)
        }
        requested.filter { it.id != null }.forEach { slide ->
            if (slide.fields.map { it.key } != byId.getValue(slide.id!!).fields.map { it.key }) return Planned.Refused(CHANGED)
        }
        if (requested.any { it.id == null && it.instruction.orEmpty().length > MAX_INSTRUCTION_LENGTH }) {
            return Planned.Refused("The description of a new slide is longer than $MAX_INSTRUCTION_LENGTH characters.")
        }

        val used = original.slides.map { it.id }.toMutableSet()
        val slides = requested.map { slide ->
            if (slide.id != null) {
                PlannedSlide.Kept(WebPresentationSlideApi(slide.id!!, slide.fields))
            } else {
                val id = nextId(used, original.slides.size)
                used += id
                PlannedSlide.New(id, slide.instruction.orEmpty().trim())
            }
        }
        val removed = original.slides.filter { it.id !in keptIds }
        if (removed.isEmpty() && slides.none { it is PlannedSlide.New }) {
            return Planned.Refused("Nothing changed in the slides: only texts, which are updated without the AI.")
        }
        val plan = SlidePlan(slides, removed)
        PresentationContent.problems(plan.withTexts(original)).firstOrNull()?.let { return Planned.Refused(it) }
        return Planned.Ok(plan)
    }

    /** `s<n>`, n one above the highest number in [used] (and above [count]). */
    private fun nextId(used: Set<String>, count: Int): String {
        val highest = used.mapNotNull { NUMBERED.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
        var n = maxOf(highest, count) + 1
        while ("s$n" in used) n++
        return "s$n"
    }

    /**
     * What is wrong with [edited], the content of the page the AI changed, written for the AI that
     * repairs it: empty when it has exactly the slides of [plan], in order, the kept ones with
     * exactly their texts and the new ones with texts.
     */
    fun problems(plan: SlidePlan, edited: WebPresentationContentApi): List<String> {
        val problems = mutableListOf<String>()
        val expectedIds = plan.slides.map { it.id }
        val actual = edited.slides.associateBy { it.id }
        val actualIds = edited.slides.map { it.id }

        val missingNew = plan.added.map { it.id }.filter { it !in actual }
        if (missingNew.isNotEmpty()) {
            problems += "These new slides are not in the content block: ${missingNew.joinToString()}. Add them with these ids."
        }
        val missingKept = plan.slides.filterIsInstance<PlannedSlide.Kept>().map { it.id }.filter { it !in actual }
        if (missingKept.isNotEmpty()) problems += "These slides must stay in the content block: ${missingKept.joinToString()}."
        val stillThere = plan.removed.map { it.id }.filter { it in actual }
        if (stillThere.isNotEmpty()) problems += "These slides must be removed, but are still in the content block: ${stillThere.joinToString()}."
        val unknown = actualIds.filter { it !in expectedIds && it !in stillThere }
        if (unknown.isNotEmpty()) problems += "These slides must not be in the content block: ${unknown.joinToString()}."

        val changed = plan.slides.filterIsInstance<PlannedSlide.Kept>()
            .filter { kept -> actual[kept.id]?.let { it != kept.slide } == true }
            .map { it.id }
        if (changed.isNotEmpty()) {
            problems += "The keys and texts of these slides must stay exactly as in the content given: ${changed.joinToString()}."
        }
        val empty = plan.added.filter { new -> actual[new.id]?.let { slide -> slide.fields.isEmpty() || slide.fields.any { it.text.isBlank() } } == true }
        if (empty.isNotEmpty()) problems += "These new slides must have texts, none of them empty: ${empty.joinToString { it.id }}."

        if (problems.isEmpty() && actualIds != expectedIds) {
            problems += "The slides must be in this order in the content block: ${expectedIds.joinToString()}."
        }
        return problems
    }

    private const val CHANGED = "The slides don't match the presentation: it may have changed. Open it again to edit."
}
