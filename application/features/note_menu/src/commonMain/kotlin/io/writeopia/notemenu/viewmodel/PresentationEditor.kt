package io.writeopia.notemenu.viewmodel

import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi
import io.writeopia.sdk.serialization.request.EditedSlideApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

/** The edit screen of a presentation: its slides as the person is leaving them, and how the update goes. */
data class PresentationEditState(
    val presentationId: String,
    val title: String,
    val isLoading: Boolean = true,
    /** Null until loaded; empty when the page has no texts to edit (made by Claude Code). */
    val slides: List<EditableSlide>? = null,
    val original: List<EditableSlide>? = null,
    /** While "Update" runs: what it is doing, shown in a dialog. */
    val progress: String? = null,
    val error: String? = null,
    /** The presentation as republished by the last update, to open it. */
    val updated: WebPresentation? = null,
    val askDiscard: Boolean = false,
    /** The box to describe a new slide, open after a "+": the slide goes after this one (-1: first). */
    val addingAfter: Int? = null,
    /** The AI is changing the slides (an AI task): nothing can be edited until it is done. */
    val aiWorking: Boolean = false,
) {
    val isEditable: Boolean get() = !original.isNullOrEmpty()
    val hasChanges: Boolean get() = slides != null && slides != original
    val isUpdating: Boolean get() = progress != null || aiWorking

    /** Slides added or removed: the AI changes the page. Otherwise only texts, put in without the AI. */
    val changesSlides: Boolean get() = slides?.map { it.id } != original?.map { it.id }
}

/**
 * One slide of the edit screen. A slide of the presentation has its [fields]; a slide the person
 * added has none yet, only its [instruction] (how it should look), and the AI writes it on "Update".
 */
data class EditableSlide(val id: String, val fields: List<EditableField>, val instruction: String? = null) {
    val isNew: Boolean get() = instruction != null
}

data class EditableField(val key: String, val text: String) {
    /** `title` → "Title", `point1` → "Point 1", `sub_title` → "Sub title". */
    val label: String
        get() = key.replace('_', ' ').replace('-', ' ')
            .replace(Regex("(?<=[a-z])(?=[A-Z])|(?<=[A-Za-z])(?=[0-9])"), " ")
            .lowercase()
            .replaceFirstChar { it.uppercase() }
}

/**
 * Edits a presentation the cloud AI made: its texts, and its slides (added with a description of
 * how they should look, or removed). Everything stays on the screen until "Update", which sends it
 * all at once: texts alone go into the page without the AI, while the screen waits a moment; with
 * slides added or removed, the AI changes the page as a task of [aiTaskManager] (shown in the AI
 * tasks, the person goes on working) and the backend checks it before republishing it at the same
 * link. A presentation opened while its task runs can't be edited until the task ends.
 */
