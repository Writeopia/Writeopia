package io.writeopia.localpresentations

import io.writeopia.ai.structured.StructuredAi
import io.writeopia.resources.LocalPresentationTexts

// Changing a presentation. Everything is kept and shown in an open browser at once; only
// [addSlide] and [rewrite] ask the model.

/** [typing] names the text being typed in, so that a word isn't undone letter by letter. */
private fun LocalPresentations.change(id: String, typing: String? = null, change: (Deck) -> Deck) =
    edit(id) { deck, history ->
        val changed = change(deck)
        if (changed == deck) null else changed to history.add(deck, changed, typing)
    }

private fun LocalPresentations.changeSlide(id: String, slide: String, typing: String? = null, change: (Slide) -> Slide) =
    change(id, typing) { deck -> deck.copy(slides = deck.slides.map { if (it.id == slide) change(it) else it }) }

// Texts

fun LocalPresentations.setTitle(id: String, title: String) =
    change(id, typing = "title") { it.copy(title = title.take(LocalPresentations.MAX_TEXT_LENGTH)) }

fun LocalPresentations.setTheme(id: String, theme: String) = change(id) { it.copy(theme = it.theme.copy(id = theme)) }

fun LocalPresentations.setText(id: String, slide: String, key: String, text: String) =
    changeSlide(id, slide, typing = "$slide/$key") { old ->
        // Written by hand after the model couldn't.
        val isWritten = old.status == Slide.Status.FAILED && key != Slide.TITLE_KEY && text.isNotEmpty()
        old.copy(
            fields = old.fields.map {
                if (it.key == key) it.copy(text = text.take(LocalPresentations.MAX_TEXT_LENGTH)) else it
            },
            status = if (isWritten) Slide.Status.READY else old.status,
        )
    }

/** How many characters fit in a text of the slide; null when that isn't known. */
fun LocalPresentations.limitOf(key: String, slide: Slide): Int? = catalog.layout(slide.layout)?.limitOf(key)

/** The keys of the next text the slide's layout has room for; empty when it is full. */
fun LocalPresentations.missingKeys(slide: Slide): List<String> {
    val keys = slide.fields.map { it.key }.toSet()
    for (field in catalog.layout(slide.layout)?.fields.orEmpty()) {
        val count = field.count
        if (count == null) {
            if (field.key !in keys) return listOf(field.key)
            continue
        }
        for (number in 1..count.last) {
            val item = field.parts?.map { "${field.key}$number${it.key}" } ?: listOf("${field.key}$number")
            if (item.none { it in keys }) return item
        }
    }
    return emptyList()
}

/** One more empty text (or step) in the slide. An empty text doesn't show. */
fun LocalPresentations.addText(id: String, slide: String) =
    changeSlide(id, slide) { old -> old.copy(fields = old.fields + missingKeys(old).map { Slide.Field(it, "") }) }

// Slides

fun LocalPresentations.removeSlide(id: String, slide: String) = change(id) { deck ->
    if (deck.slides.size > 1) deck.copy(slides = deck.slides.filter { it.id != slide }) else deck
}

/** Moves the slide [offset] places, -1 being one earlier. */
fun LocalPresentations.moveSlide(id: String, slide: String, offset: Int) = change(id) { deck ->
    val from = deck.slides.indexOfFirst { it.id == slide }
    val to = from + offset
    if (from < 0 || to !in deck.slides.indices) return@change deck
    deck.copy(slides = deck.slides.toMutableList().apply { add(to, removeAt(from)) })
}

// Undoing

fun LocalPresentations.undo(id: String) = edit(id) { deck, history -> history.undo(deck) }

fun LocalPresentations.redo(id: String) = edit(id) { deck, history -> history.redo(deck) }

// Images. The file of a removed image stays, to undo it, and is deleted when the app starts again.

/** Puts an image in the slide, in place of the one it had. Throws [UnreadableImageException]. */
suspend fun LocalPresentations.setImage(id: String, slide: String, image: ByteArray) {
    val name = saveImage(id, image)
    changeSlide(id, slide) {
        it.copy(image = SlideImage("assets/$name", alt = "", place = it.image?.place ?: SlideImage.Place.SIDE))
    }
}

/** What the image shows, for people who can't see it. */
fun LocalPresentations.setImageDescription(id: String, slide: String, text: String) =
    changeSlide(id, slide, typing = "$slide/image") {
        it.copy(image = it.image?.copy(alt = text.take(LocalPresentations.MAX_TEXT_LENGTH)))
    }

fun LocalPresentations.setImagePlace(id: String, slide: String, place: SlideImage.Place) =
    changeSlide(id, slide) { it.copy(image = it.image?.copy(place = place)) }

fun LocalPresentations.removeImage(id: String, slide: String) = changeSlide(id, slide) { it.copy(image = null) }

// With the model

/**
 * Writes the texts of the slide again, as the person asks. The old ones stay until then, and when
 * it fails.
 */
suspend fun LocalPresentations.rewrite(id: String, slide: String, wish: String, ai: StructuredAi) {
    if (state.value.isRewriting(id, slide)) return
    setRewriting(id, slide, true)
    askModel(id, LocalPresentationTexts.rewriting(), onEnd = { setRewriting(id, slide, false) }) { request ->
        val deck = get(id)?.deck ?: return@askModel true
        val old = deck.slides.firstOrNull { it.id == slide } ?: return@askModel true
        val written = PresentationGenerator(ai, catalog).write(old, deck, request, wish)
        if (written.status != Slide.Status.READY) return@askModel false
        changeSlide(id, slide) {
            it.copy(fields = written.fields, layout = written.layout, status = Slide.Status.READY)
        }
        true
    }
}

/** A new slide after [previous], about what the person asks. It appears once written. */
suspend fun LocalPresentations.addSlide(id: String, previous: String, wish: String, ai: StructuredAi) {
    askModel(id, LocalPresentationTexts.writingNew()) { request ->
        val generator = PresentationGenerator(ai, catalog)
        val deck = get(id)?.deck ?: return@askModel true
        if (deck.slides.size >= LocalPresentations.MAX_SLIDES) return@askModel false
        val planned = generator.plan(wish, previous, deck, request) ?: return@askModel false
        val written = generator.write(planned, deck, request, wish)
        if (written.status != Slide.Status.READY) return@askModel false
        change(id) { now ->
            // At the end when the slide before it was removed meanwhile.
            val index = now.slides.indexOfFirst { it.id == previous }.let { if (it < 0) now.slides.size else it + 1 }
            now.copy(slides = now.slides.toMutableList().apply { add(index, written) })
        }
        true
    }
}

/** Runs [work] as an AI task; false from it means the model's answer couldn't be used. */
private fun LocalPresentations.askModel(
    id: String,
    description: String,
    onEnd: () -> Unit = {},
    work: suspend (PresentationRequest) -> Boolean,
) {
    setEditFailure(id, null)
    enqueue(id, description, onEnd) {
        val request = get(id)?.info?.request ?: return@enqueue null
        val failure = failureOf { if (work(request)) null else LocalPresentationTexts.slideNotWritten() }
        setEditFailure(id, failure)
        failure
    }
}
