package io.writeopia.presentationassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.aiinterview.InterviewFlow
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewStep
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.core.presentations.api.WebPresentationException
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The presentation the interview concluded with: its title and what it covers. */
data class PresentationBrief(val title: String, val brief: String)

/** A presentation made: its title and its public link. */
data class MadePresentation(val title: String, val url: String)

/** What the presentation assistant shows. */
sealed interface PresentationAssistantUiState {
    /** Before the first question is set ([PresentationAssistantViewModel.start]). */
    data object Idle : PresentationAssistantUiState

    /** A question waiting for an answer; the first one has no options, only the text box. */
    data class Asking(val question: InterviewQuestion, val number: Int) : PresentationAssistantUiState

    /** The AI is deciding what comes next. */
    data object Thinking : PresentationAssistantUiState

    /** The AI could not answer; [message] is the backend's reason when it gave one. */
    data class Failed(val message: String?) : PresentationAssistantUiState

    /** The presentation the AI will make, to check and create. */
    data class Ready(val brief: PresentationBrief) : PresentationAssistantUiState

    /** The cloud AI is making it; [stage] is the job's status (`WebPresentationsApi.stageText`). */
    data class Generating(val brief: PresentationBrief, val stage: String?) : PresentationAssistantUiState

    /** It could not be made: [message] says why. */
    data class GenerationFailed(val brief: PresentationBrief, val message: String?) : PresentationAssistantUiState

    data class Done(val presentation: MadePresentation) : PresentationAssistantUiState
}

/**
 * The presentation assistant. The questions run through the shared [InterviewFlow]: the first is
 * the app's own, "How would you like your presentation? Explain it to me.", answered in a text
 * box; then the cloud AI asks what it still needs, with options, and ends with the brief. The
 * person can change the title and the brief, then [create] makes the presentation through
 * [generate] (the job of the documents service). The interview is kept in memory only: leaving
 * drops it. The generation runs as a task of [aiTaskManager], like the editor's Presentation
 * button, so closing the assistant doesn't stop following it: the AI tasks indicator (desktop) or
 * the notification (Android) tells how it goes, and the card shows in the documents menu once
 * the page is published.
 */
