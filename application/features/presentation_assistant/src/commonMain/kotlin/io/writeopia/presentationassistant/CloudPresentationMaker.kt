package io.writeopia.presentationassistant

import io.writeopia.aiinterview.InterviewFlow
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import io.writeopia.presentationassistant.PresentationMaker.Update
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A job the backend took: followed by the [PresentationJobFollower] from here on. */
data class StartedJob(val workspaceId: String, val jobId: String)

/**
 * The AI of the workspace, through the backend: the interview of the AI service, then a job of the
 * documents service. The job is followed by [follower] (WorkManager on Android, an AI task
 * elsewhere), so it goes on when the assistant is closed: its notification or the AI tasks
 * indicator tells how it goes, and the card is kept in the local database once the page is
 * published.
 */
class CloudPresentationMaker(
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
     * Where the job is started: outlives the assistant, so a job started just before it closes is
     * still handed to [follower].
     */
    private val handOffScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : PresentationMaker {

    override val ai = PresentationAi.CLOUD

    /**
     * The workspace the assistant was opened in, with the folder it was given: the presentation
     * goes there, or nowhere if another workspace was selected meanwhile (the folder belongs to
     * this one).
     */
    private val openedIn = handOffScope.async { currentWorkspace() }

    override fun isTooLong(answer: String, isFirst: Boolean): Boolean = answer.length > InterviewFlow.MAX_ANSWER_LENGTH

    override suspend fun next(answers: List<InterviewAnswer>): ResultData<InterviewTurn<PresentationBrief>> =
        when (val result = api.next(answers, languageTags())) {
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

            // Only the backend's reason is for the person, not what the network says.
            is ResultData.Error -> ResultData.Error(result.exception as? PresentationInterviewException)
            else -> ResultData.Error()
        }

    override fun make(brief: PresentationBrief, answers: List<InterviewAnswer>): PresentationMaker.Making = CloudMaking(brief)

    private inner class CloudMaking(brief: PresentationBrief) : PresentationMaker.Making {
        private val ownership = Mutex()

        /** Guarded by [ownership], like [isStopped]. */
        private var job: StartedJob? = null
        private var isStopped = false

        // Started and handed to the follower outside the assistant: closing it while the request
        // is on its way still leaves the job followed.
        private val handedOff = handOffScope.async {
            val workspaceId = openedIn.await()
            if (workspaceId == null || currentWorkspace() != workspaceId) {
                return@async ResultData.Error(PresentationInterviewException(WORKSPACE_CHANGED))
            }
            when (val started = startJob(workspaceId, brief.title, brief.brief)) {
                // Followed and owned in one step: a start over meanwhile stops the job it took.
                is ResultData.Complete -> ownership.withLock {
                    val taken = started.data
                    if (isStopped) {
                        follower.cancel(taken.workspaceId, taken.jobId)
                        return@withLock ResultData.Error()
                    }
                    job = taken
                    ResultData.Complete(follower.follow(taken.workspaceId, taken.jobId, GENERATION_DESCRIPTION))
                }

                is ResultData.Error -> ResultData.Error(started.exception)
                else -> ResultData.Error()
            }
        }

        override val updates: Flow<Update> = flow {
            when (val result = handedOff.await()) {
                is ResultData.Complete -> emitAll(result.data.map(::update))
                is ResultData.Error -> emit(Update.Failed(result.exception?.message))
                else -> emit(Update.Failed(null))
            }
        }

        /** Stops the job on the backend too, even one still being started. */
        override fun stop() {
            handOffScope.launch {
                ownership.withLock {
                    isStopped = true
                    job?.let { follower.cancel(it.workspaceId, it.jobId) }
                }
            }
        }
    }

    private fun update(update: PresentationJobUpdate): Update = when (update) {
        is PresentationJobUpdate.Working -> Update.Working(update.stage)
        is PresentationJobUpdate.Done ->
            Update.Done(MadePresentation(update.presentation.id, update.presentation.title, update.presentation.url))

        is PresentationJobUpdate.Failed -> Update.Failed(update.message)
    }

    override suspend fun linkOf(presentation: MadePresentation): String? =
        (link(openedIn.await().orEmpty(), presentation.id, presentation.url) as? ResultData.Complete)?.data

    companion object {
        private const val GENERATION_DESCRIPTION = "Creating a presentation"
        internal const val WORKSPACE_CHANGED =
            "Another workspace was selected. Open the assistant again from the workspace the presentation is for."
    }
}
