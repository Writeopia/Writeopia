package io.writeopia.workspaceassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.aiinterview.InterviewFlow
import io.writeopia.aiinterview.InterviewProgress
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewStep
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the assistant screen shows. */
sealed interface WorkspaceAssistantUiState {
    /** The saved interview is being read. */
    data object Loading : WorkspaceAssistantUiState

    /** "Hi, let's create your workspace": Create or Skip. */
    data object Welcome : WorkspaceAssistantUiState

    /** A question waiting for an answer; [number] counts from 1. */
    data class Asking(val question: InterviewQuestion, val number: Int) : WorkspaceAssistantUiState

    /** The AI is deciding what comes next. */
    data object Thinking : WorkspaceAssistantUiState

    /** The AI could not answer: try again or skip. */
    data object Failed : WorkspaceAssistantUiState

    /** The workspace the AI proposes (its folders and templates), to name and create. */
    data class Proposal(
        val structure: WorkspaceStructure,
        val suggestedName: String,
        val creating: Boolean = false,
        val createFailed: Boolean = false,
    ) : WorkspaceAssistantUiState
}

/** How the person left the assistant. */
enum class WorkspaceAssistantExit { SKIPPED, CREATED }

/** What the workspace interview concludes with: the structure and the name the AI suggested. */
data class WorkspaceProposal(val structure: WorkspaceStructure, val workspaceName: String?)

/**
 * The workspace interview. The questions run through the shared [InterviewFlow]: the first one is
 * the app's own (translated, no wait), every answer is saved, then the cloud AI asks the next
 * question or sums up. Everything is saved on the device after each change, so an interview left
 * half way resumes where it was. The AI ends with the workspace it proposes; [createWorkspace]
 * makes it with that structure.
 */
