package io.writeopia.notemenu.viewmodel

import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The edit screen of a presentation: its texts, slide by slide, and how the update goes. */
data class PresentationEditState(
    val presentationId: String,
    val title: String,
    val isLoading: Boolean = true,
    /** Null until loaded; empty when the page has no texts to edit (made by Claude Code). */
    val slides: List<EditableSlide>? = null,
    val original: List<EditableSlide>? = null,
    val isUpdating: Boolean = false,
    val error: String? = null,
    /** The presentation as republished by the last update, to open it. */
    val updated: WebPresentation? = null,
    val askDiscard: Boolean = false,
) {
    val isEditable: Boolean get() = !slides.isNullOrEmpty()
    val hasChanges: Boolean get() = slides != null && slides != original
}

data class EditableSlide(val id: String, val fields: List<EditableField>)

data class EditableField(val key: String, val text: String) {
    /** `title` → "Title", `point1` → "Point 1", `sub_title` → "Sub title". */
    val label: String
        get() = key.replace('_', ' ').replace('-', ' ')
            .replace(Regex("(?<=[a-z])(?=[A-Z])|(?<=[A-Za-z])(?=[0-9])"), " ")
            .lowercase()
            .replaceFirstChar { it.uppercase() }
}

/**
 * Edits the texts of a presentation the cloud AI made: they are read from the page's content
 * block, changed here, and sent back; the backend puts them in the page and republishes it at the
 * same link. The design of the page never changes.
 */
class PresentationEditor(
    private val scope: CoroutineScope,
    private val api: WebPresentationsApi,
    private val workspaceId: suspend () -> String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state = MutableStateFlow<PresentationEditState?>(null)

    /** Null while no presentation is being edited. */
    val state: StateFlow<PresentationEditState?> = _state.asStateFlow()

    private var loading: Job? = null

    fun open(presentationId: String, title: String) {
        loading?.cancel()
        _state.value = PresentationEditState(presentationId = presentationId, title = title)
        loading = scope.launch(dispatcher) {
            when (val result = api.content(workspaceId(), presentationId)) {
                is ResultData.Complete -> {
                    val slides = result.data?.toEditable().orEmpty()
                    updateIfOpen(presentationId) { it.copy(isLoading = false, slides = slides, original = slides) }
                }

                is ResultData.Error -> updateIfOpen(presentationId) {
                    it.copy(isLoading = false, slides = emptyList(), error = result.exception?.message ?: FAILED_LOAD)
                }

                else -> {}
            }
        }
    }

    fun setText(slideIndex: Int, fieldIndex: Int, text: String) {
        _state.update { state ->
            val slides = state?.slides ?: return@update state
            state.copy(
                slides = slides.mapIndexed { i, slide ->
                    if (i != slideIndex) {
                        slide
                    } else {
                        slide.copy(fields = slide.fields.mapIndexed { j, field -> if (j == fieldIndex) field.copy(text = text) else field })
                    }
                },
                updated = null,
            )
        }
    }

    /** Sends the texts; nothing happens without changes or while an update is on its way. */
    fun update() {
        val state = _state.value ?: return
        val slides = state.slides ?: return
        if (!state.hasChanges || state.isUpdating) return
        _state.value = state.copy(isUpdating = true, error = null, updated = null)

        scope.launch(dispatcher) {
            when (val result = api.updateContent(workspaceId(), state.presentationId, slides.toApi())) {
                is ResultData.Complete -> updateIfOpen(state.presentationId) {
                    // What was sent is the new original; edits made meanwhile stay as changes.
                    it.copy(isUpdating = false, original = slides, updated = result.data)
                }

                is ResultData.Error -> updateIfOpen(state.presentationId) {
                    it.copy(isUpdating = false, error = result.exception?.message ?: FAILED_UPDATE)
                }

                else -> {}
            }
        }
    }

    /** Leaves the screen; with unsent changes it asks first, unless [discard]. */
    fun close(discard: Boolean = false) {
        val state = _state.value ?: return
        if (state.hasChanges && !discard) {
            _state.value = state.copy(askDiscard = true)
            return
        }
        loading?.cancel()
        _state.value = null
    }

    fun keepEditing() {
        _state.update { it?.copy(askDiscard = false) }
    }

    fun clearError() {
        _state.update { it?.copy(error = null) }
    }

    private fun updateIfOpen(presentationId: String, change: (PresentationEditState) -> PresentationEditState) {
        _state.update { state -> if (state?.presentationId == presentationId) change(state) else state }
    }

    companion object {
        const val FAILED_LOAD = "The texts of the presentation could not be read. Please try again."
        const val FAILED_UPDATE = "The presentation could not be updated. Please try again."
    }
}

private fun WebPresentationContentApi.toEditable() =
    slides.map { slide -> EditableSlide(slide.id, slide.fields.map { EditableField(it.key, it.text) }) }

private fun List<EditableSlide>.toApi() = WebPresentationContentApi(
    map { slide ->
        io.writeopia.sdk.serialization.data.WebPresentationSlideApi(
            slide.id,
            slide.fields.map { io.writeopia.sdk.serialization.data.WebPresentationFieldApi(it.key, it.text) }
        )
    }
)