class PresentationAssistantViewModel(
    private val api: PresentationInterviewApi,
    private val generate: suspend (
        title: String,
        brief: String,
        onStage: (String) -> Unit
    ) -> ResultData<MadePresentation>,
    private val languageTags: () -> List<String>,
    private val aiTaskManager: AiTaskManager = AiTaskManager.singleton(),
) : ViewModel() {

    private val _state = MutableStateFlow<PresentationAssistantUiState>(PresentationAssistantUiState.Idle)
    val state: StateFlow<PresentationAssistantUiState> = _state.asStateFlow()

    private var lastError: String? = null
    private var generationTaskId: String? = null

    private val flow = InterviewFlow<PresentationBrief>(
        scope = viewModelScope,
        next = ::nextTurn,
        onStep = ::show,
    )

    /** Shows [firstQuestion] (translated by the screen), once. */
    fun start(firstQuestion: InterviewQuestion) {
        if (_state.value != PresentationAssistantUiState.Idle) return
        flow.start(firstQuestion)
    }

    /** An option, or the text the person wrote. */
    fun answer(text: String) = flow.answer(text)

    fun retry() = flow.retry()

    /** "Start over": back to the first question, [firstQuestion]. */
    fun startOver(firstQuestion: InterviewQuestion) {
        generationTaskId?.let(aiTaskManager::cancelTask)
        generationTaskId = null
        flow.start(firstQuestion)
    }

    /** Makes the presentation of [title] and [brief] (both checked by the screen). */
    fun create(title: String, brief: String) {
        val current = _state.value
        if (current !is PresentationAssistantUiState.Ready && current !is PresentationAssistantUiState.GenerationFailed) return
        val edited = PresentationBrief(title.trim(), brief.trim())
        if (!isValid(edited.title, edited.brief)) return

        _state.value = PresentationAssistantUiState.Generating(edited, stage = null)
        val taskId = "presentation-assistant-${GenerateId.generate()}"
        generationTaskId = taskId

        // Runs in the task manager's scope, not this view model's: it keeps going once the
        // assistant is closed. The states it sets then reach no one, which is fine.
        aiTaskManager.enqueueTask(
            id = taskId,
            type = AiTaskType.PRESENTATION,
            description = GENERATION_DESCRIPTION,
            // The backend makes it: no reason to hold up the other AI tasks for minutes.
            exclusive = false,
        ) {
            val result = generate(edited.title, edited.brief) { stage ->
                aiTaskManager.updateTaskDescription(taskId, "$GENERATION_DESCRIPTION: ${WebPresentationsApi.stageText(stage)}")
                val generating = _state.value as? PresentationAssistantUiState.Generating
                if (generating != null) _state.value = generating.copy(stage = stage)
            }
            if (generationTaskId != taskId) return@enqueueTask Result.success(Unit)
            when (result) {
                is ResultData.Complete -> {
                    _state.value = PresentationAssistantUiState.Done(result.data)
                    Result.success(Unit)
                }

                is ResultData.Error -> {
                    val message = result.exception?.message
                    _state.value = PresentationAssistantUiState.GenerationFailed(edited, message)
                    Result.failure(WebPresentationException(message?.takeIf { it.isNotBlank() } ?: GENERIC_ERROR))
                }

                else -> {
                    _state.value = PresentationAssistantUiState.GenerationFailed(edited, null)
                    Result.failure(WebPresentationException(GENERIC_ERROR))
                }
            }
        }

        // Cancelled from the AI tasks indicator: the task ends without a result.
        viewModelScope.launch {
            aiTaskManager.tasks.first { tasks ->
                tasks.none { it.id == taskId && (it.status == AiTaskStatus.QUEUED || it.status == AiTaskStatus.RUNNING) }
            }
            if (generationTaskId == taskId && _state.value is PresentationAssistantUiState.Generating) {
                _state.value = PresentationAssistantUiState.GenerationFailed(edited, null)
            }
        }
    }

    private suspend fun nextTurn(answers: List<InterviewAnswer>): ResultData<InterviewTurn<PresentationBrief>> {
        lastError = null
        return when (val result = api.next(answers, languageTags())) {
            is ResultData.Complete -> {
                val response = result.data
                val brief = response.brief
                val question = response.question
                when {
                    brief != null -> ResultData.Complete(
                        InterviewTurn.Conclusion(PresentationBrief(response.title.orEmpty(), brief))
                    )

                    question != null -> ResultData.Complete(InterviewTurn.Question(InterviewQuestion(question, response.options)))
                    else -> ResultData.Error()
                }
            }

            is ResultData.Error -> {
                lastError = (result.exception as? PresentationInterviewException)?.message
                ResultData.Error(result.exception)
            }

            else -> ResultData.Error()
        }
    }

    private fun show(step: InterviewStep<PresentationBrief>) {
        _state.value = when (step) {
            InterviewStep.Idle -> PresentationAssistantUiState.Idle
            is InterviewStep.Asking -> PresentationAssistantUiState.Asking(step.question, step.number)
            InterviewStep.Thinking -> PresentationAssistantUiState.Thinking
            InterviewStep.Failed -> PresentationAssistantUiState.Failed(lastError)
            is InterviewStep.Concluded -> PresentationAssistantUiState.Ready(step.result)
        }
    }

    companion object {
        const val MAX_TITLE_LENGTH = 80
        const val MAX_BRIEF_LENGTH = 4_000
        private const val GENERATION_DESCRIPTION = "Creating a presentation"
        private const val GENERIC_ERROR = "Something went wrong. Please try again."

        /**
         * What a field keeps of [text]: all of it while its trimmed length fits in [max] (the
         * limit [isValid] checks), so spaces around a pasted text don't cost its last characters.
         */
        fun limited(text: String, max: Int): String =
            if (text.trim().length <= max) text else text.trimStart().take(max)

        fun isValid(title: String, brief: String): Boolean =
            title.trim().length in 1..MAX_TITLE_LENGTH && brief.trim().length in 1..MAX_BRIEF_LENGTH
    }
}