class WorkspaceAssistantViewModel(
    private val repository: WorkspaceInterviewRepository,
    private val api: WorkspaceInterviewApi,
    private val userId: suspend () -> String,
    private val createWorkspace: suspend (name: String, structure: WorkspaceStructure) -> ResultData<Unit>,
    private val languageTags: () -> List<String>,
    private val now: () -> Long,
) : ViewModel() {

    private val _state = MutableStateFlow<WorkspaceAssistantUiState>(WorkspaceAssistantUiState.Loading)
    val state: StateFlow<WorkspaceAssistantUiState> = _state.asStateFlow()

    private val _exit = MutableStateFlow<WorkspaceAssistantExit?>(null)
    val exit: StateFlow<WorkspaceAssistantExit?> = _exit.asStateFlow()

    private var interview = WorkspaceInterviewState()
    private val saveMutex = Mutex()

    private val flow = InterviewFlow<WorkspaceProposal>(
        scope = viewModelScope,
        next = ::nextTurn,
        onStep = ::show,
        onProgress = { progress ->
            update(
                interview.copy(
                    answers = progress.answers,
                    pendingQuestion = progress.pendingQuestion,
                    structure = progress.result?.structure,
                    workspaceName = progress.result?.workspaceName,
                )
            )
        },
        maxAnswerLength = MAX_ANSWER_LENGTH,
    )

    init {
        viewModelScope.launch {
            val saved = repository.load(userId())
            if (saved != null && saved.status == InterviewStatus.IN_PROGRESS) {
                interview = saved
                flow.resume(saved.progress())
            } else {
                _state.value = WorkspaceAssistantUiState.Welcome
            }
        }
    }

    /** "Create": the interview begins with [firstQuestion]. */
    fun start(firstQuestion: InterviewQuestion) {
        if (_state.value != WorkspaceAssistantUiState.Welcome) return
        interview = WorkspaceInterviewState()
        flow.start(firstQuestion)
    }

    /** "Skip": no interview; the person names the workspace themselves. */
    fun skip() {
        flow.cancel()
        update(WorkspaceInterviewState(status = InterviewStatus.SKIPPED))
        _exit.value = WorkspaceAssistantExit.SKIPPED
    }

    /** "Start over" from the proposal: the interview begins again. */
    fun startOver() {
        interview = WorkspaceInterviewState()
        flow.reset()
    }

    /** An option, or the text the person wrote in the free-text option. */
    fun answer(text: String) = flow.answer(text)

    fun retry() = flow.retry()

    /** Takes the folder at [path] (see [withoutFolder]) out of the proposal, and saves it. */
    fun removeFolder(path: List<Int>) = editProposal { it.withoutFolder(path) }

    /** Takes the document at [index] of the folder at [folderPath] out of the proposal, and saves it. */
    fun removeDocument(folderPath: List<Int>, index: Int) = editProposal { it.withoutDocument(folderPath, index) }

    private fun editProposal(edit: (WorkspaceStructure) -> WorkspaceStructure) {
        val proposal = _state.value as? WorkspaceAssistantUiState.Proposal ?: return
        if (proposal.creating) return
        val structure = edit(proposal.structure)
        if (structure == proposal.structure) return

        flow.updateResult(WorkspaceProposal(structure, interview.workspaceName))
    }

    /** Creates the workspace named [name] (3 to 30 characters, checked by the screen). */
    fun create(name: String) {
        val proposal = _state.value as? WorkspaceAssistantUiState.Proposal ?: return
        if (proposal.creating) return
        val trimmed = name.trim()
        _state.value = proposal.copy(creating = true, createFailed = false)

        viewModelScope.launch {
            when (createWorkspace(trimmed, proposal.structure)) {
                is ResultData.Complete -> {
                    update(interview.copy(status = InterviewStatus.COMPLETED, workspaceName = trimmed))
                    _exit.value = WorkspaceAssistantExit.CREATED
                }

                else -> _state.value = proposal.copy(creating = false, createFailed = true)
            }
        }
    }

    private suspend fun nextTurn(answers: List<InterviewAnswer>): ResultData<InterviewTurn<WorkspaceProposal>> =
        when (val result = api.next(answers, languageTags())) {
            is ResultData.Complete -> {
                val response = result.data
                val structure = response.structure
                val question = response.question
                when {
                    structure != null -> ResultData.Complete(
                        InterviewTurn.Conclusion(WorkspaceProposal(structure, response.workspaceName))
                    )

                    question != null -> ResultData.Complete(InterviewTurn.Question(InterviewQuestion(question, response.options)))
                    else -> ResultData.Error()
                }
            }

            is ResultData.Error -> ResultData.Error(result.exception)
            else -> ResultData.Error()
        }

    private fun show(step: InterviewStep<WorkspaceProposal>) {
        _state.value = when (step) {
            InterviewStep.Idle -> WorkspaceAssistantUiState.Welcome
            is InterviewStep.Asking -> WorkspaceAssistantUiState.Asking(step.question, step.number)
            InterviewStep.Thinking -> WorkspaceAssistantUiState.Thinking
            InterviewStep.Failed -> WorkspaceAssistantUiState.Failed
            is InterviewStep.Concluded -> {
                val current = _state.value as? WorkspaceAssistantUiState.Proposal
                current?.copy(structure = step.result.structure)
                    ?: WorkspaceAssistantUiState.Proposal(
                        structure = step.result.structure,
                        suggestedName = step.result.workspaceName.orEmpty(),
                    )
            }
        }
    }

    private fun WorkspaceInterviewState.progress() = InterviewProgress(
        answers = answers,
        pendingQuestion = pendingQuestion,
        result = structure?.let { WorkspaceProposal(it, workspaceName) },
    )

    /**
     * Keeps [state] as the interview and saves it on the device. Saves run one at a time and each
     * writes the interview as it is then, so the last one written is always the newest.
     */
    private fun update(state: WorkspaceInterviewState) {
        interview = state.copy(updatedAt = now())
        viewModelScope.launch {
            saveMutex.withLock { repository.save(userId(), interview) }
        }
    }

    companion object {
        /** What the backend takes for one answer (WorkspaceInterviewPrompt.MAX_TEXT_LENGTH). */
        const val MAX_ANSWER_LENGTH = InterviewFlow.MAX_ANSWER_LENGTH

        const val MIN_NAME_LENGTH = 3
        const val MAX_NAME_LENGTH = 30

        fun isValidName(name: String): Boolean = name.trim().length in MIN_NAME_LENGTH..MAX_NAME_LENGTH
    }
}
