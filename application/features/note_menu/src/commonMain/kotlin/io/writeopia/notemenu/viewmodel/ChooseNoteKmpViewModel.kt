@file:OptIn(ExperimentalTime::class)

package io.writeopia.notemenu.viewmodel

import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.collectLatest
import io.writeopia.sdk.utils.iterables.Rank
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.LocalAiRepository
import io.writeopia.ai.AiClients
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskType
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.common.utils.DISCONNECTED_USER_ID
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.core.folders.repository.tag.DocumentTagRepository
import io.writeopia.common.utils.NotesNavigationType
import io.writeopia.common.utils.file.FileUtils
import io.writeopia.common.utils.file.SaveImage
import io.writeopia.commonui.extensions.toUiCard
import io.writeopia.core.configuration.models.NotesArrangement
import io.writeopia.core.configuration.repository.ConfigurationRepository
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.repository.folder.NotesUseCase
import io.writeopia.core.folders.sync.DocumentSyncService
import io.writeopia.core.folders.sync.EventSync
import io.writeopia.core.folders.sync.FolderSync
import io.writeopia.core.folders.sync.SyncScope
import io.writeopia.core.folders.sync.WorkspaceSync
import io.writeopia.models.interfaces.configuration.WorkspaceConfigRepository
import io.writeopia.notemenu.ui.dto.NotesUi
import io.writeopia.sdk.export.DocumentToJson
import io.writeopia.sdk.export.DocumentToMarkdown
import io.writeopia.sdk.export.DocumentToTxt
import io.writeopia.sdk.export.DocumentWriter
import io.writeopia.sdk.import.json.WriteopiaJsonParser
import io.writeopia.sdk.import.markdown.MarkdownToDocument
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.DocumentTag
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.files.ExternalFile
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.sorting.OrderBy
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.utils.map
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.common.utils.presentations.PresentationMenuItem
import io.writeopia.sdk.preview.PreviewParser
import io.writeopia.ui.keyboard.KeyboardEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

