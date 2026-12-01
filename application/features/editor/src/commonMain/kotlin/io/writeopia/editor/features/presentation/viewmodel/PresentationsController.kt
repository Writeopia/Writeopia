package io.writeopia.editor.features.presentation.viewmodel

import io.writeopia.ai.AiClients
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.presentations.PresentationException
import io.writeopia.core.presentations.PresentationGenerator
import io.writeopia.core.presentations.PresentationsRepository
import io.writeopia.core.presentations.PresentationsStore
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.model.AiProvider
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.presentation.Presentation
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Who makes and keeps the presentations of the document, resolved like the Mac app does: it
 * follows the AI the user picked, the backend or the local AI (Ollama), each falling back to the
 * other when it isn't ready.
 */
sealed interface PresentationsSource {
    /** The backend generates, parses and keeps the presentations. */
    data class Cloud(val repository: PresentationsRepository, val generator: PresentationGenerator) : PresentationsSource

    /** The local AI writes the Markdown and the app parses and keeps the slides. */
    data class Local(val store: PresentationsStore, val generator: PresentationGenerator) : PresentationsSource

    /** An online workspace without a premium account: the backend would refuse. */
    data object NeedsPremium : PresentationsSource
}

/**
 * The presentations of a document: the ones made before and the making of a new one. The app
 * only shows what the source gives back, like the Mac app.
 *
 * @param selectedProvider the AI the user picked, see [AiClients.selectedProvider]. The cloud by
 * default, which is all the phones and the web have.
 * @param providerChanges tells when the user picks another provider, so the source follows.
 * @param localStore the presentations the local AI made, read by [openPresentation] even when the
 * local AI isn't the source anymore.
 * @param aiTaskManager runs the generation as an AI task, so it keeps going after the editor is
 * closed and shows like the other AI tasks: the indicator on the desktop, a notification on Android.
 */
