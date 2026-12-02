package io.writeopia.editor.features.presentation.viewmodel

import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationDocumentNotFound
import io.writeopia.core.presentations.api.WebPresentationException
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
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
 * @param aiTaskManager runs the generation as an AI task, so it keeps going after the editor is
 * closed and shows like the other AI tasks: the indicator on the desktop, a notification on Android.
 */
class PresentationsController(
    private val scope: CoroutineScope,
    private val documentId: () -> String,
    private val authRepository: AuthRepository,
    private val api: WebPresentationsApi,
    private val aiTaskManager: AiTaskManager = AiTaskManager.singleton(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /**
     * The backend makes the presentation from its copy of the document. The editor sends the
     * edits with a short debounce, so this waits for the last ones to go first.
     */
    private val beforeGenerate: suspend () -> Unit = { delay(SYNC_SETTLE_MS) },
    /** A document just made may not be on the backend yet: it is asked again once after this. */
    private val notSyncedRetryMs: Long = NOT_SYNCED_RETRY_MS,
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
    private var generationTaskId: String? = null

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
        val taskId = "presentation-$documentId-${GenerateId.generate()}"
        generationTaskId = taskId

        aiTaskManager.enqueueTask(
            id = taskId,
            type = AiTaskType.PRESENTATION,
            description = GENERATION_DESCRIPTION,
            // The backend makes it: no reason to hold up the other AI tasks for minutes.
            exclusive = false
        ) {
            val workspaceId = authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id
            // The stage shows in the editor and in the AI tasks list, which would otherwise say
            // "Creating a presentation" for minutes.
            val onStage: (String) -> Unit = { status ->
                val stage = WebPresentationsApi.stageText(status)
                _stage.value = stage
                aiTaskManager.updateTaskDescription(taskId, "$GENERATION_DESCRIPTION: $stage")
            }
            beforeGenerate()
            val result = api.generate(workspaceId, documentId, onStage = onStage).let { first ->
                if ((first as? ResultData.Error)?.exception is WebPresentationDocumentNotFound) {
                    delay(notSyncedRetryMs)
                    api.generate(workspaceId, documentId, onStage = onStage)
                } else {
                    first
                }
            }
            when (result) {
                is ResultData.Complete -> {
                    _created.value = result.data
                    _publishedPage.value = result.data
                    Result.success(Unit)
                }

                is ResultData.Error -> {
                    val message = result.exception?.message?.takeIf { it.isNotBlank() }
                        ?: "Something went wrong. Please try again."
                    _error.value = message
                    Result.failure(WebPresentationException(message))
                }

                else -> Result.success(Unit)
            }
        }

        // The task can also end without running, when it's cancelled in the queue, so its status
        // is followed instead of the generation.
        scope.launch(dispatcher) {
            aiTaskManager.tasks.first { tasks ->
                tasks.none { task ->
                    task.id == taskId && (task.status == AiTaskStatus.QUEUED || task.status == AiTaskStatus.RUNNING)
                }
            }
            _isGenerating.value = false
            _stage.value = null
        }
    }

    /**
     * Stops the generation in progress. A page the backend already started writing may still be
     * published: it shows in the documents menu at the next sync.
     */
    fun cancel() {
        generationTaskId?.let(aiTaskManager::cancelTask)
        generationTaskId = null
    }

    private companion object {
        const val SYNC_SETTLE_MS = 1_500L
        const val NOT_SYNCED_RETRY_MS = 4_000L
        const val GENERATION_DESCRIPTION = "Creating a presentation"
    }
}
