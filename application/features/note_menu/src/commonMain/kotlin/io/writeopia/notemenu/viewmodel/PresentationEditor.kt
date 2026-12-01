package io.writeopia.notemenu.viewmodel

import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.request.EditWebPresentationSlidesRequest
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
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
    /** The dialog asking what the new slide says, open after a "+"; it goes after this slide (-1: first). */
    val addingAfter: Int? = null,
    /** The slide whose removal waits for a confirmation, after a "−". */
    val removing: Int? = null,
    /** While the AI adds or removes a slide: what it is doing (see `WebPresentationsApi.stageText`). */
    val slideChange: SlideChangeProgress? = null,
) {
    val isEditable: Boolean get() = !slides.isNullOrEmpty()
    val hasChanges: Boolean get() = slides != null && slides != original

    /** Nothing can be typed or sent while texts are sent or slides change. */
    val isBusy: Boolean get() = isUpdating || slideChange != null
}

/** A slide being added or removed by the AI: [adding] or removing, and the [stage] it is at. */
data class SlideChangeProgress(val adding: Boolean, val stage: String) {
    val text: String get() = (if (adding) "Adding the slide. " else "Removing the slide. ") + stage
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
    private var changingSlides: Job? = null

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
            if (state.isBusy) return@update state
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
        if (!state.hasChanges || state.isBusy) return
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

    /** The "+" after the slide [afterIndex] (-1: before the first): asks what the new slide says. */
    fun askAddSlide(afterIndex: Int) {
        _state.update { state -> if (state == null || state.isBusy) state else state.copy(addingAfter = afterIndex, removing = null) }
    }

    /** The "−" of the slide [index]: asks for a confirmation. */
    fun askRemoveSlide(index: Int) {
        _state.update { state ->
            if (state == null || state.isBusy || (state.slides?.size ?: 0) <= 1) state else state.copy(removing = index, addingAfter = null)
        }
    }

    fun cancelSlideChange() {
        _state.update { it?.copy(addingAfter = null, removing = null) }
    }

    /**
     * The AI adds a slide where [askAddSlide] said, saying [instruction] (blank: the AI chooses).
     * Texts typed and not sent are sent first, since the AI changes the page they are in.
     */
    fun addSlide(instruction: String) {
        val state = _state.value ?: return
        val after = state.addingAfter ?: return
        val slides = state.slides ?: return
        val afterId = if (after < 0) null else slides.getOrNull(after)?.id ?: return
        changeSlides(
            EditWebPresentationSlidesRequest(EditWebPresentationSlidesRequest.ADD, afterId, instruction.trim()),
            adding = true
        )
    }

    /** The AI removes the slide [askRemoveSlide] asked about. */
    fun removeSlide() {
        val state = _state.value ?: return
        val slide = state.removing?.let { state.slides?.getOrNull(it) } ?: return
        changeSlides(EditWebPresentationSlidesRequest(EditWebPresentationSlidesRequest.REMOVE, slide.id), adding = false)
    }

    private fun changeSlides(request: EditWebPresentationSlidesRequest, adding: Boolean) {
        val state = _state.value ?: return
        val slides = state.slides ?: return
        if (state.isBusy) return
        val id = state.presentationId
        _state.value = state.copy(
            addingAfter = null,
            removing = null,
            error = null,
            updated = null,
            slideChange = SlideChangeProgress(adding, WebPresentationsApi.stageText(WebPresentationJobStatus.QUEUED)),
        )

        changingSlides = scope.launch(dispatcher) {
            val workspace = workspaceId()
            if (state.hasChanges) {
                val sent = api.updateContent(workspace, id, slides.toApi())
                if (sent is ResultData.Error) {
                    updateIfOpen(id) { it.copy(slideChange = null, error = sent.exception?.message ?: FAILED_UPDATE) }
                    return@launch
                }
                updateIfOpen(id) { it.copy(original = slides) }
            }

            val result = api.editSlides(workspace, id, request) { status ->
                updateIfOpen(id) { it.copy(slideChange = it.slideChange?.copy(stage = WebPresentationsApi.stageText(status))) }
            }
            when (result) {
                is ResultData.Complete -> {
                    // The page changed: its texts are read again, as the AI left them.
                    when (val content = api.content(workspace, id)) {
                        is ResultData.Complete -> {
                            val edited = content.data?.toEditable().orEmpty()
                            updateIfOpen(id) {
                                it.copy(slideChange = null, slides = edited, original = edited, updated = result.data)
                            }
                        }

                        else -> updateIfOpen(id) {
                            it.copy(slideChange = null, slides = emptyList(), original = emptyList(), error = FAILED_LOAD)
                        }
                    }
                }

                is ResultData.Error -> updateIfOpen(id) {
                    it.copy(slideChange = null, error = result.exception?.message ?: FAILED_SLIDES)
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
        // The backend goes on with a slide change; the next opening shows it once it is done.
        changingSlides?.cancel()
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
        const val FAILED_SLIDES = "The slides could not be changed. Please try again."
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