class PresentationsController(
    private val scope: CoroutineScope,
    private val documentId: () -> String,
    private val authRepository: AuthRepository,
    private val cloud: ((workspaceId: String) -> PresentationsSource.Cloud)?,
    private val local: (suspend (userId: String) -> PresentationsSource.Local?)?,
    private val selectedProvider: suspend (userId: String) -> AiProvider = { AiProvider.CLOUD },
    private val providerChanges: Flow<AiProvider> = AiClients.providerChanges,
    private val localStore: PresentationsRepository? = null,
    /** The presentations Claude Code wrote as web pages and published, online premium workspaces only. */
    private val webPresentations: WebPresentationsApi? = null,
    private val aiTaskManager: AiTaskManager = AiTaskManager.singleton(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val _source = MutableStateFlow<PresentationsSource?>(null)
    private val _isAvailable = MutableStateFlow(false)
    private val _showDialog = MutableStateFlow(false)
    private val _premiumRequested = MutableStateFlow(false)
    private val _presentations = MutableStateFlow<List<Presentation>>(emptyList())
    private val _isLoading = MutableStateFlow(false)
    private val _isGenerating = MutableStateFlow(false)
    private val _error = MutableStateFlow<String?>(null)
    private val _generated = MutableStateFlow<Presentation?>(null)
    private val _published = MutableStateFlow<List<WebPresentation>>(emptyList())
    private val _publishedPage = MutableStateFlow<WebPresentation?>(null)
    private val _publishesOnWeb = MutableStateFlow(false)
    private var generationTaskId: String? = null
    private var publishedLoad: Job? = null

    /** The pages unpublished from here: their ids are never reused, so a later list leaves them out. */
    private val unpublished = MutableStateFlow<Set<String>>(emptySet())
    private var workspaceId = ""

    /**
     * True when "Create new presentation" publishes a web page: the cloud AI writes it and the
     * backend publishes it (a card in the documents menu). The local AI makes slides in the app.
     */
    val publishesOnWeb: StateFlow<Boolean> get() = _publishesOnWeb.asStateFlow()

    /** The page just published by [generate], to open in the browser. Cleared by [consumePublishedPage]. */
    val publishedPage: StateFlow<WebPresentation?> = _publishedPage.asStateFlow()

    /** True when the button of the side menu should show. */
    val isAvailable: StateFlow<Boolean> = _isAvailable.asStateFlow()
    val showDialog: StateFlow<Boolean> = _showDialog.asStateFlow()
    val premiumRequested: StateFlow<Boolean> = _premiumRequested.asStateFlow()
    val presentations: StateFlow<List<Presentation>> = _presentations.asStateFlow()
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()
    val error: StateFlow<String?> = _error.asStateFlow()

    /**
     * The presentation to open: the one just made, or the one asked for by [openPresentation].
     * Cleared by [consumeGenerated].
     */
    val generated: StateFlow<Presentation?> = _generated.asStateFlow()

    init {
        refresh()
        // The source follows the workspace: a switch between the open and the private space
        // changes who makes the presentations.
        scope.launch(dispatcher) {
            authRepository.listenForWorkspace()
                .map { it.id }
                .distinctUntilChanged()
                .drop(1)
                .collect { refresh() }
        }
        // And the AI the user picks in the settings
        scope.launch(dispatcher) {
            providerChanges.collect { refresh() }
        }
    }

    /** Resolves the source again, e.g. after the workspace or the local model changed. */
    fun refresh() {
        scope.launch(dispatcher) {
            val source = resolveSource()
            _source.value = source
            _isAvailable.value = source != null
            _publishesOnWeb.value = source is PresentationsSource.Cloud && webPresentations != null
        }
    }

    private suspend fun resolveSource(): PresentationsSource? {
        val workspace = authRepository.getWorkspace()
        val user = authRepository.getUser()
        workspaceId = workspace?.id ?: Workspace.disconnectedWorkspace().id
        val online = workspace != null && workspace.id != Workspace.disconnectedWorkspace().id

        val cloudSource = when {
            !online || cloud == null -> null
            user.tier == Tier.PREMIUM -> cloud.invoke(workspace.id)
            else -> PresentationsSource.NeedsPremium
        }
        val localSource = local?.invoke(user.id)

        return when (selectedProvider(user.id)) {
            AiProvider.LOCAL -> localSource ?: cloudSource
            AiProvider.CLOUD -> cloudSource ?: localSource
        }
    }

    fun openDialog() {
        if (_source.value == PresentationsSource.NeedsPremium) {
            _premiumRequested.value = true
            return
        }
        _showDialog.value = true
        load()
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

    fun consumeGenerated() {
        _generated.value = null
    }

    fun consumePublishedPage() {
        _publishedPage.value = null
    }

    private fun repository(): PresentationsRepository? =
        when (val source = _source.value) {
            is PresentationsSource.Cloud -> source.repository
            is PresentationsSource.Local -> source.store
            else -> null
        }

    private fun generator(): PresentationGenerator? =
        when (val source = _source.value) {
            is PresentationsSource.Cloud -> source.generator
            is PresentationsSource.Local -> source.generator
            else -> null
        }

    /**
     * Opens a presentation by its id, e.g. one picked in the search. It is looked for in the
     * backend first, when the workspace is online with a premium account, then on the device.
     */
    fun openPresentation(presentationId: String) {
        scope.launch(dispatcher) {
            val workspace = authRepository.getWorkspace()
            val user = authRepository.getUser()
            val workspaceId = workspace?.id ?: Workspace.disconnectedWorkspace().id
            val online = workspace != null && workspace.id != Workspace.disconnectedWorkspace().id

            val repositories = listOfNotNull(
                cloud?.takeIf { online && user.tier == Tier.PREMIUM }?.invoke(workspaceId)?.repository,
                localStore
            )

            val presentation = repositories.firstNotNullOfOrNull { repository ->
                (repository.presentation(presentationId, workspaceId) as? ResultData.Complete)?.data
            }

            if (presentation != null) {
                _generated.value = presentation
            } else {
                _error.value = "The presentation was not found."
            }
        }
    }

    /** The presentations of the document published as web pages (by Claude Code), newest first. */
    val published: StateFlow<List<WebPresentation>> = _published.asStateFlow()

    fun load() {
        loadPublished()
        val repository = repository() ?: return
        scope.launch(dispatcher) {
            _isLoading.value = true
            when (val result = repository.presentations(documentId(), workspaceId)) {
                is ResultData.Complete -> _presentations.value = result.data
                is ResultData.Error -> _error.value = result.exception.message()
                else -> {}
            }
            _isLoading.value = false
        }
    }

    /**
     * Makes a new presentation of the document. With the cloud AI it is a web page, published and
     * shown in [published] and [publishedPage] (and as a card in the documents menu); with the
     * local AI, slides of the app, in [generated] and in the list.
     */
    fun generate() {
        val source = _source.value
        val web = webPresentations.takeIf { source is PresentationsSource.Cloud }
        val generator = generator()
        if (web == null && generator == null) return
        // Claimed atomically: two clicks can't start two generations.
        if (!_isGenerating.compareAndSet(expect = false, update = true)) return

        val documentId = documentId()
        val workspaceId = workspaceId
        val taskId = "presentation-$documentId-${GenerateId.generate()}"
        generationTaskId = taskId

        aiTaskManager.enqueueTask(
            id = taskId,
            type = AiTaskType.PRESENTATION,
            description = "Creating a presentation"
        ) {
            if (web != null) {
                publishWithAi(web, workspaceId, documentId)
            } else {
                when (val result = generator!!.generatePresentation(documentId, workspaceId)) {
                    is ResultData.Complete -> {
                        _generated.value = result.data
                        load()
                        Result.success(Unit)
                    }

                    is ResultData.Error -> {
                        val message = result.exception.message()
                        _error.value = message
                        Result.failure(PresentationException(message))
                    }

                    else -> Result.success(Unit)
                }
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
        }
    }

    private suspend fun publishWithAi(api: WebPresentationsApi, workspaceId: String, documentId: String): Result<Unit> =
        when (val result = api.generate(workspaceId, documentId)) {
            is ResultData.Complete -> {
                val page = result.data
                // Shown at once, newest first, even before the list is read again.
                if (authRepository.getWorkspace()?.id == workspaceId && documentId() == documentId) {
                    _published.update { pages -> listOf(page) + pages.filter { it.id != page.id } }
                }
                _publishedPage.value = page
                Result.success(Unit)
            }

            is ResultData.Error -> {
                val message = result.exception.message()
                _error.value = message
                Result.failure(PresentationException(message))
            }

            else -> Result.success(Unit)
        }

    /**
     * Stops the generation in progress. A web page the backend already started writing may
     * still be published: it shows in the documents menu at the next sync.
     */
    fun cancel() {
        generationTaskId?.let(aiTaskManager::cancelTask)
        generationTaskId = null
    }

    fun delete(presentation: Presentation) {
        val repository = repository() ?: return
        scope.launch(dispatcher) {
            when (val result = repository.deletePresentation(presentation.id, workspaceId)) {
                is ResultData.Complete -> _presentations.value = _presentations.value.filter { it.id != presentation.id }
                is ResultData.Error -> _error.value = result.exception.message()
                else -> {}
            }
        }
    }

    private fun loadPublished() {
        val api = webPresentations ?: return
        // The latest load wins: an older one still waiting for the backend is dropped.
        publishedLoad?.cancel()
        publishedLoad = scope.launch(dispatcher) {
            val workspace = authRepository.getWorkspace()
            val online = workspace != null && workspace.id != Workspace.disconnectedWorkspace().id
            if (!online || authRepository.getUser().tier != Tier.PREMIUM) {
                _published.value = emptyList()
                return@launch
            }
            // Quiet on failure: the list of the AI presentations is what the dialog is about.
            val result = api.presentations(workspace.id, documentId()) as? ResultData.Complete ?: return@launch
            // Dropped when the workspace changed meanwhile, or when a newer load took over.
            if (!isActive || authRepository.getWorkspace()?.id != workspace.id) return@launch
            // A page unpublished while the list was on its way stays out of it.
            _published.value = result.data.filter { it.id !in unpublished.value }
        }
    }

    /** Takes the page down: its link stops working for everyone. */
    fun unpublish(presentation: WebPresentation) {
        val api = webPresentations ?: return
        scope.launch(dispatcher) {
            val workspaceId = authRepository.getWorkspace()?.id
                ?.takeIf { id -> id != Workspace.disconnectedWorkspace().id }
                ?: return@launch
            when (val result = api.unpublish(workspaceId, presentation.id)) {
                is ResultData.Complete -> {
                    unpublished.update { ids -> ids + presentation.id }
                    _published.value = _published.value.filter { it.id != presentation.id }
                }
                is ResultData.Error -> _error.value = result.exception.message()
                else -> {}
            }
        }
    }

    private fun Exception?.message(): String = this?.message?.takeIf { it.isNotBlank() } ?: "Something went wrong. Please try again."
}
