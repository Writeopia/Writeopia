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

/**
 * The Presentation button of the editor: the cloud AI writes a slide deck of the document as a
 * web page and the backend publishes it. The deck then lives in the documents menu, as a card in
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
    private var handOff: Job? = null
    private var listening: Job? = null
    private var followedJobId: String? = null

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

    /** The page just published, to open in the browser. Cleared by [consumePublishedPage]. */
    val publishedPage: StateFlow<WebPresentation?> = _publishedPage.asStateFlow()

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

    fun consumePublishedPage() {
        _publishedPage.value = null
    }

    /**
     * Has the cloud AI write a deck of the document and publish it. The page ends up in [created]
     * and [publishedPage], and as a card in the documents menu (the API says it changed).
     */
    fun generate() {
        // Claimed atomically: two clicks can't start two generations.
        if (!_isGenerating.compareAndSet(expect = false, update = true)) return
        _error.value = null
        _created.value = null
        _stage.value = WebPresentationsApi.stageText(WebPresentationJobStatus.QUEUED)

        val documentId = documentId()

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
                is ResultData.Complete -> {
                    val job = started.data
                    ResultData.Complete(job.id to follower.follow(workspaceId, job.id, GENERATION_DESCRIPTION))
                }

                is ResultData.Error -> ResultData.Error(started.exception)
                else -> ResultData.Error()
            }
        }
        handOff = handedOff

        listening = scope.launch(dispatcher) {
            try {
                when (val result = handedOff.await()) {
                    is ResultData.Complete -> {
                        val (jobId, updates) = result.data
                        followedJobId = jobId
                        listen(updates)
                    }

                    is ResultData.Error -> _error.value = errorText(result.exception?.message)
                    else -> _error.value = errorText(null)
                }
            } finally {
                _isGenerating.value = false
                _stage.value = null
            }
        }
    }

    private suspend fun listen(updates: Flow<PresentationJobUpdate>) {
        updates.collect { update ->
            when (update) {
                is PresentationJobUpdate.Working -> _stage.value = WebPresentationsApi.stageText(update.stage)
                is PresentationJobUpdate.Done -> {
                    _created.value = update.presentation
                    _publishedPage.value = update.presentation
                }
                // No message: cancelled (from the notification or the indicator), nothing to say.
                is PresentationJobUpdate.Failed -> _error.value = update.message?.let(::errorText)
            }
        }
    }

    private fun errorText(message: String?): String = message?.takeIf { it.isNotBlank() } ?: GENERIC_ERROR

    /**
     * Stops the generation in progress. A page the backend already started writing may still be
     * published: it shows in the documents menu at the next sync.
     */
    fun cancel() {
        // Still starting: the request is dropped (a job the backend took anyway shows at the next sync).
        handOff?.cancel()
        followedJobId?.let(follower::cancel)
        followedJobId = null
        listening?.cancel()
    }

    private companion object {
        const val SYNC_SETTLE_MS = 1_500L
        const val NOT_SYNCED_RETRY_MS = 4_000L
        const val GENERATION_DESCRIPTION = "Creating a presentation"
        const val GENERIC_ERROR = "Something went wrong. Please try again."
    }
}
