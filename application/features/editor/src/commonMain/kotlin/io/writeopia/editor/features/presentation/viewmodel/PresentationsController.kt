package io.writeopia.editor.features.presentation.viewmodel

import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationDocumentNotFound
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import io.writeopia.core.presentations.jobs.PresentationJobs
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The Presentation button of the editor: the cloud AI writes a slide deck of the document as a
 * web page and the backend keeps it, private until the person publishes it. The deck then lives in the documents menu, as a card in
 * the folder of the document; the editor only makes it, it doesn't list the decks made before.
 *
 * Online workspaces only (the backend writes and publishes the page); a free account is shown the
 * premium notice instead.
 *
 * @param follower follows the job once the backend took it, apart from the editor: WorkManager on
 * Android (it survives the device sleeping), an AI task elsewhere (the desktop indicator). The
 * dialog's "Do in background" only closes it; the card is kept in the local database once done.
 */
class PresentationsController(
    private val scope: CoroutineScope,
    private val documentId: () -> String,
    private val authRepository: AuthRepository,
    private val api: WebPresentationsApi,
    private val follower: PresentationJobFollower = PresentationJobs.follower(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /**
     * The backend makes the presentation from its copy of the document. The editor sends the
     * edits with a short debounce, so this waits for the last ones to go first.
     */
    private val beforeGenerate: suspend () -> Unit = { delay(SYNC_SETTLE_MS) },
    /** A document just made may not be on the backend yet: it is asked again once after this. */
    private val notSyncedRetryMs: Long = NOT_SYNCED_RETRY_MS,
    /** Where the job is started and handed to [follower]: outlives the editor. */
    private val handOffScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _isAvailable = MutableStateFlow(false)
    private val _needsPremium = MutableStateFlow(false)
    private val _showDialog = MutableStateFlow(false)
    private val _premiumRequested = MutableStateFlow(false)
    private val _isGenerating = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    private val _created = MutableStateFlow<WebPresentation?>(null)
    private val _publishedPage = MutableStateFlow<WebPresentation?>(null)
    private val _stage = MutableStateFlow<String?>(null)
    private val _isPublishing = MutableStateFlow(false)

    /** The generation under way, if any. Its job and cancellation are guarded by [ownership]. */
    private var run: Run? = null
    private val ownership = Mutex()

    /** One press of "Create presentation". */
    private class Run {
        var listening: Job? = null

        /** The backend's job once taken, so a cancel stops it. */
        var jobId: String? = null
        var workspaceId: String? = null
        var cancelled = false
    }

    /** True when the button should show: in an online workspace. */
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()
    val showDialog: StateFlow<Boolean> = _showDialog.asStateFlow()
    val premiumRequested: StateFlow<Boolean> = _premiumRequested.asStateFlow()
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()
    val error: StateFlow<String?> = _error.asStateFlow()

    /** The presentation made last from this editor, shown in the dialog with its link. */
    val created: StateFlow<WebPresentation?> = _created.asStateFlow()

    /** What the dialog says while the AI works ([WebPresentationsApi.stageText]); null when idle. */
    val stage: StateFlow<String?> = _stage.asStateFlow()

    /** The page just made, to open in the browser. Cleared by [consumePublishedPage]. */
    val publishedPage: StateFlow<WebPresentation?> = _publishedPage.asStateFlow()

    /** Whether [publishCreated] is under way. */
    val isPublishing: StateFlow<Boolean> = _isPublishing.asStateFlow()

    init {
        refresh()
        // Follows the workspace: the private space can't publish.
        scope.launch(dispatcher) {
            authRepository.listenForWorkspace()
                .map { it.id }
                .distinctUntilChanged()
                .drop(1)
                .collect { refresh() }
        }
    }

    /** Reads again whether the workspace is online and the account premium. */
    fun refresh() {
        scope.launch(dispatcher) {
            val workspace = authRepository.getWorkspace()
            val online = workspace != null && workspace.id != Workspace.disconnectedWorkspace().id
            _isAvailable.value = online
            _needsPremium.value = online && authRepository.getUser().tier != Tier.PREMIUM
        }
    }

    fun openDialog() {
        if (_needsPremium.value) {
            _premiumRequested.value = true
            return
        }
        if (!_isGenerating.value) {
            _created.value = null
            _error.value = null
        }
        _showDialog.value = true
    }

    fun hideDialog() {
        _showDialog.value = false
    }

    fun dismissPremium() {
        _premiumRequested.value = false
    }

    fun clearError() {
        _error.value = null
    }

    /** Where to open a presentation: its public link, or a temporary one while it is private. */
    suspend fun link(id: String, publicUrl: String): ResultData<String> =
        api.link(authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id, id, publicUrl)

    /** Makes the presentation just made public, so anyone with its link opens it. */
    fun publishCreated() {
        val presentation = _created.value ?: return
        if (!_isPublishing.compareAndSet(expect = false, update = true)) return
        _error.value = null
        scope.launch(dispatcher) {
            try {
                val workspaceId = authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id
                when (val result = api.setPublished(workspaceId, presentation.id, published = true)) {
                    // Unless another one was made meanwhile.
                    is ResultData.Complete -> _created.compareAndSet(presentation, result.data)
                    is ResultData.Error -> _error.value = errorText(result.exception?.message)
                    else -> _error.value = errorText(null)
                }
            } finally {
                _isPublishing.value = false
            }
        }
    }

    fun consumePublishedPage() {
        _publishedPage.value = null
    }

    /**
     * Has the cloud AI write a deck of the document. The page ends up in [created]
     * and [publishedPage], and as a card in the documents menu (the API says it changed).
     */
    fun generate() {
        // Claimed atomically: two clicks can't start two generations.
        if (!_isGenerating.compareAndSet(expect = false, update = true)) return
        _error.value = null
        _created.value = null
        _stage.value = WebPresentationsApi.stageText(WebPresentationJobStatus.QUEUED)

        val documentId = documentId()
        val run = Run()
        this.run = run

        val handedOff = handOffScope.async {
            val workspaceId = authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id
            beforeGenerate()
            val started = api.startGeneration(workspaceId, documentId).let { first ->
                if ((first as? ResultData.Error)?.exception is WebPresentationDocumentNotFound) {
                    delay(notSyncedRetryMs)
                    api.startGeneration(workspaceId, documentId)
                } else {
                    first
                }
            }
            when (started) {
                // Followed and owned in one step, so a cancel can't fall in between and leave
                // the job followed.
                is ResultData.Complete -> ownership.withLock {
                    val job = started.data
                    // Cancelled while the request was on its way: the job the backend took stops.
                    if (run.cancelled) {
                        follower.cancel(workspaceId, job.id)
                        return@withLock ResultData.Error()
                    }
                    run.jobId = job.id
                    run.workspaceId = workspaceId
                    ResultData.Complete(follower.follow(workspaceId, job.id, GENERATION_DESCRIPTION))
                }

                is ResultData.Error -> ResultData.Error(started.exception)
                else -> ResultData.Error()
            }
        }

        run.listening = scope.launch(dispatcher) {
            try {
                when (val result = handedOff.await()) {
                    is ResultData.Complete -> listen(result.data)
                    is ResultData.Error -> if (!run.cancelled) _error.value = errorText(result.exception?.message)
                    else -> _error.value = errorText(null)
                }
            } finally {
                finish(run)
            }
        }
    }

    /** Back to idle, unless a later generation already took over. */
    private fun finish(run: Run) {
        if (this.run !== run) return
        this.run = null
        _isGenerating.value = false
        _stage.value = null
    }

    private suspend fun listen(updates: Flow<PresentationJobUpdate>) {
        updates.collect { update ->
            when (update) {
                is PresentationJobUpdate.Working -> _stage.value = WebPresentationsApi.stageText(update.stage)
                is PresentationJobUpdate.Done -> {
                    _created.value = update.presentation
                    // Opened in the browser only while the dialog shows: after "Do in background"
                    // the person is writing, the card and the notification tell it's done.
                    if (_showDialog.value) _publishedPage.value = update.presentation
                }
                // No message: cancelled (from the notification or the indicator), nothing to say.
                is PresentationJobUpdate.Failed -> _error.value = update.message?.let(::errorText)
            }
        }
    }

    private fun errorText(message: String?): String = message?.takeIf { it.isNotBlank() } ?: GENERIC_ERROR

    /**
     * Stops the generation in progress, on the backend too. A page the backend was already
     * publishing still ends published: it shows in the documents menu.
     */
    fun cancel() {
        val run = run ?: return
        run.listening?.cancel()
        // Idle at once: the listener may be cancelled before it ever ran its cleanup.
        finish(run)
        // The start request is left to answer: a job the backend took is then stopped too.
        handOffScope.launch {
            ownership.withLock {
                run.cancelled = true
                val jobId = run.jobId
                val workspaceId = run.workspaceId
                if (jobId != null && workspaceId != null) follower.cancel(workspaceId, jobId)
            }
        }
    }

    private companion object {
        const val SYNC_SETTLE_MS = 1_500L
        const val NOT_SYNCED_RETRY_MS = 4_000L
        const val GENERATION_DESCRIPTION = "Creating a presentation"
        const val GENERIC_ERROR = "Something went wrong. Please try again."
    }
}
