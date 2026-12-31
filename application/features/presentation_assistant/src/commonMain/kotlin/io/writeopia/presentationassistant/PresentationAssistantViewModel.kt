package io.writeopia.presentationassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.aiinterview.InterviewFlow
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewStep
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import io.writeopia.localpresentations.LocalAiStatus
import io.writeopia.localpresentations.LocalInterviewAnswer
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.PresentationRequest
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The presentation the interview concluded with: its title and what it covers. */
data class PresentationBrief(val title: String, val brief: String)

/** A job the backend took: followed by the [PresentationJobFollower] from here on. */
data class StartedJob(val workspaceId: String, val jobId: String)

/** A presentation made: its title and its public link. */
data class MadePresentation(
    val id: String,
    val title: String,
    val url: String,
    /** Made by the local AI: it lives on this computer, and its browser opened it already. */
    val isLocal: Boolean = false,
)

/** Which AI makes a presentation. */
enum class PresentationAi {
    /** The AI of the workspace, online. */
    CLOUD,

    /** The model running on this computer (Ollama). */
    LOCAL,
}

/** The AI in use and the ones to choose from. */
data class PresentationAiChoice(
    val options: List<PresentationAi>,
    val selected: PresentationAi,
    val localAi: LocalAiStatus,
) {
    /** The local AI was chosen, and can't be asked: it isn't set up, or is refused. */
    val needsSetup: Boolean get() = selected == PresentationAi.LOCAL && localAi !is LocalAiStatus.Ready

    /** Where what the person writes is sent, when the local AI chosen is on another computer. */
    val otherComputer: String?
        get() = (localAi as? LocalAiStatus.Ready)?.otherComputer.takeIf { selected == PresentationAi.LOCAL }
}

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
 * [startJob] (the job of the documents service). The interview is kept in memory only: leaving
 * drops it. The job is followed by [follower] (WorkManager on Android, an AI task elsewhere), not
 * by this view model, so "Do in background" (closing the assistant) doesn't stop it: its
 * notification or the AI tasks indicator tells how it goes, and the card is kept in the local
 * database once the page is published. The screen only listens.
 *
 * On the desktop the model running on the computer can make it instead ([aiChoice]), the only way
 * in the private space: the same questions, asked by that model, and a presentation kept by
 * [LocalPresentations] that the browser shows while its slides are written.
 */
