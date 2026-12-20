package io.writeopia.workspaceassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.Job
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

/**
 * The workspace interview. The first question is the app's own (translated, no wait); every
 * answer is saved, then the cloud AI asks the next question or sums up. Everything is saved on the
 * device after each change, so an interview left half way resumes where it was. The AI ends with
 * the workspace it proposes; [createWorkspace] makes it with that structure.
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
    private var askJob: Job? = null
    private val saveMutex = Mutex()

    init {
        viewModelScope.launch {
            val saved = repository.load(userId())
            if (saved != null && saved.status == InterviewStatus.IN_PROGRESS) {
                interview = saved
                resume()
            } else {
                _state.value = WorkspaceAssistantUiState.Welcome
            }
        }
    }

    /** "Create": the interview begins with [firstQuestion]. */
    fun start(firstQuestion: InterviewQuestion) {
        if (_state.value != WorkspaceAssistantUiState.Welcome) return
        update(WorkspaceInterviewState(pendingQuestion = firstQuestion))
        resume()
    }

    /** "Skip": no interview; the person names the workspace themselves. */
    fun skip() {
        askJob?.cancel()
        update(WorkspaceInterviewState(status = InterviewStatus.SKIPPED))
        _exit.value = WorkspaceAssistantExit.SKIPPED
    }

    /** "Start over" from the proposal: the interview begins again. */
    fun startOver() {
        askJob?.cancel()
        update(WorkspaceInterviewState())
        _state.value = WorkspaceAssistantUiState.Welcome
    }

    /** An option, or the text the person wrote in the free-text option. */
    fun answer(text: String) {
        val question = interview.pendingQuestion ?: return
        val answer = text.trim()
        // Longer answers are refused by the backend: kept out so they can't block the interview.
        if (answer.isEmpty() || answer.length > MAX_ANSWER_LENGTH) return
        if (_state.value !is WorkspaceAssistantUiState.Asking) return

        update(
            interview.copy(
                answers = interview.answers + InterviewAnswer(question.text, answer),
                pendingQuestion = null,
            )
        )
        askNext()
    }

    fun retry() {
        if (_state.value == WorkspaceAssistantUiState.Failed) askNext()
    }

    /** Takes the folder at [path] (see [withoutFolder]) out of the proposal, and saves it. */
    fun removeFolder(path: List<Int>) = editProposal { it.withoutFolder(path) }

    /** Takes the document at [index] of the folder at [folderPath] out of the proposal, and saves it. */
    fun removeDocument(folderPath: List<Int>, index: Int) = editProposal { it.withoutDocument(folderPath, index) }

    private fun editProposal(edit: (WorkspaceStructure) -> WorkspaceStructure) {
        val proposal = _state.value as? WorkspaceAssistantUiState.Proposal ?: return
        if (proposal.creating) return
        val structure = edit(proposal.structure)
        if (structure == proposal.structure) return

        update(interview.copy(structure = structure))
        _state.value = proposal.copy(structure = structure)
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

    private fun resume() {
        val pending = interview.pendingQuestion
        val structure = interview.structure
        _state.value = when {
            pending != null -> WorkspaceAssistantUiState.Asking(pending, interview.answers.size + 1)
            structure != null -> proposalState(structure)
            interview.answers.isNotEmpty() -> {
                askNext()
                return
            }
            else -> WorkspaceAssistantUiState.Welcome
        }
    }

    private fun askNext() {
        askJob?.cancel()
        _state.value = WorkspaceAssistantUiState.Thinking
        askJob = viewModelScope.launch {
            when (val result = api.next(interview.answers, languageTags())) {
                is ResultData.Complete -> {
                    val response = result.data
                    val structure = response.structure
                    val question = response.question
                    if (structure != null) {
                        update(interview.copy(structure = structure, workspaceName = response.workspaceName))
                        _state.value = proposalState(structure)
                    } else if (question != null) {
                        val next = InterviewQuestion(question, response.options)
                        update(interview.copy(pendingQuestion = next))
                        _state.value = WorkspaceAssistantUiState.Asking(next, interview.answers.size + 1)
                    } else {
                        _state.value = WorkspaceAssistantUiState.Failed
                    }
                }

                else -> _state.value = WorkspaceAssistantUiState.Failed
            }
        }
    }

    private fun proposalState(structure: WorkspaceStructure) = WorkspaceAssistantUiState.Proposal(
        structure = structure,
        suggestedName = interview.workspaceName.orEmpty(),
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
        const val MAX_ANSWER_LENGTH = 2_000

        const val MIN_NAME_LENGTH = 3
        const val MAX_NAME_LENGTH = 30

        fun isValidName(name: String): Boolean = name.trim().length in MIN_NAME_LENGTH..MAX_NAME_LENGTH
    }
}
