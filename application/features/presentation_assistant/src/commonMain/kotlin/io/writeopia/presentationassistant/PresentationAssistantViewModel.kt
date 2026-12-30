package io.writeopia.presentationassistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.aiinterview.InterviewFlow
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewStep
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.presentationassistant.PresentationMaker.Update
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the presentation assistant shows. */
sealed interface PresentationAssistantUiState {
    /** Before the first question is set ([PresentationAssistantViewModel.start]). */
    data object Idle : PresentationAssistantUiState

    /** The local AI isn't set up, and there is no other. */
    data object NeedsSetup : PresentationAssistantUiState

    /** A question waiting for an answer; the first one has no options, only the text box. */
    data class Asking(val question: InterviewQuestion, val number: Int) : PresentationAssistantUiState

    /** The AI is deciding what comes next. */
    data object Thinking : PresentationAssistantUiState

    /** The AI could not answer; [message] is its reason when it gave one. */
    data class Failed(val message: String?) : PresentationAssistantUiState

    /** The presentation the AI will make, to check and create. */
    data class Ready(val brief: PresentationBrief) : PresentationAssistantUiState

    /** The AI is making it; [stage] says what it is doing (for the cloud, the job's status). */
    data class Generating(val brief: PresentationBrief, val stage: String?) : PresentationAssistantUiState

    /** It could not be made: [message] says why. */
    data class GenerationFailed(val brief: PresentationBrief, val message: String?) : PresentationAssistantUiState

    data class Done(val presentation: MadePresentation) : PresentationAssistantUiState
}

/** The AI in use and the ones to pick from: more than one only until the first answer. */
data class PresentationAiState(val selected: PresentationAi, val options: List<PresentationAi>)

/**
 * The presentation assistant. The questions run through the shared [InterviewFlow]: the first is
 * the app's own, "How would you like your presentation? Explain it to me.", answered in a text
 * box; then the AI asks what it still needs, with options, and ends with the brief. The person can
 * change the title and the brief, then [create] makes the presentation. Every step is the same for
 * the cloud and for the local AI: each is a [PresentationMaker]. The interview is kept in memory
 * only: leaving drops it, but not what is being made ("Do in background").
 */
