@file:OptIn(ExperimentalTime::class)

package io.writeopia.global.shell.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.LocalAiRepository
import io.writeopia.ai.AiClients
import io.writeopia.ai.UiConfigurationAiProviderStore
import io.writeopia.model.AiProvider
import io.writeopia.account.ui.CloudAiUsageState
import io.writeopia.app.dto.SearchUserApi
import io.writeopia.api.LocalAiAutoConfigApi
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.genai.api.GenAiApi
import io.writeopia.auth.core.manager.DeleteWorkspaceError
import io.writeopia.auth.core.manager.WorkspaceHandler
import io.writeopia.auth.core.manager.currentWorkspaceWithRole
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.common.utils.collections.toNodeTree
import io.writeopia.common.utils.download.DownloadParser
import io.writeopia.common.utils.download.DownloadState
import io.writeopia.common.utils.icons.IconChange
import io.writeopia.common.utils.toList
import io.writeopia.commonui.buttons.sideMenuDefaultWidth
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.commonui.extensions.toUiCard
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.repository.folder.NotesUseCase
import io.writeopia.core.folders.sync.ContentLoadActivity
import io.writeopia.global.shell.menu.LocalSideMenuSource
import io.writeopia.global.shell.menu.SideMenuSource
import io.writeopia.core.folders.sync.SyncActivity
import io.writeopia.model.ColorThemeOption
import io.writeopia.model.LocalAiWizardState
import io.writeopia.model.ProviderInfo
import io.writeopia.model.WizardErrorType
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import kotlinx.coroutines.flow.distinctUntilChanged
import io.writeopia.ai.task.enqueueModelDownload
import io.writeopia.model.UiConfiguration
import io.writeopia.notemenu.data.usecase.NotesNavigationUseCase
import io.writeopia.notemenu.viewmodel.FolderController
import io.writeopia.notemenu.viewmodel.FolderStateController
import io.writeopia.repository.UiConfigurationRepository
import io.writeopia.responses.DownloadModelResponse
import io.writeopia.sdk.import.json.WriteopiaJsonParser
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.utils.map
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.core.folders.usecase.VersionEasterEggUseCase
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.common.utils.Destinations
import io.writeopia.ui.keyboard.KeyboardEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class GlobalShellKmpViewModel(
    private val notesUseCase: NotesUseCase,
    private val uiConfigurationRepo: UiConfigurationRepository,
    private val authRepository: AuthRepository,
    private val authApi: AuthApi,
    private val notesNavigationUseCase: NotesNavigationUseCase,
    private val documentsApi: DocumentsApi,
    private val folderStateController: FolderStateController =
        FolderStateController.singleton(notesUseCase, authRepository, documentsApi),
    private val localAiRepository: LocalAiRepository,
    private val localAiAutoConfigApi: LocalAiAutoConfigApi,
    private val workspaceHandler: WorkspaceHandler,
    private val keyboardEventFlow: Flow<KeyboardEvent>?,
    private val writeopiaJsonParser: WriteopiaJsonParser = WriteopiaJsonParser(),
    private val genAiApi: GenAiApi? = null,
    /** Where the folders and documents of the side menu come from. */
    private val sideMenuSource: SideMenuSource = LocalSideMenuSource(
        notesUseCase = notesUseCase,
        authRepository = authRepository,
        notesNavigationUseCase = notesNavigationUseCase,
        folderSync = null,
    ),
    /** Picks the AI that answers, local or cloud, following the choice of the user. */
    private val aiClients: AiClients = AiClients(
        localAiRepository = localAiRepository,
        genAiRepository = null,
        authRepository = authRepository,
        providerStore = UiConfigurationAiProviderStore(uiConfigurationRepo),
    ),
) : GlobalShellViewModel, ViewModel(), FolderController by folderStateController {

    private var sideMenuWidthState = MutableStateFlow<Float?>(null)

    private val _showSettingsState = MutableStateFlow(false)
    override val showSettingsState: StateFlow<Boolean> = _showSettingsState.asStateFlow()

    private val expandedFolders = MutableStateFlow(setOf<String>())

    private val _showSearchDialog = MutableStateFlow(false)
    override val showSearchDialog: StateFlow<Boolean> = _showSearchDialog.asStateFlow()

    /** The route on screen, to tell whether the search shortcut is ours. Null until known. */
    private val currentRoute = MutableStateFlow<String?>(null)

    private val _logoutInProgress = MutableStateFlow(false)
    override val logoutInProgress: StateFlow<Boolean> = _logoutInProgress.asStateFlow()

    private val _deleteAccountInProgress = MutableStateFlow(false)
    override val deleteAccountInProgress: StateFlow<Boolean> =
        _deleteAccountInProgress.asStateFlow()

    /** Read again each time the user signs in or out, and after a workspace is deleted. */
    override val currentWorkspace: StateFlow<Workspace?> by lazy {
        combine(
            loginStateTrigger.map { authRepository.getWorkspace() },
            workspaceHandler.availableWorkspaces,
            ::currentWorkspaceWithRole
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    private val _deleteWorkspaceInProgress = MutableStateFlow(false)
    override val deleteWorkspaceInProgress: StateFlow<Boolean> =
        _deleteWorkspaceInProgress.asStateFlow()

    private val _deleteWorkspaceError = MutableStateFlow<DeleteWorkspaceError?>(null)
    override val deleteWorkspaceError: StateFlow<DeleteWorkspaceError?> = _deleteWorkspaceError.asStateFlow()

    override val workspaceLocalPath: StateFlow<String> = workspaceHandler.workspaceLocalPath

    private val retryModels = MutableStateFlow(0)

    private val loginStateTrigger = MutableStateFlow(GenerateId.generate())

    override val lastWorkspaceSync: StateFlow<ResultData<String>> = workspaceHandler.lastWorkspaceSync

    override val isSyncingState: StateFlow<Boolean> = SyncActivity.isSyncing

    override val isLoadingContentState: StateFlow<Boolean> = ContentLoadActivity.isLoading

    override val isAutoSyncEnabled: StateFlow<Boolean> = workspaceHandler.isAutoSyncEnabled

    @OptIn(ExperimentalCoroutinesApi::class)
    private val localAiConfigState = authRepository.listenForUser().flatMapLatest { user ->
        localAiRepository.listenForConfiguration(user.id)
    }

    override val userState: StateFlow<WriteopiaUser> = loginStateTrigger.map {
        authRepository.getUser()
    }.stateIn(viewModelScope, SharingStarted.Lazily, WriteopiaUser.disconnectedUser())

    private val _downloadModelState =
        MutableStateFlow<ResultData<DownloadModelResponse>>(ResultData.Idle())

    private val _autoConfigureState = MutableStateFlow<ResultData<Unit>>(ResultData.Idle())
    override val autoConfigureState: StateFlow<ResultData<Unit>> = _autoConfigureState.asStateFlow()

    private val _wizardState = MutableStateFlow<LocalAiWizardState>(LocalAiWizardState.Closed)
    override val wizardState: StateFlow<LocalAiWizardState> = _wizardState.asStateFlow()

    override val downloadModelState: StateFlow<ResultData<DownloadState>> =
        _downloadModelState.map { resultData ->
            resultData.map { response ->
                val completed = DownloadParser.toHumanReadableAmount(response.completed)
                val total = DownloadParser.toHumanReadableAmount(response.total)

                val info = buildString {
                    completed.takeIf { it.isNotEmpty() }?.let {
                        append(it)
                    }

                    total.takeIf { it.isNotEmpty() }?.let {
                        append("/$it")
                    }
                }

                DownloadState(
                    title = response.modelName ?: "",
                    info = info,
                    percentage = response.completed?.toFloat()
                        ?.div(response.total?.toFloat() ?: 1F) ?: 0F
                )
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, ResultData.Idle())

    private val _cloudAiUsageState = MutableStateFlow<CloudAiUsageState>(CloudAiUsageState.Loading)
    override val cloudAiUsageState: StateFlow<CloudAiUsageState> = _cloudAiUsageState.asStateFlow()

    private val _aiProviderState = MutableStateFlow(aiClients.defaultProvider)
    override val aiProviderState: StateFlow<AiProvider> = _aiProviderState.asStateFlow()

    override val isCloudAiAvailable: StateFlow<Boolean> = loginStateTrigger
        .map { aiClients.isCloudAiReady() }
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    override val aiProviderChoices: StateFlow<List<AiProvider>> = loginStateTrigger
        .map { aiClients.offeredProviders() }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    override val localAiUrl: StateFlow<String> =
        localAiConfigState.map { config ->
            LocalAiRepository.getLocalAiUrlOverride()
                ?: config?.url.takeIf { it?.isNotEmpty() == true }
                ?: ""
        }.stateIn(viewModelScope, SharingStarted.Lazily, LocalAiRepository.getLocalAiUrlOverride() ?: "")

    override val localAiSelectedModelState = localAiConfigState
        .map { config -> config?.selectedModel ?: "" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    override val highlightItem: StateFlow<String?> by lazy {
        notesNavigationUseCase.navigationState
            .map { navigation -> navigation.id }
            .stateIn(viewModelScope, SharingStarted.Lazily, NotesNavigation.Root.id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override val modelsForUrl: StateFlow<ResultData<List<String>>> =
        combine(localAiUrl, retryModels) { url, _ ->
            url
        }.flatMapLatest { url ->
            localAiRepository.listenToModels(url)
        }.map { result ->
            result.map { modelResponse ->
                val models = modelResponse.models
                    .map { it.model }
                    .takeIf { it.isNotEmpty() }
                    ?: listOf("No models found")

                models
            }
        }.onEach { modelsResult ->
            if (modelsResult is ResultData.Complete && modelsResult.data.size == 1) {
                selectLocalAiModel(modelsResult.data.first())
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, ResultData.Idle())

    override val editFolderState: StateFlow<Folder?> by lazy {
        combine(
            folderStateController.editingFolderState,
            menuItemsPerFolderId,
        ) { selectedFolder, menuItems ->
            if (selectedFolder != null) {
                menuItems[selectedFolder.parentId]
                    ?.find { menuItem ->
                        menuItem.id == selectedFolder.id
                    } as? Folder
            } else {
                null
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, null)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val uiConfiguration: Flow<UiConfiguration> by lazy {
        authRepository.listenForUser().flatMapLatest { user ->
            uiConfigurationRepo.listenForUiConfiguration(user.id, viewModelScope)
        }.filterNotNull()
    }

    override val showSideMenuState: StateFlow<Float> by lazy {
        combine(
            uiConfiguration,
            sideMenuWidthState.asStateFlow()
        ) { configuration, width ->
            width ?: configuration.sideMenuWidthDp ?: sideMenuDefaultWidth()
        }.stateIn(viewModelScope, SharingStarted.Lazily, sideMenuDefaultWidth())
    }

    override val menuItemsPerFolderId: StateFlow<Map<String, List<MenuItem>>> by lazy {
        sideMenuSource.menuItemsPerFolderId()
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())
    }

    override val sideMenuItems: StateFlow<List<MenuItemUi>> by lazy {
        combine(
            expandedFolders,
            menuItemsPerFolderId,
            highlightItem,
        ) { expanded, folderMap, highlighted ->
            val folderUiMap = folderMap.mapValues { (_, item) ->
                item.map {
                    it.toUiCard(
                        expanded = expanded.contains(it.id),
                        highlighted = it.id == highlighted
                    )
                }
            }

            val itemsList = folderUiMap
                .toNodeTree(
                    MenuItemUi.FolderUi.root(),
                    filterPredicate = { menuItemUi ->
                        (menuItemUi as? MenuItemUi.FolderUi)?.expanded == true
                    }
                )
                .toList()

            itemsList.toMutableList().apply {
                removeAt(0)
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    }

    private val _showDeleteConfirmation = MutableStateFlow(false)
    override val showDeleteConfirmation: StateFlow<Boolean> = _showDeleteConfirmation.asStateFlow()

    override val availableWorkspaces: StateFlow<ResultData<List<Workspace>>> =
        workspaceHandler.availableWorkspaces

    override val workspaceToEdit: Flow<Workspace?> = workspaceHandler.selectedWorkspace

    override val usersOfWorkspaceToEdit: Flow<ResultData<List<String>>> =
        workspaceHandler.usersOfSelectedWorkspace

    override val userSearchQuery: StateFlow<String> =
        workspaceHandler.userSearchQuery

    override val userSearchResults: StateFlow<ResultData<List<SearchUserApi>>> =
        workspaceHandler.userSearchResults

    override val exportWorkspaceState: StateFlow<ResultData<Unit>> =
        workspaceHandler.exportWorkspaceState

    init {
        workspaceHandler.initScope(viewModelScope)

        // The provider in use follows the session: offline, a saved cloud choice gives way.
        viewModelScope.launch(Dispatchers.Default) {
            loginStateTrigger.collect {
                _aiProviderState.value = aiClients.selectedProvider(getUserId())
            }
        }

        // Models can be downloaded from elsewhere (like the local AI setup of the onboarding), so
        // the list of models is refreshed whenever any model download finishes.
        viewModelScope.launch {
            AiTaskManager.singleton().tasks
                .map { tasks ->
                    tasks.filter { task ->
                        task.type == AiTaskType.MODEL_DOWNLOAD && task.status == AiTaskStatus.COMPLETED
                    }.mapTo(mutableSetOf()) { task -> task.id }
                }
                .distinctUntilChanged()
                .collect { completedIds ->
                    if (completedIds.isNotEmpty()) retryModels()
                }
        }

        viewModelScope.launch {
            keyboardEventFlow
                ?.collect { event ->
                    when (event) {
                        KeyboardEvent.SEARCH -> {
                            // Only on the documents menu: in the editor the shortcut searches
                            // inside the document, and the other screens have no search.
                            if (isDocumentsMenuRoute(currentRoute.value)) showSearch()
                        }

                        else -> {}
                    }
                }
        }

        // Listen for local workspace file changes and trigger local sync
        viewModelScope.launch(Dispatchers.Default) {
            workspaceHandler.localSyncRequired.collect {
                syncLocalWorkspace()
            }
        }

        // Load Local AI configuration on startup
        viewModelScope.launch(Dispatchers.Default) {
            authRepository.listenForUser().collect { user ->
                localAiRepository.refreshConfiguration(user.id)
            }
        }

        viewModelScope.launch(Dispatchers.Default) {
            sideMenuSource.followNavigation()
        }

        workspaceHandler.loadAvailableWorkspaces()
    }

    private suspend fun syncLocalWorkspace() {
        val path = workspaceHandler.workspaceLocalPath.value
        if (path.isBlank()) return

        writeopiaJsonParser.readAllFolders(path)
            .collect(notesUseCase::updateFolder)

        writeopiaJsonParser.readAllDocuments(path)
            .collect(notesUseCase::saveDocumentDb)
    }

    override fun init() {
        workspaceHandler.initWorkspacePath()
    }

    override fun loadCloudAiUsage() {
        val api = genAiApi ?: run {
            _cloudAiUsageState.value = CloudAiUsageState.Error("Cloud AI not configured")
            return
        }

        viewModelScope.launch {
            // Offline the endpoint can't answer, so the request is not even made.
            if (!aiClients.isCloudAiReady()) {
                _cloudAiUsageState.value = CloudAiUsageState.Error("Sign in to see the cloud AI usage")
                return@launch
            }

            _cloudAiUsageState.value = CloudAiUsageState.Loading

            when (val result = api.getUsage()) {
                is ResultData.Complete -> {
                    _cloudAiUsageState.value = CloudAiUsageState.Success(result.data)
                }
                is ResultData.Error -> {
                    _cloudAiUsageState.value = CloudAiUsageState.Error(
                        "Error loading usage data"
                    )
                }
                is ResultData.Loading, is ResultData.Idle, is ResultData.InProgress -> {
                    // Keep loading state
                }
            }
        }
    }

    /** Expands or collapses a folder of the side menu, loading its children on expanding. */
    override fun expandFolder(id: String) {
        val expanded = expandedFolders.value
        if (expanded.contains(id)) {
            viewModelScope.launch(Dispatchers.Default) {
                expandedFolders.value = expanded - id
                sideMenuSource.collapseFolder(id)
            }
        } else {
            viewModelScope.launch {
                expandedFolders.value = expanded + id

                sideMenuSource.expandFolder(id)
            }
        }
    }

    override fun toggleSideMenu() {
        val width = showSideMenuState.value

        sideMenuWidthState.value = if (width < 5F) sideMenuDefaultWidth() else 0F
        saveMenuWidth()
    }

    override fun saveMenuWidth() {
        val width = sideMenuWidthState.value ?: sideMenuDefaultWidth()

        viewModelScope.launch(Dispatchers.Default) {
            val uiConfiguration =
                uiConfigurationRepo.getUiConfigurationEntity(authRepository.getUser().id)
                    ?: UiConfiguration(
                        userId = getUserId(),
                        colorThemeOption = ColorThemeOption.SYSTEM,
                        sideMenuWidthDp = width
                    )
            uiConfigurationRepo.insertUiConfiguration(uiConfiguration.copy(sideMenuWidthDp = width))
        }
    }

    override fun moveSideMenu(width: Float) {
        sideMenuWidthState.value = width
    }

    override fun showSettings() {
        _showSettingsState.value = true
        // Fresh roles for the settings (the danger zone shows to admins), and the list after a
        // sign-in, which this view model outlives. Keeps showing the loaded list meanwhile.
        workspaceHandler.loadAvailableWorkspaces()
    }

    override fun hideSettings() {
        _showSettingsState.value = false
    }

    override fun createVersionEasterEgg(onCreated: (id: String, title: String) -> Unit) {
        viewModelScope.launch {
            val document = VersionEasterEggUseCase(
                documentRepository = RepositoryInjector.singleton().provideDocumentRepository(),
                authRepository = authRepository,
            ).create()

            onCreated(document.id, document.title)
        }
    }

    override fun showSearch() {
        _showSearchDialog.value = true
    }

    override fun onDestinationChanged(route: String?) {
        currentRoute.value = route
    }

    override fun hideSearch() {
        _showSearchDialog.value = false
    }

    override fun changeIcons(menuItemId: String, icon: String, tint: Int, iconChange: IconChange) {
        viewModelScope.launch {
            val workspace = authRepository.getWorkspace() ?: Workspace.disconnectedWorkspace()

            when (iconChange) {
                IconChange.FOLDER -> notesUseCase.updateFolderById(menuItemId) { folder ->
                    folder.copy(
                        icon = MenuItem.Icon(icon, tint),
                        lastUpdatedAt = Clock.System.now()
                    )
                }

                IconChange.DOCUMENT -> notesUseCase.updateDocumentById(
                    menuItemId,
                    workspace.id
                ) { document ->
                    document.copy(
                        icon = MenuItem.Icon(icon, tint),
                        lastUpdatedAt = Clock.System.now()
                    )
                }
            }
        }
    }

    override fun changeWorkspaceLocalPath(path: String) {
        workspaceHandler.changeWorkspaceLocalPath(path)
    }

    override fun selectAiProvider(provider: AiProvider) {
        _aiProviderState.value = provider

        viewModelScope.launch(Dispatchers.Default) {
            aiClients.selectProvider(getUserId(), provider)
        }
    }

    override fun changeLocalAiUrl(url: String) {
        viewModelScope.launch(Dispatchers.Default) {
            localAiRepository.saveLocalAiUrl(getUserId(), url)
        }
    }

    override fun selectLocalAiModel(model: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val userId = getUserId()
            localAiRepository.saveLocalAiSelectedModel(userId, model)
            localAiRepository.refreshConfiguration(userId)
        }
    }

    override fun retryModels() {
        retryModels.value = Random.nextInt()
    }

    override fun modelToDownload(model: String, onComplete: () -> Unit) {
        if (model.isEmpty()) return

        viewModelScope.launch(Dispatchers.Default) {
            val url = localAiRepository.getConfiguredUrl(getUserId())?.trim()

            if (url != null) {
                localAiRepository.downloadModel(model, url)
                    .collectLatest { result ->
                        _downloadModelState.value = result

                        if (result is ResultData.Complete) {
                            retryModels()
                            onComplete()

                            val modelsResult = localAiRepository.getModels(url)

                            if (
                                modelsResult is ResultData.Complete &&
                                modelsResult.data.models.size == 1
                            ) {
                                val userId = getUserId()

                                localAiRepository.saveLocalAiSelectedModel(
                                    userId,
                                    modelsResult.data.models.first().model
                                )
                                localAiRepository.refreshConfiguration(userId)
                            }
                        }
                    }
            }
        }
    }

    override fun deleteModel(model: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val url = localAiRepository.getConfiguredUrl(getUserId())?.trim()
            println("deleteModel. url: $url")

            if (url != null) {
                localAiRepository.deleteModel(model, url)

                retryModels()
            }
        }
    }

    override fun autoConfigure() {
        viewModelScope.launch(Dispatchers.Default) {
            _autoConfigureState.value = ResultData.Loading()

            when (val configResult = localAiAutoConfigApi.getAutoConfig()) {
                is ResultData.Complete -> {
                    val config = configResult.data
                    var workingUrl: String? = null
                    for (candidateUrl in listOf(config.ollamaUrl, config.llmmanUrl)) {
                        if (localAiRepository.getModels(candidateUrl) is ResultData.Complete) {
                            workingUrl = candidateUrl
                            break
                        }
                    }

                    if (workingUrl == null) {
                        _autoConfigureState.value = ResultData.Error(
                            Exception(
                                "Local AI was not found running on this machine. " +
                                    "Please, install and start Ollama or llmman and try again."
                            )
                        )
                        return@launch
                    }

                    val userId = getUserId()
                    localAiRepository.saveLocalAiUrl(userId, workingUrl)

                    val defaultModel = config.modelTiers[config.defaultTierIndex].modelName
                    localAiRepository.downloadModel(defaultModel, workingUrl)
                        .collectLatest { result ->
                            _downloadModelState.value = result

                            when (result) {
                                is ResultData.Complete -> {
                                    localAiRepository.saveLocalAiSelectedModel(userId, defaultModel)
                                    localAiRepository.refreshConfiguration(userId)
                                    retryModels()
                                    _autoConfigureState.value = ResultData.Complete(Unit)
                                }

                                is ResultData.Error -> {
                                    _autoConfigureState.value = ResultData.Error(result.exception)
                                }

                                else -> {}
                            }
                        }
                }

                is ResultData.Error -> {
                    _autoConfigureState.value = ResultData.Error(configResult.exception)
                }

                else -> {}
            }
        }
    }

    override fun openWizard() {
        viewModelScope.launch(Dispatchers.Default) {
            _wizardState.value = LocalAiWizardState.DetectingProviders

            when (val configResult = localAiAutoConfigApi.getAutoConfig()) {
                is ResultData.Complete -> {
                    val config = configResult.data
                    val providers = mutableListOf<ProviderInfo>()

                    // Check Ollama availability
                    val ollamaAvailable = localAiRepository.getModels(config.ollamaUrl) is ResultData.Complete
                    providers.add(
                        ProviderInfo(
                            name = "Ollama",
                            url = config.ollamaUrl,
                            isAvailable = ollamaAvailable
                        )
                    )

                    // Check llmman availability
                    val llmmanAvailable = localAiRepository.getModels(config.llmmanUrl) is ResultData.Complete
                    providers.add(
                        ProviderInfo(
                            name = "llmman",
                            url = config.llmmanUrl,
                            isAvailable = llmmanAvailable
                        )
                    )

                    if (!ollamaAvailable && !llmmanAvailable) {
                        _wizardState.value = LocalAiWizardState.Error(
                            WizardErrorType.NO_PROVIDER_DETECTED
                        )
                    } else {
                        _wizardState.value = LocalAiWizardState.SelectingConfiguration(
                            config = config,
                            availableProviders = providers
                        )
                    }
                }

                is ResultData.Error -> {
                    _wizardState.value = LocalAiWizardState.Error(WizardErrorType.FETCH_CONFIG_FAILED)
                }

                else -> {}
            }
        }
    }

    override fun selectProviderAndModel(
        providerUrl: String,
        modelName: String,
        onDownloadStarted: () -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.Default) {
            // Close the wizard immediately
            _wizardState.value = LocalAiWizardState.Closed

            val userId = getUserId()

            // Save configuration immediately (don't wait for download)
            localAiRepository.saveLocalAiUrl(userId, providerUrl)
            localAiRepository.saveLocalAiSelectedModel(userId, modelName)
            localAiRepository.refreshConfiguration(userId)

            AiTaskManager.singleton().enqueueModelDownload(
                localAiRepository = localAiRepository,
                modelName = modelName,
                providerUrl = providerUrl,
            ) { result ->
                _downloadModelState.value = result

                when (result) {
                    // Refresh models list after download completes
                    is ResultData.Complete -> retryModels()
                    is ResultData.Error -> {
                        _wizardState.value = LocalAiWizardState.Error(WizardErrorType.DOWNLOAD_FAILED)
                    }
                    else -> {}
                }
            }

            withContext(Dispatchers.Main) { onDownloadStarted() }
        }
    }

    override fun closeWizard() {
        _wizardState.value = LocalAiWizardState.Closed
    }

    override fun logout(onSuccessSideEffect: () -> Unit) {
        viewModelScope.launch {
            _logoutInProgress.value = true
            try {
                // Revoke refresh token on backend (non-web platforms)
                val refreshToken = authRepository.getRefreshToken()
                if (refreshToken != null) {
                    val apiResult = authApi.logout(refreshToken)
                    if (apiResult is ResultData.Error) {
                        // Backend logout failed - don't clean local state
                        return@launch
                    }
                }

                // Call repository logout - for web this calls the backend
                // to clear HttpOnly cookies
                val repoResult = authRepository.logout()
                if (repoResult is ResultData.Error) {
                    // Backend logout failed - don't clean local state
                    return@launch
                }

                // Clean local state
                authRepository.unselectAllUsers()
                authRepository.unselectAllWorkspaces()
                authRepository.clearTokens()

                // Clear singletons that cache API instances with old HttpClient
                WriteopiaConnectionInjector.clearInstance()
                FolderStateController.clearInstance()

                workspaceHandler.clearWorkspaces()
                hideSettings()

                loginStateTrigger.value = GenerateId.generate()
                onSuccessSideEffect()
            } finally {
                _logoutInProgress.value = false
            }
        }
    }

    override fun changeWorkspace(sideEffect: () -> Unit) {
        viewModelScope.launch {
            hideSettings()
            sideEffect()
        }
    }

    override fun deleteAccount(sideEffect: () -> Unit) {
        viewModelScope.launch {
            _deleteAccountInProgress.value = true

            try {
                val id = authRepository.getUser().id

                if (id != WriteopiaUser.DISCONNECTED) {
                    // Capture refresh token before any cleanup (for logout call)
                    val refreshToken = authRepository.getRefreshToken()

                    val result = authApi.deleteAccount()

                    if (result is ResultData.Complete && result.data) {
                        // Revoke refresh token on backend
                        refreshToken?.let { authApi.logout(it) }

                        // Clear local state
                        authRepository.unselectAllWorkspaces()
                        authRepository.clearTokens()
                        authRepository.logout()

                        // Clear singletons that cache API instances with old HttpClient
                        WriteopiaConnectionInjector.clearInstance()
                        FolderStateController.clearInstance()

                        loginStateTrigger.value = GenerateId.generate()
                        dismissDeleteConfirm()
                        sideEffect()
                    }
                }
            } finally {
                _deleteAccountInProgress.value = false
            }
        }
    }

    override fun deleteWorkspace(workspaceId: String, sideEffect: () -> Unit) {
        // Taken before launching, so two quick clicks can't start two requests.
        if (!_deleteWorkspaceInProgress.compareAndSet(expect = false, update = true)) return

        _deleteWorkspaceError.value = null

        viewModelScope.launch {
            try {
                // The workspace the user confirmed, never one read again now: another tab of the
                // web app may have selected a different one meanwhile.
                val result = workspaceHandler.deleteWorkspace(workspaceId)

                if (result is ResultData.Complete) {
                    // The workspace is gone: the app goes back to the choice of workspace.
                    authRepository.unselectAllWorkspaces()
                    // Caches the folders of the workspace that is gone.
                    FolderStateController.clearInstance()

                    loginStateTrigger.value = GenerateId.generate()
                    hideSettings()
                    sideEffect()
                } else {
                    _deleteWorkspaceError.value = DeleteWorkspaceError.of(result)
                }
            } finally {
                _deleteWorkspaceInProgress.value = false
            }
        }
    }

    override fun dismissDeleteConfirm() {
        _showDeleteConfirmation.value = false
    }

    override fun showDeleteConfirm() {
        _showDeleteConfirmation.value = true
    }

    override fun syncWorkspace() {
        workspaceHandler.syncWorkspace()
    }

    override fun toggleAutoSync(enabled: Boolean) {
        if (enabled) {
            workspaceHandler.startAutoSync()
        } else {
            workspaceHandler.stopAutoSync()
        }
    }

    override fun addUserToTeam(username: String) {
        workspaceHandler.addUserToWorkspace(username)
    }

    override fun onUserSearchQueryChange(query: String) {
        workspaceHandler.onUserSearchQueryChange(query)
    }

    override fun onUserSuggestionSelect(user: SearchUserApi) {
        workspaceHandler.onUserSuggestionSelect(user)
    }

    override fun selectWorkspaceToManage(workspaceId: String) {
        workspaceHandler.selectWorkspaceToManage(workspaceId)
    }

    override fun exportWorkspace(workspaceId: String) {
        workspaceHandler.exportWorkspace(workspaceId)
    }

    override fun resetExportState() {
        workspaceHandler.resetExportState()
    }

    private suspend fun getUserId(): String = authRepository.getUser().id

    companion object {
        /** True for the documents menu (the notes of a folder, the root, the favorites). */
        fun isDocumentsMenuRoute(route: String?): Boolean =
            route?.startsWith(Destinations.CHOOSE_NOTE.id) == true
    }
}