class PresentationAssistantViewModel(
    private val api: PresentationInterviewApi,
    /** The workspace selected now (null when none). */
    private val currentWorkspace: suspend () -> String?,
    /** Starts the job in the workspace given: the one the assistant was opened in. */
    private val startJob: suspend (workspaceId: String, title: String, brief: String) -> ResultData<StartedJob>,
    private val follower: PresentationJobFollower,
    private val languageTags: () -> List<String>,
    /** Where to open a presentation of a workspace, given its id and its public link (empty while private). */
    private val link: suspend (workspaceId: String, id: String, publicUrl: String) -> ResultData<String> =
        { _, _, publicUrl -> ResultData.Complete(publicUrl) },
    /**
     * Where the job is started: outlives this view model, so a job started just before the
     * assistant closes is still handed to [follower].
     */
    private val handOffScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    /** The presentations of the local AI in a workspace; null where there is no local AI. */
    private val localPresentations: (workspaceId: String) -> LocalPresentations? = { null },
    /** Whether the cloud AI can make one: a session in an online workspace. */
    private val isCloudReady: suspend () -> Boolean = { true },
    /** Whether the person picked the local AI in the settings. */
    private val prefersLocal: suspend () -> Boolean = { false },
    /** Where a local presentation goes. */
    private val folderId: String = LocalPresentations.ROOT_FOLDER,
) : ViewModel() {

    private val _state = MutableStateFlow<PresentationAssistantUiState>(PresentationAssistantUiState.Idle)
    val state: StateFlow<PresentationAssistantUiState> = _state.asStateFlow()

    private var lastError: String? = null
    private var generation: Job? = null

    /** The job of the last Create, if the backend took it; guarded by [ownership]. */
    private var run: Run? = null
    private val ownership = Mutex()

    private class Run {
        var job: StartedJob? = null
        var cancelled = false
    }

    /**
     * The workspace the assistant was opened in, with the folder it was given: the presentation
     * goes there, or nowhere if another workspace was selected meanwhile (the folder belongs to
     * this one).
     */
    private val openedIn = handOffScope.async { currentWorkspace() }

    private val flow = InterviewFlow<PresentationBrief>(
        scope = viewModelScope,
        next = ::nextTurn,
        onStep = ::show,
        // What each AI takes is checked by isTooLong.
        maxAnswerLength = PresentationRequest.MAX_SOURCE_SIZE,
    )

    private val _aiChoice = MutableStateFlow<PresentationAiChoice?>(null)

    /** Null where there is only the cloud, and until it is known. */
    val aiChoice: StateFlow<PresentationAiChoice?> = _aiChoice.asStateFlow()

    private var library: LocalPresentations? = null

    /** The one of the last Create, while it has no slides: trying again replaces it. */
    private var localId: String? = null

    private val choiceLoaded = viewModelScope.launch {
        val library = openedIn.await()?.let(localPresentations) ?: return@launch
        this@PresentationAssistantViewModel.library = library
        val localAi = library.ai()
        val options = if (isCloudReady()) listOf(PresentationAi.CLOUD, PresentationAi.LOCAL) else listOf(PresentationAi.LOCAL)
        val selected = if (localAi is LocalAiStatus.Ready && prefersLocal()) PresentationAi.LOCAL else options.first()
        _aiChoice.value = PresentationAiChoice(options, selected, localAi)
        // Apart: loading a model can take minutes, and the interview waits only for the choice.
        if (selected == PresentationAi.LOCAL) viewModelScope.launch { library.prewarm() }
    }

    private val isLocal: Boolean get() = _aiChoice.value?.selected == PresentationAi.LOCAL

    /** Changes the AI; only before the first answer, since the interview is with one of them. */
    fun selectAi(ai: PresentationAi) {
        val choice = _aiChoice.value ?: return
        if (ai !in choice.options || flow.progress.answers.isNotEmpty()) return
        _aiChoice.value = choice.copy(selected = ai)
        if (ai == PresentationAi.LOCAL) viewModelScope.launch { library?.prewarm() }
    }

    /** Whether [text] is more than the AI in use takes as the answer waited for. */
    fun isTooLong(text: String): Boolean =
        // The first one may be a whole text to present, which only the local AI takes.
        if (isLocal && flow.progress.answers.isEmpty()) {
            PresentationRequest.isTooLong(text.trim())
        } else {
            text.trim().length > InterviewFlow.MAX_ANSWER_LENGTH
        }

    /** Shows [firstQuestion] (translated by the screen), once. */
    fun start(firstQuestion: InterviewQuestion) {
        if (_state.value != PresentationAssistantUiState.Idle) return
        flow.start(firstQuestion)
    }

    /** An option, or the text the person wrote. */
    fun answer(text: String) {
        if (!isTooLong(text) && _aiChoice.value?.needsSetup != true) flow.answer(text)
    }

    fun retry() = flow.retry()

    /** "Start over": back to the first question, [firstQuestion]. */
    fun startOver(firstQuestion: InterviewQuestion) {
        generation?.cancel()
        generation = null
        stopJob()
        dropUnplanned()
        flow.start(firstQuestion)
    }

    /** Makes the presentation of [title] and [brief] (both checked by the screen). */
    fun create(title: String, brief: String) {
        val current = _state.value
        if (current !is PresentationAssistantUiState.Ready && current !is PresentationAssistantUiState.GenerationFailed) return
        val edited = PresentationBrief(title.trim(), brief.trim())
        if (!isValid(edited.title, edited.brief)) return

        if (isLocal) return createLocally(edited)

        _state.value = PresentationAssistantUiState.Generating(edited, stage = null)
        val run = Run()
        this.run = run

        // Started and handed to the follower outside this view model: closing the assistant
        // while the request is on its way still leaves the job followed.
        val handedOff = handOffScope.async {
            val workspaceId = openedIn.await()
            if (workspaceId == null || currentWorkspace() != workspaceId) {
                return@async ResultData.Error(PresentationInterviewException(WORKSPACE_CHANGED))
            }
            when (val started = startJob(workspaceId, edited.title, edited.brief)) {
                // Followed and owned in one step: a start over meanwhile stops the job it took.
                is ResultData.Complete -> ownership.withLock {
                    val job = started.data
                    if (run.cancelled) {
                        follower.cancel(job.workspaceId, job.jobId)
                        return@withLock ResultData.Error()
                    }
                    run.job = job
                    ResultData.Complete(follower.follow(job.workspaceId, job.jobId, GENERATION_DESCRIPTION))
                }

                is ResultData.Error -> ResultData.Error(started.exception)
                else -> ResultData.Error()
            }
        }

        generation = viewModelScope.launch {
            when (val result = handedOff.await()) {
                is ResultData.Complete -> result.data.collect { update -> show(edited, update) }

                is ResultData.Error ->
                    _state.value = PresentationAssistantUiState.GenerationFailed(edited, result.exception?.message)

                else -> _state.value = PresentationAssistantUiState.GenerationFailed(edited, null)
            }
        }
    }

    /**
     * Makes it with the local AI. Only its planning is waited for: from then on the browser shows
     * it, and the AI tasks tell how it goes, as they do when the assistant is closed before.
     */
    private fun createLocally(edited: PresentationBrief) {
        val library = library ?: return
        dropUnplanned()
        val request = PresentationRequest.of(flow.progress.answers, languageTags()).copy(
            title = edited.title,
            brief = edited.brief,
            isBriefChanged = edited.brief != flow.progress.result?.brief,
        )
        val id = runCatching { library.create(request, folderId) }.getOrElse { error ->
            _state.value = PresentationAssistantUiState.GenerationFailed(edited, error.message)
            return
        }
        localId = id
        _state.value = PresentationAssistantUiState.Generating(edited, WebPresentationJobStatus.PLANNING)

        generation = viewModelScope.launch {
            val activity = combine(library.presentations, library.activity(id)) { _, activity -> activity }
                .first { library[id]?.deck != null || !it.isWorking }
            _state.value = if (library[id]?.deck != null) {
                localId = null
                PresentationAssistantUiState.Done(MadePresentation(id, edited.title, url = "", isLocal = true))
            } else {
                PresentationAssistantUiState.GenerationFailed(edited, activity.failure ?: "The presentation was stopped.")
            }
        }
    }

    /** A local presentation given up before it had any slide leaves nothing behind. */
    private fun dropUnplanned() {
        localId?.let { id -> library?.let { if (it[id]?.deck == null) it.delete(id) } }
        localId = null
    }

    /** Stops the job of the last Create, on the backend too, even one still being started. */
    private fun stopJob() {
        val run = run ?: return
        this.run = null
        handOffScope.launch {
            ownership.withLock {
                run.cancelled = true
                run.job?.let { follower.cancel(it.workspaceId, it.jobId) }
            }
        }
    }

    private fun show(brief: PresentationBrief, update: PresentationJobUpdate) {
        _state.value = when (update) {
            is PresentationJobUpdate.Working -> PresentationAssistantUiState.Generating(brief, update.stage)
            is PresentationJobUpdate.Done ->
                PresentationAssistantUiState.Done(
                    MadePresentation(update.presentation.id, update.presentation.title, update.presentation.url)
                )

            is PresentationJobUpdate.Failed -> PresentationAssistantUiState.GenerationFailed(brief, update.message)
        }
    }

    /** Where to open the presentation just made; null when it can't be opened now (offline). */
    suspend fun linkOf(presentation: MadePresentation): String? =
        if (presentation.isLocal) {
            library?.url(
                presentation.id
            )
        } else {
            (link(openedIn.await().orEmpty(), presentation.id, presentation.url) as? ResultData.Complete)?.data
        }

    private suspend fun nextTurn(answers: List<InterviewAnswer>): ResultData<InterviewTurn<PresentationBrief>> {
        lastError = null
        choiceLoaded.join()
        library?.takeIf { isLocal }?.let { return nextLocalTurn(it, answers) }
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

    private suspend fun nextLocalTurn(
        library: LocalPresentations,
        answers: List<InterviewAnswer>,
    ): ResultData<InterviewTurn<PresentationBrief>> =
        when (val turn = library.interview(PresentationRequest.of(answers, languageTags()))) {
            is LocalInterviewAnswer.Question ->
                ResultData.Complete(InterviewTurn.Question(InterviewQuestion(turn.text, turn.options)))

            is LocalInterviewAnswer.Understood -> ResultData.Complete(
                InterviewTurn.Conclusion(PresentationBrief(turn.request.title.orEmpty(), turn.request.brief.orEmpty()))
            )

            is LocalInterviewAnswer.Failed -> {
                lastError = turn.message
                ResultData.Error()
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
        internal const val WORKSPACE_CHANGED =
            "Another workspace was selected. Open the assistant again from the workspace the presentation is for."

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