class PresentationAssistantViewModel(
    /** At least one; the first is picked until the person picks another. */
    private val makers: List<PresentationMaker>,
    /** The AI picked last time. */
    remembered: PresentationAi? = null,
    private val remember: (PresentationAi) -> Unit = {},
) : ViewModel() {

    /** Only the cloud. */
    constructor(
        api: PresentationInterviewApi,
        currentWorkspace: suspend () -> String?,
        startJob: suspend (workspaceId: String, title: String, brief: String) -> ResultData<StartedJob>,
        follower: PresentationJobFollower,
        languageTags: () -> List<String>,
        link: suspend (workspaceId: String, id: String, publicUrl: String) -> ResultData<String> =
            { _, _, publicUrl -> ResultData.Complete(publicUrl) },
        handOffScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    ) : this(
        listOf(CloudPresentationMaker(api, currentWorkspace, startJob, follower, languageTags, link, handOffScope))
    )

    private var maker = makers.firstOrNull { it.ai == remembered } ?: makers.first()

    private val _state = MutableStateFlow<PresentationAssistantUiState>(PresentationAssistantUiState.Idle)
    val state: StateFlow<PresentationAssistantUiState> = _state.asStateFlow()

    private val _ai = MutableStateFlow(PresentationAiState(maker.ai, makers.map { it.ai }))
    val ai: StateFlow<PresentationAiState> = _ai.asStateFlow()

    private var firstQuestion: InterviewQuestion? = null
    private var lastError: String? = null
    private var preparation: Job? = null
    private var generation: Job? = null
    private var making: PresentationMaker.Making? = null

    private val flow = InterviewFlow<PresentationBrief>(
        scope = viewModelScope,
        next = ::nextTurn,
        onStep = ::show,
        // How long an answer may be depends on the AI: see [isTooLong].
        maxAnswerLength = Int.MAX_VALUE,
    )

    /** Shows [firstQuestion] (translated by the screen), once. */
    fun start(firstQuestion: InterviewQuestion) {
        if (this.firstQuestion != null) return
        this.firstQuestion = firstQuestion
        begin(firstQuestion)
    }

    private fun begin(firstQuestion: InterviewQuestion) {
        flow.start(firstQuestion)
        preparation?.cancel()
        preparation = viewModelScope.launch {
            val maker = maker
            if (maker.needsSetup()) {
                if (!hasStarted) _state.value = PresentationAssistantUiState.NeedsSetup
            } else {
                maker.prepare()
            }
        }
    }

    /** Changes the AI, only before the first answer; remembered for the next presentation. */
    fun pick(ai: PresentationAi) {
        val picked = makers.firstOrNull { it.ai == ai } ?: return
        val question = firstQuestion ?: return
        if (hasStarted || picked === maker) return
        maker = picked
        remember(ai)
        begin(question)
    }

    /** The first question was answered. */
    private val hasStarted: Boolean get() = flow.progress.answers.isNotEmpty()

    /** Whether the AI can't take an answer this long. */
    fun isTooLong(answer: String): Boolean = maker.isTooLong(answer.trim(), isFirst = !hasStarted)

    /** An option, or the text the person wrote. */
    fun answer(text: String) {
        if (!isTooLong(text) && _state.value is PresentationAssistantUiState.Asking) flow.answer(text)
    }

    fun retry() = flow.retry()

    /** "Start over": back to the first question, [firstQuestion]. */
    fun startOver(firstQuestion: InterviewQuestion) {
        generation?.cancel()
        generation = null
        making?.stop()
        making = null
        this.firstQuestion = firstQuestion
        begin(firstQuestion)
    }

    /** Makes the presentation of [title] and [brief] (both checked by the screen). */
    fun create(title: String, brief: String) {
        val current = _state.value
        if (current !is PresentationAssistantUiState.Ready && current !is PresentationAssistantUiState.GenerationFailed) return
        val edited = PresentationBrief(title.trim(), brief.trim())
        if (!isValid(edited.title, edited.brief)) return

        _state.value = PresentationAssistantUiState.Generating(edited, stage = null)
        val making = maker.make(edited, flow.progress.answers)
        this.making = making
        generation = viewModelScope.launch { making.updates.collect { show(edited, it) } }
    }

    private fun show(brief: PresentationBrief, update: Update) {
        _state.value = when (update) {
            is Update.Working -> PresentationAssistantUiState.Generating(brief, update.stage)
            is Update.Done -> PresentationAssistantUiState.Done(update.presentation)
            is Update.Failed -> PresentationAssistantUiState.GenerationFailed(brief, update.message)
        }
    }

    /** Where to open the presentation just made; null when it can't be opened now (offline). */
    suspend fun linkOf(presentation: MadePresentation): String? = maker.linkOf(presentation)

    private suspend fun nextTurn(answers: List<InterviewAnswer>): ResultData<InterviewTurn<PresentationBrief>> {
        lastError = null
        return maker.next(answers).also { result -> lastError = (result as? ResultData.Error)?.exception?.message }
    }

    private fun show(step: InterviewStep<PresentationBrief>) {
        _state.value = when (step) {
            InterviewStep.Idle -> PresentationAssistantUiState.Idle
            is InterviewStep.Asking -> PresentationAssistantUiState.Asking(step.question, step.number)
            InterviewStep.Thinking -> PresentationAssistantUiState.Thinking
            InterviewStep.Failed -> PresentationAssistantUiState.Failed(lastError)
            is InterviewStep.Concluded -> PresentationAssistantUiState.Ready(step.result)
        }
        _ai.value = PresentationAiState(maker.ai, if (hasStarted) listOf(maker.ai) else makers.map { it.ai })
    }

    companion object {
        const val MAX_TITLE_LENGTH = 80
        const val MAX_BRIEF_LENGTH = 4_000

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
