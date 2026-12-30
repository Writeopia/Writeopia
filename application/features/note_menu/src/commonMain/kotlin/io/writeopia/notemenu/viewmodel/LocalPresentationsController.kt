package io.writeopia.notemenu.viewmodel

import io.writeopia.ai.structured.StructuredAi
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.UnreadableImageException
import io.writeopia.localpresentations.addSlide
import io.writeopia.localpresentations.rewrite
import io.writeopia.localpresentations.setImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** What a card can do besides opening, editing and deleting, for a presentation made on this computer. */
enum class LocalPresentationAction { CONTINUE, EXPORT }

/** What the documents menu does with the presentations made on this computer. */
class LocalPresentationsController(val library: LocalPresentations, private val scope: CoroutineScope) {

    /** What is open over the menu. */
    sealed interface Place {
        val id: String

        data class Editing(override val id: String) : Place

        /** How the making of one goes, or why it stopped; until a browser shows it. */
        data class Waiting(override val id: String) : Place
    }

    enum class Problem { NO_MODEL, UNREADABLE_IMAGE, NOTHING_TO_PASTE, OTHER }

    private val _place = MutableStateFlow<Place?>(null)
    val place: StateFlow<Place?> = _place.asStateFlow()

    private val _problem = MutableStateFlow<Problem?>(null)
    val problem: StateFlow<Problem?> = _problem.asStateFlow()

    fun has(id: String): Boolean = id in library

    /** Shows how the making goes when there is nothing to open yet; false when there is. */
    fun waitFor(id: String): Boolean {
        if (!has(id) || library[id]?.deck != null) return false
        _place.value = Place.Waiting(id)
        return true
    }

    /** Opens the editor; ignored before the presentation has slides. */
    fun edit(id: String) {
        if (!waitFor(id)) _place.value = Place.Editing(id)
    }

    fun close() {
        _place.value = null
    }

    fun tell(problem: Problem?) {
        _problem.value = problem
    }

    /** Writes what is missing; the browser opens again. */
    fun resume(id: String) = withModel { ai ->
        library.resume(id, ai)
        _place.value = Place.Waiting(id)
    }

    fun rewrite(id: String, slide: String, wish: String) = withModel { ai -> library.rewrite(id, slide, wish, ai) }

    fun addSlide(id: String, previous: String, wish: String) = withModel { ai -> library.addSlide(id, previous, wish, ai) }

    fun setImage(id: String, slide: String, image: ByteArray) = attempt { library.setImage(id, slide, image) }

    /** Hands the presentation, as one HTML file, to [save] with a name for it. */
    fun export(id: String, save: suspend (name: String, html: String) -> Unit) = attempt {
        library.export(id)?.let { html -> save(library[id]?.title.orEmpty(), html) }
    }

    private fun withModel(work: suspend (StructuredAi) -> Unit) = attempt {
        when (val ai = library.ai()) {
            null -> _problem.value = Problem.NO_MODEL
            else -> work(ai)
        }
    }

    private fun attempt(work: suspend () -> Unit) {
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: UnreadableImageException) {
                _problem.value = Problem.UNREADABLE_IMAGE
            } catch (_: Exception) {
                _problem.value = Problem.OTHER
            }
        }
    }
}