internal class ChooseNoteKmpViewModel(
    private val notesUseCase: NotesUseCase,
    private val notesConfig: ConfigurationRepository,
    private val authRepository: AuthRepository,
    private val documentsApi: DocumentsApi,
    /** Sends the favorites changed here; what it can't send stays recorded for the sync. */
    private val documentSyncService: DocumentSyncService,
    private val localAiRepository: LocalAiRepository? = null,
    private val selectionState: StateFlow<Boolean>,
    private val keyboardEventFlow: Flow<KeyboardEvent>,
    private val workspaceConfigRepository: WorkspaceConfigRepository,
    private val folderSync: FolderSync,
    private val eventSync: EventSync? = null,
    /** Syncs the whole workspace when the screen opens; null falls back to [folderSync]. */
    private val workspaceSync: WorkspaceSync? = null,
    private val syncScope: SyncScope = SyncScope.WORKSPACE,
    private val folderController: FolderStateController = FolderStateController.singleton(
        notesUseCase,
        authRepository,
        documentsApi
    ),
    private val notesNavigation: NotesNavigation = NotesNavigation.Root,
    /** Names the screen of a tag; null where the app has no tag catalogue. */
    private val documentTagRepository: DocumentTagRepository? = null,
    private val previewParser: PreviewParser = PreviewParser(),
    private val documentToMarkdown: DocumentToMarkdown = DocumentToMarkdown,
    private val documentToTxt: DocumentToTxt = DocumentToTxt,
    private val documentToJson: DocumentToJson = DocumentToJson(),
    private val writeopiaJsonParser: WriteopiaJsonParser = WriteopiaJsonParser(),
    private val supportedImageFiles: Set<String> = setOf("jpg", "jpeg", "png"),
    /** Picks the AI of the summaries: the one the user selected, local or cloud. */
    private val aiClients: AiClients? = null,
    /** Says when this app published or unpublished a presentation, to read them again. */
    private val presentationChanges: Flow<Unit> = WebPresentationsApi.changes,
    /** Reads and changes the texts of presentations; null where there is no backend. */
    private val webPresentationsApi: WebPresentationsApi? = null,
    private val documentsSummarizer: DocumentsSummarizer = DocumentsSummarizer(
        notesUseCase = notesUseCase,
        authRepository = authRepository,
        documentsApi = documentsApi,
        aiClients = aiClients,
        documentToMarkdown = documentToMarkdown,
    ),
    private val documentsIndexer: DocumentsIndexer = DocumentsIndexer(
        notesUseCase = notesUseCase,
        authRepository = authRepository,
        documentsApi = documentsApi,
        aiClients = aiClients,
    ),
) : ChooseNoteViewModel, ViewModel(), FolderController by folderController {

    override val currentFolderId: String get() = notesNavigation.id

    private val _presentationError = MutableStateFlow<String?>(null)
    override val presentationError: StateFlow<String?> = _presentationError.asStateFlow()

    override fun unpublishPresentation(id: String) {
        viewModelScope.launch(Dispatchers.Default) {
            notesUseCase.unpublishPresentations(setOf(id), getWorkspaceId()).onFailure { error ->
                _presentationError.value = error.message
            }
        }
    }

    override fun clearPresentationError() {
        _presentationError.value = null
    }

    override val presentationEditor: PresentationEditor? = webPresentationsApi?.let { api ->
        PresentationEditor(viewModelScope, api, workspaceId = { getWorkspaceId() })
    }

    init {
        // The local copy of the published presentations follows the backend: when the screen
        // opens and whenever this app publishes or unpublishes one. Offline, the copy stays.
        viewModelScope.launch(Dispatchers.Default) {
            combine(authRepository.listenForWorkspace(), presentationChanges.onStart { emit(Unit) }) { workspace, _ ->
                workspace
            }.collectLatest { workspace ->
                if (workspace.id != Workspace.disconnectedWorkspace().id) notesUseCase.syncPresentations(workspace.id)
            }
        }
    }

    override val hasSelectedNotes: StateFlow<Boolean> by lazy {
        selectedNotes.map { selectedIds ->
            selectedIds.isNotEmpty()
        }.stateIn(viewModelScope, SharingStarted.Lazily, false)
    }

    override val selectionHasFolders: StateFlow<Boolean> by lazy {
        combine(selectedNotes, menuItemsState) { selectedIds, items ->
            (items as? ResultData.Complete<List<MenuItem>>)
                ?.data
                ?.any { item -> (item is Folder || item is PresentationMenuItem) && selectedIds.contains(item.id) }
                ?: false
        }.stateIn(viewModelScope, SharingStarted.Lazily, false)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    // Null until the first listing arrives, so an empty folder is not told apart from one still
    // loading by an empty map.
    private val loadedMenuItemsPerFolderId: StateFlow<Map<String, List<MenuItem>>?> by lazy {
        authRepository.listenForUser()
            .flatMapLatest { user ->
                notesUseCase.listenForMenuItemsPerFolderId(
                    notesNavigation,
                    user.id,
                    getWorkspaceId()
                )
            }.stateIn(viewModelScope, SharingStarted.Lazily, null)
    }

    override val menuItemsPerFolderId: StateFlow<Map<String, List<MenuItem>>> by lazy {
        loadedMenuItemsPerFolderId
            .map { menuItems -> menuItems ?: emptyMap() }
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())
    }

    override val menuItemsState: StateFlow<ResultData<List<MenuItem>>> by lazy {
        combine(
            // Stays loading until the items are read, so the empty folder message does not show
            // while the screen opens.
            loadedMenuItemsPerFolderId.filterNotNull(),
            authRepository.listenForWorkspace()
        ) { menuItems, workspace ->
            val pageItems = when (notesNavigation) {
                NotesNavigation.Favorites -> menuItems[NotesNavigation.Favorites.id]

                is NotesNavigation.Folder -> menuItems[notesNavigation.id]

                NotesNavigation.Root -> menuItems[Folder.ROOT_PATH]

                is NotesNavigation.Tag -> menuItems[notesNavigation.id]
            }

            ResultData.Complete(pageItems ?: emptyList())
        }.stateIn(viewModelScope, SharingStarted.Lazily, ResultData.Loading())
    }

    private val user: MutableStateFlow<UserState<WriteopiaUser>> =
        MutableStateFlow(UserState.Idle())

    override val userName: StateFlow<UserState<String>> by lazy {
        user.map { userState ->
            userState.map { user ->
                user.name
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, UserState.Idle())
    }

    private val workspace: MutableStateFlow<Workspace?> = MutableStateFlow(null)

    override val workspaceName: StateFlow<String?> by lazy {
        workspace.map { workspace -> workspace?.name }
            .stateIn(viewModelScope, SharingStarted.Lazily, null)
    }

    override val currentFolderTitle: StateFlow<String?> by lazy {
        when (notesNavigation) {
            NotesNavigation.Root -> MutableStateFlow(null)

            NotesNavigation.Favorites -> MutableStateFlow("Favorites")

            is NotesNavigation.Folder ->
                currentFolder
                    .map { folder -> folder?.title ?: "" }
                    .stateIn(viewModelScope, SharingStarted.Lazily, "")

            is NotesNavigation.Tag ->
                currentTag
                    .map { tag -> tag?.name ?: "" }
                    .stateIn(viewModelScope, SharingStarted.Lazily, "")
        }
    }

    override val currentTag: StateFlow<DocumentTag?> by lazy {
        when (notesNavigation) {
            is NotesNavigation.Tag ->
                flow { emit(documentTagRepository?.getTagById(notesNavigation.id)) }
                    .stateIn(viewModelScope, SharingStarted.Lazily, null)

            else -> MutableStateFlow(null)
        }
    }

    override val currentFolder: StateFlow<Folder?> by lazy {
        when (notesNavigation) {
            is NotesNavigation.Folder ->
                combine(menuItemsPerFolderId, folderController.folderChanges) { _, _ ->
                    notesUseCase.getFolderById(notesNavigation.id)
                }.stateIn(viewModelScope, SharingStarted.Lazily, null)

            NotesNavigation.Root, NotesNavigation.Favorites, is NotesNavigation.Tag -> MutableStateFlow(null)
        }
    }

    // The items listened to are only the contents of the folder shown, so the ancestors are
    // looked up one by one from the current folder. Built from the same triggers as
    // currentFolder, not from it: renaming an ancestor leaves the current folder equal, and
    // the StateFlow would drop that emission, keeping the ancestor's old title.
    override val folderPath: StateFlow<List<Folder>> by lazy {
        when (notesNavigation) {
            is NotesNavigation.Folder ->
                combine(menuItemsPerFolderId, folderController.folderChanges) { _, _ ->
                    notesUseCase.getFolderById(notesNavigation.id)
                        ?.let { pathTo(it, notesUseCase::getFolderById) }
                        ?: emptyList()
                }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

            NotesNavigation.Root, NotesNavigation.Favorites, is NotesNavigation.Tag ->
                MutableStateFlow(emptyList())
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override val notesArrangement: StateFlow<NotesArrangement> by lazy {
        authRepository.listenForUser()
            .flatMapLatest { user ->
                notesConfig.listenForArrangementPref(user.id).map(NotesArrangement::fromString)
            }
            .stateIn(viewModelScope, SharingStarted.Lazily, NotesArrangement.GRID)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override val orderByState: StateFlow<OrderBy> by lazy {
        authRepository.listenForUser()
            .flatMapLatest { user ->
                notesConfig.listenOrderPreference(user.id).map(OrderBy::fromString)
            }
            .stateIn(viewModelScope, SharingStarted.Lazily, OrderBy.UPDATE)
    }

    private val _showLocalSyncConfigState = MutableStateFlow<ConfigState>(ConfigState.Idle)
    override val showLocalSyncConfigState = _showLocalSyncConfigState.asStateFlow()

    private val _editState = MutableStateFlow(false)
    override val editState: StateFlow<Boolean> = _editState.asStateFlow()

    private val _syncInProgress = MutableStateFlow<SyncState>(SyncState.Idle)
    override val syncInProgress = _syncInProgress.asStateFlow()

    private val _showSortMenuState = MutableStateFlow(false)
    override val showSortMenuState: StateFlow<Boolean> = _showSortMenuState.asStateFlow()

    private val askToDelete = MutableStateFlow(false)

    override val titlesToDelete: StateFlow<List<String>> =
        combine(
            askToDelete,
            selectedNotes,
            menuItemsState
        ) { shouldAsk, selectedIds, itemsState ->
            if (shouldAsk && itemsState is ResultData.Complete) {
                val menuItem = itemsState.data

                menuItem.filter { item ->
                    selectedIds.contains(item.id)
                }.map { item ->
                    item.title
                }
            } else {
                emptyList()
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    override val documentsState: StateFlow<ResultData<NotesUi>> by lazy {
        combine(
            selectedNotes,
            menuItemsState,
            notesArrangement
        ) { selectedNoteIds, resultData, arrangement ->
            val previewLimit = when (arrangement) {
                NotesArrangement.LIST -> 4
                NotesArrangement.GRID -> 4
                NotesArrangement.STAGGERED_GRID -> 4
            }

            resultData.map { documentList ->
                NotesUi(
                    documentUiList = documentList.map { menuItem ->
                        menuItem.toUiCard(
                            previewParser = previewParser,
                            selected = selectedNoteIds.contains(menuItem.id),
                            limit = previewLimit,
                            expanded = false,
                        )
                    },
                    notesArrangement = arrangement
                )
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, ResultData.Idle())
    }

    private val _showAddMenuState = MutableStateFlow(false)
    override val showAddMenuState: StateFlow<Boolean> = _showAddMenuState

    private val _isSyncingState = MutableStateFlow(false)
    override val isSyncingState: StateFlow<Boolean> = _isSyncingState

    private val _showAiOptionsState = MutableStateFlow(false)
    override val showAiOptionsState: StateFlow<Boolean> = _showAiOptionsState.asStateFlow()

    private val _showCreateFolderDialogState = MutableStateFlow(false)
    override val showCreateFolderDialogState: StateFlow<Boolean> = _showCreateFolderDialogState.asStateFlow()

    override val editFolderState: StateFlow<Folder?> by lazy {
        combine(
            folderController.editingFolderState,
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

    init {
        viewModelScope.launch(Dispatchers.Default) {
            // Sync delete/move events from server before loading documents
            // This ensures local state reflects any deletions/moves from other devices
            syncEventsOnStartup()

            keyboardEventFlow.collect { event ->
                when (event) {
                    KeyboardEvent.DELETE -> {
                        requestPermissionToDeleteSelection()
                    }

                    KeyboardEvent.CANCEL -> {
                        clearSelection()
                    }

                    else -> {}
                }
            }
        }
    }

    override suspend fun requestUser() {
        try {
            // Loaded with the user: the screen asks again on every visit, so the title follows
            // a change of workspace.
            workspace.value = authRepository.getWorkspace()

            user.value = if (authRepository.isLoggedIn()) {
                val user = authRepository.getUser()

                if (user.id != DISCONNECTED_USER_ID) {
                    UserState.ConnectedUser(user)
                } else {
                    UserState.UserNotReturned()
                }
            } else {
                UserState.DisconnectedUser(WriteopiaUser.disconnectedUser())
            }
        } catch (error: Exception) {
//            Log.d("ChooseNoteViewModel", "Error fetching user attributes. Error: $error")
        }
    }

    override fun handleMenuItemTap(id: String): Boolean =
        if (selectionState.value) {
            toggleSelection(id)

            true
        } else {
            false
        }

    override fun showEditMenu() {
        _editState.value = true
    }

    override suspend fun workspaceFolders(): List<Folder> =
        notesUseCase.loadFoldersForWorkspace(getWorkspaceId())

    override fun moveFolder(folderId: String, parentId: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val folder = notesUseCase.getFolderById(folderId) ?: return@launch
            if (folder.parentId == parentId) return@launch

            // updateFolder also bumps lastUpdatedAt and syncs the folder to the backend.
            folderController.updateFolder(folder.copy(parentId = parentId))
        }
    }

    override fun cancelEditMenu() {
        _editState.value = false
    }

    override fun listArrangementSelected() {
        viewModelScope.launch(Dispatchers.Default) {
            notesConfig.saveDocumentArrangementPref(NotesArrangement.LIST, getUserId())
        }
    }

    override fun gridArrangementSelected() {
        viewModelScope.launch(Dispatchers.Default) {
            notesConfig.saveDocumentArrangementPref(NotesArrangement.GRID, getUserId())
        }
    }

    override fun staggeredGridArrangementSelected() {
        viewModelScope.launch(Dispatchers.Default) {
            notesConfig.saveDocumentArrangementPref(NotesArrangement.STAGGERED_GRID, getUserId())
        }
    }

    override fun sortingSelected(orderBy: OrderBy) {
        viewModelScope.launch(Dispatchers.Default) {
            notesConfig.saveDocumentSortingPref(orderBy, getUserId())
        }
    }

    override fun copySelectedNotes() {
        viewModelScope.launch(Dispatchers.Default) {
            val duplicatedDocuments = notesUseCase.duplicateDocuments(
                selectedNotes.value.toList(),
                getUserId(),
                getWorkspaceId()
            )

            syncDocumentsToBackend(duplicatedDocuments)
        }
    }

    override fun deleteSelectedNotes() {
        val selected = selectedNotes.value

        viewModelScope.launch(Dispatchers.Default) {
            val workspaceId = getWorkspaceId()

            // Partition selected IDs into documents and folders
            val menuItems = (menuItemsState.value as? ResultData.Complete<List<MenuItem>>)
                ?.data
                ?.filter { selected.contains(it.id) }
                ?: emptyList()

            val documentIds = menuItems.filterIsInstance<Document>().map { it.id }
            val folderIds = menuItems.filterIsInstance<Folder>().map { it.id }
            val presentationIds = menuItems.filterIsInstance<PresentationMenuItem>().map { it.id }.toSet()

            // Deleting a published presentation unpublishes it: its link stops working.
            if (presentationIds.isNotEmpty()) {
                notesUseCase.unpublishPresentations(presentationIds, workspaceId).onFailure { error ->
                    _presentationError.value = error.message
                }
            }

            // Soft delete locally first (optimistic delete - items disappear from UI)
            notesUseCase.deleteNotes(selected - presentationIds, workspaceId)
            clearSelection()
            askToDelete.value = false

            // Try to sync deletion to backend (folders and documents separately)
            val syncSuccess = syncDeletionToBackend(documentIds, folderIds)

            // If backend sync succeeded, hard delete locally
            // If sync failed, items remain soft-deleted and will be retried during EventSync
            if (syncSuccess) {
                notesUseCase.hardDeleteNotes(selected - presentationIds, workspaceId)
            }
        }
    }

    /**
     * Attempts to sync deletions to backend.
     * Documents are sent to the document deletion endpoint, folders to the folder endpoint.
     * @return true if all syncs succeeded, false if any failed (offline, error, etc.)
     */
    private suspend fun syncDeletionToBackend(
        documentIds: List<String>,
        folderIds: List<String>
    ): Boolean {
        if (!authRepository.isLoggedIn()) return true // No backend to sync to
        if (authRepository.getUser().tier != Tier.PREMIUM) return true // No sync for non-premium

        val workspace = authRepository.getWorkspace() ?: return true
        // Skip sync for offline/disconnected workspace
        if (workspace.id == Workspace.disconnectedWorkspace().id) return true

        // Sync document deletions
        val documentsSuccess = if (documentIds.isNotEmpty()) {
            when (
                documentsApi.deleteDocuments(
                    documentIds = documentIds,
                    workspaceId = workspace.id
                )
            ) {
                is ResultData.Complete -> true
                is ResultData.Error -> false
                is ResultData.Idle -> true
                is ResultData.Loading -> false
                is ResultData.InProgress -> false
            }
        } else {
            true
        }

        // Sync folder deletions
        val foldersSuccess = folderIds.all { folderId ->
            when (
                documentsApi.deleteFolder(
                    folderId = folderId,
                    workspaceId = workspace.id
                )
            ) {
                is ResultData.Complete -> true
                is ResultData.Error -> false
                is ResultData.Idle -> true
                is ResultData.Loading -> false
                is ResultData.InProgress -> false
            }
        }

        return documentsSuccess && foldersSuccess
    }

    private suspend fun syncDocumentsToBackend(documents: List<Document>) {
        if (!authRepository.isLoggedIn()) return
        if (authRepository.getUser().tier != Tier.PREMIUM) return

        val workspace = authRepository.getWorkspace() ?: return
        // Skip sync for offline/disconnected workspace
        if (workspace.id == Workspace.disconnectedWorkspace().id) return

        documentsApi.sendDocuments(
            documents = documents,
            workspaceId = workspace.id
        )
    }

    /**
     * Sends the favorites changed here that the backend doesn't have yet. Only the workspace
     * open now: the selection was made in the workspace listed when it was shown. What can't
     * be sent stays recorded, and the next sync sends it.
     */
    private suspend fun sendPendingFavorites() {
        if (!authRepository.isLoggedIn()) return
        if (authRepository.getUser().tier != Tier.PREMIUM) return

        val workspace = authRepository.getWorkspace() ?: return
        documentSyncService.sendPendingFavorites(workspace.id)
    }

    override fun favoriteSelectedNotes() {
        val selectedIds = selectedNotes.value

        val selectedItems = (menuItemsState.value as? ResultData.Complete<List<MenuItem>>)
            ?.data
            ?.filter { item -> selectedIds.contains(item.id) }
        val allFavorites = selectedItems?.all { item -> item.favorite } ?: false

        // The backend keeps the favorite documents per user, behind their own endpoint: the
        // use case records the change, sent right away. A folder's favorite is part of the
        // folder: the change makes it outdated, and the next sync sends it.
        viewModelScope.launch(Dispatchers.Default) {
            val workspaceId = getWorkspaceId()
            if (allFavorites) {
                notesUseCase.unFavoriteDocuments(selectedIds, workspaceId)
            } else {
                notesUseCase.favoriteDocuments(selectedIds, workspaceId)
            }
            sendPendingFavorites()
            if (workspaceId != Workspace.disconnectedWorkspace().id) notesUseCase.syncPresentations(workspaceId)
        }
    }

    override fun summarizeDocuments() {
        if (!hasSelectedNotes.value) return

        val selectedIds = selectedNotes.value.toList()
        val documentCount = selectedIds.size
        val targetFolderId = when (notesNavigation.navigationType) {
            NotesNavigationType.FOLDER -> notesNavigation.id
            else -> Folder.ROOT_PATH
        }

        hideAiOptions()
        cancelEditMenu()
        clearSelection()

        viewModelScope.launch(Dispatchers.Default) {
            val workspaceId = getWorkspaceId()
            val userId = getUserId()
            val taskId = GenerateId.generate()

            // The summarizer picks the AI the user selected: local when configured, cloud otherwise.
            AiTaskManager.singleton().enqueueTask(
                id = taskId,
                type = AiTaskType.SUMMARIZATION,
                description = "Summarizing $documentCount document${if (documentCount > 1) "s" else ""}"
            ) {
                documentsSummarizer.summarize(
                    documentIds = selectedIds,
                    targetFolderId = targetFolderId,
                    workspaceId = workspaceId,
                    userId = userId
                )
            }
        }
    }

    override val canCreateIndex: Boolean = true

    override fun indexSelectedDocuments() {
        if (!hasSelectedNotes.value) return

        val selectedIds = selectedNotes.value.toList()
        val documentCount = selectedIds.size
        val targetFolderId = when (notesNavigation.navigationType) {
            NotesNavigationType.FOLDER -> notesNavigation.id
            else -> Folder.ROOT_PATH
        }

        hideAiOptions()
        cancelEditMenu()
        clearSelection()

        viewModelScope.launch(Dispatchers.Default) {
            val workspaceId = getWorkspaceId()
            val userId = getUserId()

            AiTaskManager.singleton().enqueueTask(
                id = GenerateId.generate(),
                type = AiTaskType.INDEX,
                description = "Indexing $documentCount document${if (documentCount > 1) "s" else ""}"
            ) {
                documentsIndexer.indexDocuments(
                    documentIds = selectedIds,
                    targetFolderId = targetFolderId,
                    workspaceId = workspaceId,
                    userId = userId
                ).map { }
            }
        }
    }

    override fun indexFolder(folderId: String) {
        cancelEditMenu()
        stopEditingFolder()

        viewModelScope.launch(Dispatchers.Default) {
            val workspaceId = getWorkspaceId()
            val userId = getUserId()
            val folderTitle = notesUseCase.getFolderById(folderId)?.title?.ifBlank { null }

            AiTaskManager.singleton().enqueueTask(
                id = GenerateId.generate(),
                type = AiTaskType.INDEX,
                description = folderTitle?.let { "Indexing \"$it\"" } ?: "Indexing the folder"
            ) {
                documentsIndexer.indexFolder(
                    folderId = folderId,
                    workspaceId = workspaceId,
                    userId = userId
                ).map { }
            }
        }
    }

    override fun showAiOptions() {
        _showAiOptionsState.value = true
    }

    override fun hideAiOptions() {
        _showAiOptionsState.value = false
    }

    override fun showSortMenu() {
        _showSortMenuState.value = true
    }

    override fun cancelSortMenu() {
        _showSortMenuState.value = false
    }

    override fun configureDirectory() {
        viewModelScope.launch(Dispatchers.Default) {
            _showLocalSyncConfigState.value =
                ConfigState.Configure(
                    path = notesConfig.loadWorkspacePath(getUserId()) ?: "",
                    syncRequest = SyncRequest.CONFIGURE
                )
        }
    }

    override fun directoryFilesAsMarkdown(path: String) {
        directoryFilesAs(path, documentToMarkdown)
        cancelEditMenu()
    }

    override fun directoryFilesAsTxt(path: String) {
        directoryFilesAs(path, documentToTxt)
        cancelEditMenu()
    }

    override fun loadFiles(filePaths: List<ExternalFile>) {
        val now = Clock.System.now()

        viewModelScope.launch(Dispatchers.Default) {
            importJsonNotes(filePaths, now)
            importMarkdownNotes(filePaths, now)
            importImages(filePaths, now)
        }
    }

    override fun hideConfigSyncMenu() {
        _showLocalSyncConfigState.value = ConfigState.Idle
    }

    override fun confirmWorkplacePath() {
        val path = _showLocalSyncConfigState.value.getPath()

        if (path != null) {
            viewModelScope.launch(Dispatchers.Default) {
                notesConfig.saveWorkspacePath(path = path, userId = getUserId())

                when (_showLocalSyncConfigState.value.getSyncRequest()) {
                    SyncRequest.WRITE -> {
                        writeWorkspaceLocally(path)
                    }

                    SyncRequest.READ_WRITE -> {
                        syncWorkplaceLocally(path)
                    }

                    SyncRequest.CONFIGURE, null -> {}
                }

                _showLocalSyncConfigState.value = ConfigState.Idle
            }
        }
    }

    override fun pathSelected(path: String) {
        _showLocalSyncConfigState.value = _showLocalSyncConfigState.value.setPath { path }
    }

    override fun onSyncLocallySelected() {
        handleStorage(::syncWorkplaceLocally, SyncRequest.READ_WRITE)
    }

    override fun onWriteLocallySelected() {
        handleStorage(::writeWorkspaceLocally, SyncRequest.WRITE)
    }

    override fun requestPermissionToDeleteSelection() {
        if (selectedNotes.value.isNotEmpty()) {
            askToDelete.value = true
        }
    }

    override fun cancelDeletion() {
        askToDelete.value = false
    }

    override fun syncFolderWithCloud() {
        viewModelScope.launch(Dispatchers.Default) {
            // Refresh happens inside syncFolder
            val workspace = authRepository.getWorkspace()
            if (
                authRepository.isLoggedIn() &&
                authRepository.getUser().tier == Tier.PREMIUM &&
                workspace != null
            ) {
                _isSyncingState.value = true
                try {
                    // Apply deletions and moves made on other devices before pushing local
                    // folders, so a folder deleted elsewhere is removed here instead of re-sent.
                    eventSync?.syncEvents(workspace.id)

                    // The whole workspace, not just this folder: the favorites and the tags
                    // gather documents from every folder, so what changed elsewhere must come
                    // wherever it is. The folder sync stays as the other choice.
                    val workspaceSync = workspaceSync?.takeIf { syncScope == SyncScope.WORKSPACE }
                    if (workspaceSync != null) {
                        workspaceSync.syncWorkspace(workspace.id)
                    } else {
                        folderSync.syncFolder(
                            folderId = notesNavigation.id,
                            workspaceId = workspace.id,
                            orderBy = orderByState.value.type
                        )
                    }
                } finally {
                    _isSyncingState.value = false
                }
            }
        }
    }

    private suspend fun syncEventsOnStartup() {
        if (eventSync == null) return
        if (!authRepository.isLoggedIn()) return
        if (authRepository.getUser().tier != Tier.PREMIUM) return

        val workspace = authRepository.getWorkspace() ?: return

        try {
            eventSync.syncEvents(workspace.id)
        } catch (e: Exception) {
            // Log but don't fail app startup
            println("Error syncing events on startup: ${e.message}")
        }
    }

    override fun newFolder() {
        showCreateFolderDialog()
    }

    override fun showCreateFolderDialog() {
        _showCreateFolderDialogState.value = true
    }

    override fun hideCreateFolderDialog() {
        _showCreateFolderDialogState.value = false
    }

    override fun createFolderWithDetails(name: String, icon: MenuItem.Icon?) {
        viewModelScope.launch(Dispatchers.Default) {
            val parentId = if (notesNavigation.navigationType == NotesNavigationType.FOLDER) {
                notesNavigation.id
            } else {
                Folder.ROOT_PATH
            }
            val workspace = authRepository.getWorkspace() ?: Workspace.disconnectedWorkspace()
            val folder = notesUseCase.createFolder(name, workspace.id, parentId, icon)
            syncFolder(folder)
            hideCreateFolderDialog()
        }
    }

    private suspend fun importJsonNotes(externalFiles: List<ExternalFile>, now: Instant) {
        val workspaceId = authRepository.getWorkspace()?.id ?: return

        externalFiles.filter { file -> file.extension == "json" }
            .map { file -> file.fullPath }
            .let(writeopiaJsonParser::readDocuments)
            .onCompletion { exception ->
                if (exception == null) {
//                        refreshNotes()
                    cancelEditMenu()
                }
            }
            .map { document ->
                document.copy(
                    parentId = notesNavigation.id,
                    id = GenerateId.generate(),
                    lastUpdatedAt = now,
                    createdAt = now,
                    workspaceId = workspaceId,
                    favorite = false
                )
            }
            .collect(notesUseCase::saveDocumentDb)
    }

    override fun showAddMenu() {
        _showAddMenuState.value = true
    }

    override fun hideAddMenu() {
        _showAddMenuState.value = false
    }

    private suspend fun importMarkdownNotes(externalFiles: List<ExternalFile>, now: Instant) {
        val workspaceId = authRepository.getWorkspace()?.id ?: return

        externalFiles.filter { file -> file.extension == "md" }
            .map { file -> file.fullPath }
            .let { files ->
                MarkdownToDocument.readDocuments(files, notesNavigation.id, getWorkspaceId())
            }
            .onCompletion { exception ->
                if (exception == null) {
//                        refreshNotes()
                    cancelEditMenu()
                }
            }
            .map { document ->
                document.copy(
                    parentId = notesNavigation.id,
                    id = GenerateId.generate(),
                    lastUpdatedAt = now,
                    createdAt = now,
                    workspaceId = workspaceId,
                    favorite = false
                )
            }
            .collect(notesUseCase::saveDocumentDb)
    }

    private suspend fun importImages(externalFiles: List<ExternalFile>, now: Instant) {
        val workspaceId = authRepository.getWorkspace()?.id ?: return

        externalFiles.filter { file -> supportedImageFiles.contains(file.extension) }
            .map { externalImage ->
                val imagePath = externalImage.fullPath

                val path = workspaceConfigRepository
                    .loadWorkspacePath(authRepository.getUser().id)
                    ?.let { workspace ->
                        SaveImage.saveLocally(
                            imagePath,
                            "$workspace/images"
                        )
                    } ?: imagePath

                Document(
                    parentId = notesNavigation.id,
                    id = GenerateId.generate(),
                    lastUpdatedAt = now,
                    createdAt = now,
                    workspaceId = workspaceId,
                    lastSyncedAt = null,
                    favorite = false,
                    title = "",
                    content = mapOf(
                        Rank.at(0) to StoryStep(type = StoryTypes.TITLE.type, text = ""),
                        Rank.at(1) to StoryStep(type = StoryTypes.IMAGE.type, path = path)
                    )
                )
            }
            .forEach { document ->
                notesUseCase.saveDocumentDb(document)
            }
    }

    private fun handleStorage(workspaceFunc: suspend (String) -> Unit, syncRequest: SyncRequest) {
        viewModelScope.launch(Dispatchers.Default) {
            val userId = getUserId()
            val workspacePath = notesConfig.loadWorkspacePath(userId)

            if (workspacePath != null && FileUtils.folderExists(workspacePath)) {
                workspaceFunc(workspacePath)
            } else {
                _showLocalSyncConfigState.value = ConfigState.Configure("", syncRequest)
            }
        }
    }

    private suspend fun syncWorkplaceLocally(path: String) {
        _syncInProgress.value = SyncState.LoadingSync

        val userId = getUserId()
        val workspaceId = getWorkspaceId()

        val currentNotes = writeopiaJsonParser.lastUpdatesById(path)?.let { lastUpdated ->
            notesUseCase.loadDocumentsForWorkspaceAfterTimeFromDb(
                workspaceId,
                userId,
                lastUpdated
            )
        } ?: notesUseCase.loadDocumentsForWorkspaceFromDb(workspaceId)

        val currentFolders = writeopiaJsonParser.lastUpdatesById(path)?.let { lastUpdated ->
            notesUseCase.loadFolderForUserAfterTime(workspaceId, lastUpdated)
        } ?: notesUseCase.loadFoldersForWorkspace(workspaceId)

        documentToJson.writeDocuments(
            documents = currentFolders + currentNotes,
            path = path,
            usePath = true
        )

        writeopiaJsonParser.readAllFolders(path)
            .collect(notesUseCase::updateFolder)

        writeopiaJsonParser.readAllDocuments(path)
            .onCompletion {
                delay(150)
                _syncInProgress.value = SyncState.Idle
            }
            .collect(notesUseCase::saveDocumentDb)
    }

    private suspend fun writeWorkspaceLocally(path: String) {
        _syncInProgress.value = SyncState.LoadingWrite

        val userId = getUserId()
        val workspaceId = getWorkspaceId()

        val currentNotes = writeopiaJsonParser.lastUpdatesById(path)?.let { lastUpdated ->
            notesUseCase.loadDocumentsForWorkspaceAfterTimeFromDb(
                workspaceId,
                userId,
                lastUpdated
            )
        } ?: run {
            notesUseCase.loadDocumentsForWorkspaceFromDb(userId)
        }

        val currentFolders = writeopiaJsonParser.lastUpdatesById(path)?.let { lastUpdated ->
            notesUseCase.loadFolderForUserAfterTime(workspaceId, lastUpdated)
        } ?: notesUseCase.loadFoldersForWorkspace(workspaceId)

        documentToJson.writeDocuments(
            documents = currentFolders + currentNotes,
            path = path,
            writeConfigFile = true,
            usePath = true
        )

        delay(150)
        _syncInProgress.value = SyncState.Idle
    }

    private fun directoryFilesAs(path: String, documentWriter: DocumentWriter) {
        viewModelScope.launch(Dispatchers.Default) {
            val data = notesUseCase.loadDocumentsForWorkspaceFromDb(getWorkspaceId())
            documentWriter.writeDocuments(data, path, usePath = true)
        }
    }

    private suspend fun getUserId(): String = authRepository.getUser().id

    private suspend fun getWorkspaceId(): String =
        authRepository.getWorkspace()?.id ?: Workspace.disconnectedWorkspace().id
}