class PresentationEditor(
    private val scope: CoroutineScope,
    private val api: WebPresentationsApi,
    private val workspaceId: suspend () -> String,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val aiTaskManager: AiTaskManager = AiTaskManager.singleton(),
) {
    private val _state = MutableStateFlow<PresentationEditState?>(null)

    /** Null while no presentation is being edited. */
    val state: StateFlow<PresentationEditState?> = _state.asStateFlow()

    /** Where to open a presentation: its public link, or a temporary one while it is private. */
    suspend fun link(id: String, publicUrl: String): ResultData<String> = api.link(workspaceId(), id, publicUrl)

    private var loading: Job? = null
    private var updating: Job? = null
    private var newSlides = 0

    fun open(presentationId: String, title: String) {
        loading?.cancel()
        updating?.cancel()
        val working = isChangingSlides(presentationId)
        _state.value = PresentationEditState(presentationId = presentationId, title = title, aiWorking = working)
        loading = scope.launch(dispatcher) {
            // The page is read once the AI is done with it.
            if (working) {
                aiTaskManager.tasks.first { !isChangingSlides(presentationId) }
                updateIfOpen(presentationId) { it.copy(aiWorking = false) }
            }
            when (val result = api.content(workspaceId(), presentationId)) {
                is ResultData.Complete -> {
                    val slides = result.data?.toEditable().orEmpty()
                    updateIfOpen(presentationId) { it.copy(isLoading = false, slides = slides, original = slides) }
                }

                is ResultData.Error -> updateIfOpen(presentationId) {
                    it.copy(
                        isLoading = false,
                        slides = emptyList(),
                        original = emptyList(),
                        error =
                            result.exception?.message ?: FAILED_LOAD
                    )
                }

                else -> {}
            }
        }
    }

    fun setText(slideIndex: Int, fieldIndex: Int, text: String) {
        changeSlide(slideIndex) { slide ->
            slide.copy(fields = slide.fields.mapIndexed { j, field -> if (j == fieldIndex) field.copy(text = text) else field })
        }
    }

    /** How the new slide at [slideIndex] should look. */
    fun setInstruction(slideIndex: Int, instruction: String) {
        changeSlide(slideIndex) { slide -> if (slide.isNew) slide.copy(instruction = instruction.take(MAX_INSTRUCTION_LENGTH)) else slide }
    }

    /** The "+" after the slide [afterIndex] (-1: before the first): opens the box to describe the new slide. */
    fun askAddSlide(afterIndex: Int) {
        _state.update { state -> if (state == null || state.isUpdating) state else state.copy(addingAfter = afterIndex) }
    }

    fun cancelAddSlide() {
        _state.update { it?.copy(addingAfter = null) }
    }

    /** "Add slide" in the box: a new slide joins the list where the "+" was; the AI writes it on "Update". */
    fun addSlide(instruction: String) {
        _state.update { state ->
            val slides = state?.slides ?: return@update state
            val after = state.addingAfter ?: return@update state
            if (state.isUpdating || slides.size >= MAX_SLIDES) return@update state
            val slide = EditableSlide(id = "$NEW_PREFIX${++newSlides}", fields = emptyList(), instruction = instruction.trim())
            val at = (after + 1).coerceIn(0, slides.size)
            state.copy(slides = slides.take(at) + slide + slides.drop(at), addingAfter = null, updated = null)
        }
    }

    /** The "−": the slide leaves the list; the AI takes it out of the page on "Update". The last one stays. */
    fun removeSlide(index: Int) {
        _state.update { state ->
            val slides = state?.slides ?: return@update state
            if (state.isUpdating || slides.size <= 1 || index !in slides.indices) return@update state
            val adding = state.addingAfter?.let { after -> if (after >= index) after - 1 else after }
            state.copy(slides = slides.filterIndexed { i, _ -> i != index }, addingAfter = adding, updated = null)
        }
    }

    /** Sends every change at once; nothing happens without changes or while an update is on its way. */
    fun update() {
        val state = _state.value ?: return
        val slides = state.slides ?: return
        if (!state.hasChanges || state.isUpdating) return
        val id = state.presentationId
        if (state.changesSlides) {
            changeSlidesInBackground(id, state.title, slides.toEdited())
            // Sent: the screen closes and the person goes on; the AI tasks show how it goes.
            loading?.cancel()
            _state.value = null
            return
        }
        _state.value = state.copy(progress = UPDATING_TEXTS, error = null, updated = null, addingAfter = null)

        updating = scope.launch(dispatcher) {
            when (val result = api.updateContent(workspaceId(), id, slides.toApi())) {
                // What was sent is the new original; edits made meanwhile stay as changes.
                is ResultData.Complete -> updateIfOpen(id) { it.copy(progress = null, original = slides, updated = result.data) }
                is ResultData.Error -> updateIfOpen(id) { it.copy(progress = null, error = result.exception?.message ?: FAILED_UPDATE) }
                else -> {}
            }
        }
    }

    /**
     * The AI changes the slides as an AI task: the list says what it is doing, and its error when
     * it fails. Once done, the menu reads the presentations again (`WebPresentationsApi.changes`).
     */
    private fun changeSlidesInBackground(presentationId: String, title: String, slides: List<EditedSlideApi>) {
        val taskId = "$TASK_PREFIX$presentationId-${Random.nextLong().toULong()}"
        val name = title.ifBlank { "the presentation" }
        val description = "Changing the slides of $name"
        aiTaskManager.enqueueTask(
            id = taskId,
            type = AiTaskType.PRESENTATION,
            description = description,
            // The backend changes it: no reason to hold up the other AI tasks for minutes.
            exclusive = false
        ) {
            val result = api.editSlides(workspaceId(), presentationId, slides) { status ->
                aiTaskManager.updateTaskDescription(taskId, "$description: ${WebPresentationsApi.stageText(status)}")
            }
            aiTaskManager.updateTaskDescription(taskId, description)
            when (result) {
                is ResultData.Error -> Result.failure(
                    IllegalStateException(result.exception?.message?.takeIf { it.isNotBlank() } ?: FAILED_UPDATE)
                )

                else -> Result.success(Unit)
            }
        }
    }

    /** Whether an AI task is changing the slides of [presentationId] (queued or running). */
    private fun isChangingSlides(presentationId: String): Boolean =
        aiTaskManager.tasks.value.any { task ->
            task.id.startsWith("$TASK_PREFIX$presentationId-") &&
                (task.status == AiTaskStatus.QUEUED || task.status == AiTaskStatus.RUNNING)
        }

    /** Leaves the screen; with unsent changes it asks first, unless [discard]. */
    fun close(discard: Boolean = false) {
        val state = _state.value ?: return
        if (state.hasChanges && !discard) {
            _state.value = state.copy(askDiscard = true)
            return
        }
        loading?.cancel()
        // The backend goes on with a change of the slides; the next opening shows it once it is done.
        updating?.cancel()
        _state.value = null
    }

    fun keepEditing() {
        _state.update { it?.copy(askDiscard = false) }
    }

    fun clearError() {
        _state.update { it?.copy(error = null) }
    }

    private fun changeSlide(index: Int, change: (EditableSlide) -> EditableSlide) {
        _state.update { state ->
            val slides = state?.slides ?: return@update state
            if (state.isUpdating) return@update state
            state.copy(slides = slides.mapIndexed { i, slide -> if (i == index) change(slide) else slide }, updated = null)
        }
    }

    private fun updateIfOpen(presentationId: String, change: (PresentationEditState) -> PresentationEditState) {
        _state.update { state -> if (state?.presentationId == presentationId) change(state) else state }
    }

    companion object {
        const val FAILED_LOAD = "The texts of the presentation could not be read. Please try again."
        const val FAILED_UPDATE = "The presentation could not be updated. Please try again."

        /** What the screen says while the AI task changes the slides of the presentation opened. */
        const val AI_WORKING = "The AI is changing the slides of this presentation (see the AI tasks). " +
            "You can edit it again once it is done."
        const val UPDATING_TEXTS = "Updating the texts…"

        /** The backend's limits (`SlideChanges.MAX_INSTRUCTION_LENGTH`, `PresentationContent.MAX_SLIDES`). */
        const val MAX_INSTRUCTION_LENGTH = 1_000
        const val MAX_SLIDES = 40

        private const val NEW_PREFIX = "new-"
        private const val TASK_PREFIX = "presentation-slides-"
    }
}

private fun WebPresentationContentApi.toEditable() =
    slides.map { slide -> EditableSlide(slide.id, slide.fields.map { EditableField(it.key, it.text) }) }

private fun List<EditableSlide>.toApi() = WebPresentationContentApi(
    map { slide -> WebPresentationSlideApi(slide.id, slide.fields.map { WebPresentationFieldApi(it.key, it.text) }) }
)

/** The slides as the backend takes them: kept ones by id with their texts, new ones by how they should look. */
private fun List<EditableSlide>.toEdited() = map { slide ->
    if (slide.isNew) {
        EditedSlideApi(instruction = slide.instruction)
    } else {
        EditedSlideApi(slide.id, slide.fields.map { WebPresentationFieldApi(it.key, it.text) })
    }
}
