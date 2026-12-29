package io.writeopia.localpresentations

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The changes the person can undo in one presentation, while the app runs. */
data class EditHistory(val undos: List<Step> = emptyList(), val redos: List<Step> = emptyList()) {

    /** One change, as the deck before and after it. */
    data class Step(
        val before: Deck,
        val after: Deck,
        /** The text that was typed in; null for anything that isn't typing. */
        val typing: String?,
        val time: TimeSource.Monotonic.ValueTimeMark,
    )

    fun add(
        before: Deck,
        after: Deck,
        typing: String?,
        now: TimeSource.Monotonic.ValueTimeMark = TimeSource.Monotonic.markNow(),
    ): EditHistory {
        val last = undos.lastOrNull()
        // After an undo, typing starts a new step.
        val goesOn = typing != null && redos.isEmpty() && last?.typing == typing && now - last.time < PAUSE
        val steps = if (goesOn && last != null) {
            undos.dropLast(1) + last.copy(after = after, time = now)
        } else {
            (undos + Step(before, after, typing, now)).takeLast(LIMIT)
        }
        return EditHistory(steps)
    }

    /** [deck] without the last change, and the history then; null when there is none. */
    fun undo(deck: Deck): Pair<Deck, EditHistory>? = undos.lastOrNull()?.let { step ->
        deck.changed(step.after, step.before) to EditHistory(undos.dropLast(1), redos + step)
    }

    fun redo(deck: Deck): Pair<Deck, EditHistory>? = redos.lastOrNull()?.let { step ->
        deck.changed(step.before, step.after) to EditHistory(undos + step, redos.dropLast(1))
    }

    companion object {
        const val LIMIT = 100

        /** Typing on in the same text, with pauses shorter than this, is one step. */
        val PAUSE = 2.seconds
    }
}

/**
 * This deck with only what differs between [old] and [new]: the model may have written other texts
 * since, and those stay.
 */
internal fun Deck.changed(old: Deck, new: Deck): Deck {
    val changed = copy(
        title = if (old.title != new.title) new.title else title,
        theme = if (old.theme != new.theme) new.theme else theme,
    )
    if (old.slides == new.slides) return changed

    val now = slides
    val kept = new.slides.mapNotNull { slide ->
        val before = old.slides.firstOrNull { it.id == slide.id } ?: return@mapNotNull slide
        now.firstOrNull { it.id == slide.id }?.changed(before, slide)
    }
    val known = (old.slides + new.slides).map { it.id }.toSet()
    return changed.copy(slides = kept + now.filter { it.id !in known })
}

private fun Slide.changed(old: Slide, new: Slide): Slide {
    val changed = copy(
        layout = if (old.layout != new.layout) new.layout else layout,
        image = if (old.image != new.image) new.image else image,
        status = if (old.status != new.status && status == old.status) new.status else status,
    )
    if (old.fields == new.fields) return changed

    fun List<Slide.Field>.textOf(key: String) = firstOrNull { it.key == key }?.text
    val now = fields
    val kept = new.fields.map { field ->
        val isChanged = old.fields.textOf(field.key) != field.text
        if (isChanged) field else field.copy(text = now.textOf(field.key) ?: field.text)
    }
    val known = (old.fields + new.fields).map { it.key }.toSet()
    return changed.copy(fields = kept + now.filter { it.key !in known })
}
