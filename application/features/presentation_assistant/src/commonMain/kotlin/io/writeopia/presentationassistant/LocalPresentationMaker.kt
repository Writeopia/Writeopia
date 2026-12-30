package io.writeopia.presentationassistant

import io.writeopia.ai.structured.LocalAiUnreachableException
import io.writeopia.aiinterview.InterviewFlow
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.localpresentations.LocalInterviewTurn
import io.writeopia.localpresentations.LocalPresentationInterview
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.PresentationRequest
import io.writeopia.presentationassistant.PresentationMaker.Update
import io.writeopia.resources.LocalPresentationTexts
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds

/**
 * The model running on this computer. The browser shows the presentation while its slides are
 * written, as an AI task that goes on when the assistant is closed.
 */
class LocalPresentationMaker(
    private val library: LocalPresentations,
    private val folderId: String,
    private val currentWorkspace: suspend () -> String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : PresentationMaker {

    override val ai = PresentationAi.LOCAL

    /** The one with the folder, as in the cloud. */
    private val openedIn = scope.async { currentWorkspace() }

    /** What the model understood, to know whether the person changed it. */
    private var understood: PresentationBrief? = null

    /** The one that failed before it had any slide: trying again replaces it. */
    private var failed: String? = null

    override suspend fun needsSetup(): Boolean = library.ai() == null

    override suspend fun prepare() {
        library.ai()?.prewarm()
    }

    override fun isTooLong(answer: String, isFirst: Boolean): Boolean =
        if (isFirst) PresentationRequest.isTooLong(answer) else answer.length > InterviewFlow.MAX_ANSWER_LENGTH

    private fun request(answers: List<InterviewAnswer>) = PresentationRequest.of(answers, library.preferredLanguages())

    override suspend fun next(answers: List<InterviewAnswer>): ResultData<InterviewTurn<PresentationBrief>> {
        val ai = library.ai() ?: return ResultData.Error(Exception(LocalPresentationTexts.unreachable()))
        return try {
            when (val turn = LocalPresentationInterview(ai).next(request(answers))) {
                is LocalInterviewTurn.Question ->
                    ResultData.Complete(InterviewTurn.Question(InterviewQuestion(turn.text, turn.options)))

                is LocalInterviewTurn.Understood -> {
                    val brief = PresentationBrief(turn.request.title.orEmpty(), turn.request.brief.orEmpty())
                    understood = brief
                    ResultData.Complete(InterviewTurn.Conclusion(brief))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: LocalAiUnreachableException) {
            ResultData.Error(Exception(LocalPresentationTexts.unreachable()))
        } catch (_: Exception) {
            ResultData.Error(Exception(LocalPresentationTexts.notAnswered()))
        }
    }

    override fun make(brief: PresentationBrief, answers: List<InterviewAnswer>): PresentationMaker.Making {
        val request = request(answers).copy(
            title = brief.title,
            brief = brief.brief,
            isBriefChanged = brief.brief != understood?.brief,
        )
        // Outside the assistant: closing it right after Create still leaves it being made.
        val created = scope.async {
            runCatching {
                val ai = library.ai() ?: throw IllegalStateException(LocalPresentationTexts.unreachable())
                failed?.let { library.delete(it) }
                failed = null
                library.create(request, folderId, openedIn.await(), ai)
            }
        }
        return object : PresentationMaker.Making {
            override val updates: Flow<Update> = flow {
                emit(Update.Working(LocalPresentationTexts.planning()))
                created.await().fold(
                    onSuccess = { id -> untilTheBrowserShows(id, brief) },
                    onFailure = { emit(Update.Failed(it.message)) },
                )
            }

            // It is offered only once the making ended; what it made stays among the documents.
            override fun stop() = Unit
        }
    }

    /**
     * When everything is written and no browser came, its page may have been closed: the assistant
     * then offers to open it.
     */
    private suspend fun FlowCollector<Update>.untilTheBrowserShows(id: String, brief: PresentationBrief) {
        var patience = PATIENCE
        var isOpening = false
        while (id !in library.state.value.shown) {
            if (library[id]?.deck == null) {
                if (!library.isWorking(id)) {
                    failed = id
                    emit(Update.Failed(library.state.value.failures[id] ?: LocalPresentationTexts.stopped()))
                    return
                }
            } else {
                if (!isOpening) emit(Update.Working(LocalPresentationTexts.opening()))
                isOpening = true
                if (!library.isWorking(id) && --patience == 0) break
            }
            delay(100.milliseconds)
        }
        emit(Update.Done(MadePresentation(id, brief.title, url = "", ai = PresentationAi.LOCAL, isOpen = true)))
    }

    override suspend fun linkOf(presentation: MadePresentation): String? =
        runCatching { library.url(presentation.id) }.getOrNull()

    private companion object {
        const val PATIENCE = 50
    }
}
