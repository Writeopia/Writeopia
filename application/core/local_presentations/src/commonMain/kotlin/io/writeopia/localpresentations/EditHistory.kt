package io.writeopia.localpresentations

import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The changes the person can undo in one presentation, while the app runs. */
class EditHistory(private val time: TimeSource = TimeSource.Monotonic) {
    /** One change, as the deck before and after it. */
    private class Step(
        val before: Deck,
        val after: Deck,
        /** What was typed in; null for anything that isn't typing. */
        val typing: String?,
        val time: TimeMark,
    )

    private val undos = ArrayDeque<Step>()
    private val redos = ArrayDeque<Step>()

    val canUndo: Boolean get() = undos.isNotEmpty()
    val canRedo: Boolean get() = redos.isNotEmpty()

    fun add(before: Deck, after: Deck, typing: String?) {
        val last = undos.lastOrNull()
        // After an undo, typing starts a new step.
        val goesOn = typing != null && redos.isEmpty() && last?.typing == typing && last.time.elapsedNow() < PAUSE
        if (goesOn) undos.removeLast()
        undos.addLast(Step(if (goesOn) last.before else before, after, typing, time.markNow()))
        if (undos.size > LIMIT) undos.removeFirst()
        redos.clear()
    }

    /** [deck] without the last change; null when there is none. */
    fun undo(deck: Deck): Deck? {
        val step = undos.removeLastOrNull() ?: return null
        redos.addLast(step)
        return deck.changed(step.after, step.before)
    }

    fun redo(deck: Deck): Deck? {
        val step = redos.removeLastOrNull() ?: return null
        undos.addLast(step)
        return deck.changed(step.before, step.after)
    }

    private companion object {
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

    val restored = new.slides.mapNotNull { slide ->
        val before = old.slide(slide.id) ?: return@mapNotNull slide
        slide(slide.id)?.changed(before, slide)
    }
    val known = (old.slides + new.slides).map { it.id }.toSet()
    return changed.copy(slides = restored + slides.filter { it.id !in known })
}

private fun Slide.changed(old: Slide, new: Slide): Slide {
    val changed = copy(
        layout = if (old.layout != new.layout) new.layout else layout,
        image = if (old.image != new.image) new.image else image,
        status = if (old.status != new.status && status == old.status) new.status else status,
    )
    if (old.fields == new.fields) return changed

    val restored = new.fields.map { field ->
        val isChanged = old.text(field.key) != field.text
        if (isChanged) field else Slide.Field(field.key, text(field.key) ?: field.text)
    }
    val known = (old.fields + new.fields).map { it.key }.toSet()
    return changed.copy(fields = restored + fields.filter { it.key !in known })
}
