package io.writeopia.notemenu.viewmodel.onlybe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskType
import io.writeopia.analytics.Analytics
import io.writeopia.analytics.AnalyticsTracker
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.common.utils.NotesNavigationType
import io.writeopia.common.utils.icons.IconChange
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.commonui.extensions.toUiCard
import io.writeopia.core.configuration.models.NotesArrangement
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.api.GenerateSummaryApiResult
import io.writeopia.core.folders.repository.MenuItemsRepository
import io.writeopia.sdk.serialization.request.DocumentSyncInfo
import io.writeopia.notemenu.ui.dto.NotesUi
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel
import io.writeopia.notemenu.viewmodel.ConfigState
import io.writeopia.notemenu.viewmodel.FolderController
import io.writeopia.notemenu.viewmodel.FolderMove
import io.writeopia.notemenu.viewmodel.SyncState
import io.writeopia.notemenu.viewmodel.UserState
import io.writeopia.notemenu.viewmodel.pathTo
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.DocumentTag
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.files.ExternalFile
import io.writeopia.sdk.models.sorting.OrderBy
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.utils.map
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.preview.PreviewParser
import io.writeopia.sdk.serialization.data.IconApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * ViewModel that only interacts with the backend, without any local database operations.
 * All data is fetched from and sent to the backend API.
 */
@OptIn(ExperimentalTime::class)
internal class OnlyBackendChooseNoteKmpViewModel(
    private val documentsApi: DocumentsApi,
    private val authRepository: AuthRepository,
    private val menuItemsRepository: MenuItemsRepository,
    private val notesNavigation: NotesNavigation = NotesNavigation.Root,
    private val previewParser: PreviewParser = PreviewParser(),
    private val analyticsTracker: AnalyticsTracker = Analytics,
) : ChooseNoteViewModel, ViewModel(), FolderController {

    // Use the shared repository's state flow
    override val menuItemsPerFolderId: StateFlow<Map<String, List<MenuItem>>> =
        menuItemsRepository.menuItemsPerFolderId

    private val _menuItemsState = MutableStateFlow<ResultData<List<MenuItem>>>(ResultData.Loading())
    override val menuItemsState: StateFlow<ResultData<List<MenuItem>>> =
        _menuItemsState.asStateFlow()

    private val _selectedNotes = MutableStateFlow<Set<String>>(emptySet())
    override val selectedNotes: StateFlow<Set<String>> = _selectedNotes.asStateFlow()

    override val selectionHasFolders: StateFlow<Boolean> by lazy {
        combine(selectedNotes, menuItemsState) { selectedIds, items ->
            (items as? ResultData.Complete<List<MenuItem>>)
                ?.data
                ?.any { item -> item is Folder && selectedIds.contains(item.id) }
                ?: false
        }.stateIn(viewModelScope, SharingStarted.Lazily, false)
    }

    override val currentFolderId: String get() = notesNavigation.id

    override val hasSelectedNotes: StateFlow<Boolean> by lazy {
        _selectedNotes.stateIn(viewModelScope, SharingStarted.Lazily, emptySet())
            .let { flow ->
                MutableStateFlow(false).also { result ->
                    viewModelScope.launch {
                        flow.collect { selected ->
                            result.value = selected.isNotEmpty()
                        }
                    }
                }
            }
    }

    private val _userName = MutableStateFlow<UserState<String>>(UserState.Idle())
    override val userName: StateFlow<UserState<String>> = _userName.asStateFlow()

    private val _workspaceName = MutableStateFlow<String?>(null)
    override val workspaceName: StateFlow<String?> = _workspaceName.asStateFlow()

    override val currentFolderTitle: StateFlow<String?> = MutableStateFlow(
        when (notesNavigation) {
            NotesNavigation.Favorites -> "Favorites"
            is NotesNavigation.Tag -> "Tag"
            else -> null
        }
    )

    // Editing, moving and deleting the current folder is not offered in the backend only mode.
    override val currentFolder: StateFlow<Folder?> = MutableStateFlow(null)

    // The backend only mode has no tag catalogue to name the tag with.
    override val currentTag: StateFlow<DocumentTag?> = MutableStateFlow(null)

    // Asked to the backend: the cached items only hold the folders visited on the way down, so
    // they are not enough when the app starts straight inside a folder.
    private val _folderPath = MutableStateFlow<List<Folder>>(emptyList())
    override val folderPath: StateFlow<List<Folder>> = _folderPath.asStateFlow()

    private val _notesArrangement = MutableStateFlow(NotesArrangement.GRID)
    override val notesArrangement: StateFlow<NotesArrangement> = _notesArrangement.asStateFlow()

    private val _orderByState = MutableStateFlow(OrderBy.UPDATE)
    override val orderByState: StateFlow<OrderBy> = _orderByState.asStateFlow()

    private val _editState = MutableStateFlow(false)
    override val editState: StateFlow<Boolean> = _editState.asStateFlow()

    private val _showSortMenuState = MutableStateFlow(false)
    override val showSortMenuState: StateFlow<Boolean> = _showSortMenuState.asStateFlow()

    private val _showLocalSyncConfigState = MutableStateFlow<ConfigState>(ConfigState.Idle)
    override val showLocalSyncConfigState: StateFlow<ConfigState> =
        _showLocalSyncConfigState.asStateFlow()

    private val _syncInProgress = MutableStateFlow<SyncState>(SyncState.Idle)
    override val syncInProgress: StateFlow<SyncState> = _syncInProgress.asStateFlow()

    private val _titlesToDelete = MutableStateFlow<List<String>>(emptyList())
    override val titlesToDelete: StateFlow<List<String>> = _titlesToDelete.asStateFlow()

    private val _showAddMenuState = MutableStateFlow(false)
    override val showAddMenuState: StateFlow<Boolean> = _showAddMenuState.asStateFlow()

    // Everything is read from the backend directly: there is no sync step to show.
    override val isSyncingState: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

    private val _showAiOptionsState = MutableStateFlow(false)
    override val showAiOptionsState: StateFlow<Boolean> = _showAiOptionsState.asStateFlow()

    private val _showCreateFolderDialogState = MutableStateFlow(false)
    override val showCreateFolderDialogState: StateFlow<Boolean> = _showCreateFolderDialogState.asStateFlow()

    private val _editFolderState = MutableStateFlow<MenuItemUi.FolderUi?>(null)
    override val editFolderState: StateFlow<Folder?> by lazy {
        _editFolderState.map { folderUi ->
            folderUi?.let {
                Folder(
                    id = it.documentId,
                    parentId = it.parentId,
                    title = it.title,
                    createdAt = Clock.System.now(),
                    lastUpdatedAt = Clock.System.now(),
                    workspaceId = "",
                    favorite = it.isFavorite,
                    icon = it.icon,
                    itemCount = it.itemsCount
                )
            }
        }.stateIn(viewModelScope, SharingStarted.Lazily, null)
    }

    override val documentsState: StateFlow<ResultData<NotesUi>> by lazy {
        combine(
            _selectedNotes,
            _menuItemsState,
            _notesArrangement
        ) { selectedNoteIds, resultData, arrangement ->
            val previewLimit = 4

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

    private val askToDelete = MutableStateFlow(false)

    init {
        // Set up titlesToDelete based on askToDelete and selection
        viewModelScope.launch {
            combine(
                askToDelete,
                _selectedNotes,
                _menuItemsState
            ) { shouldAsk, selectedIds, itemsState ->
                if (shouldAsk && itemsState is ResultData.Complete) {
                    itemsState.data
                        .filter { item -> selectedIds.contains(item.id) }
                        .map { item -> item.title }
                } else {
                    emptyList()
                }
            }.collect { titles ->
                _titlesToDelete.value = titles
            }
        }

        // Initial load
        loadFolderContents()
        loadFolderPath()
    }

    private fun loadFolderPath() {
        if (notesNavigation !is NotesNavigation.Folder) return

        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: Workspace.disconnectedWorkspace()
            val result = documentsApi.getFolderPath(notesNavigation.id, workspace.id)

            _folderPath.value = when (result) {
                is ResultData.Complete -> result.data
                // Offline or failing: whatever the visited folders tell is better than nothing.
                else -> menuItemsPerFolderId.value.pathTo(notesNavigation.id)
            }
        }
    }

    private fun loadFolderContents() {
        viewModelScope.launch(Dispatchers.Default) {
            _menuItemsState.value = ResultData.Loading()

            val workspace = authRepository.getWorkspace() ?: Workspace.disconnectedWorkspace()

            val folderId = when (notesNavigation) {
                is NotesNavigation.Folder -> notesNavigation.id
                NotesNavigation.Root, NotesNavigation.Favorites, is NotesNavigation.Tag -> Folder.ROOT_PATH
            }

            // Use the shared repository to load folder contents
            val result = menuItemsRepository.loadFolderContents(folderId, workspace.id)

            if (result is ResultData.Complete) {
                val allItems = result.data

                // Filter for favorites if needed
                val pageItems = when (notesNavigation) {
                    NotesNavigation.Favorites -> allItems.filter { it.favorite }
                    is NotesNavigation.Tag ->
                        allItems.filter { item -> (item as? Document)?.tagIds?.contains(notesNavigation.id) == true }
                    else -> allItems
                }

                _menuItemsState.value = ResultData.Complete(pageItems)
            } else {
                _menuItemsState.value = ResultData.Error()
            }
        }
    }

    override suspend fun requestUser() {
        try {
            _workspaceName.value = authRepository.getWorkspace()?.name

            if (authRepository.isLoggedIn()) {
                val user = authRepository.getUser()
                _userName.value = UserState.ConnectedUser(user.name)
            } else {
                _userName.value = UserState.DisconnectedUser(WriteopiaUser.disconnectedUser().name)
            }
        } catch (error: Exception) {
            _userName.value = UserState.Idle()
        }
    }

    override fun handleMenuItemTap(id: String): Boolean =
        if (_selectedNotes.value.isNotEmpty()) {
            toggleSelection(id)
            true
        } else {
            false
        }

    override fun moveFolder(folderId: String, parentId: String) {}

    // Only the folders loaded so far are known here: this ViewModel has no local database.
    override suspend fun workspaceFolders(): List<Folder> =
        menuItemsPerFolderId.value.values.flatten().filterIsInstance<Folder>()

    override fun showEditMenu() {
        _editState.value = true
    }

    override fun cancelEditMenu() {
        _editState.value = false
    }

    override fun showSortMenu() {
        _showSortMenuState.value = true
    }

    override fun cancelSortMenu() {
        _showSortMenuState.value = false
    }

    override fun showAddMenu() {
        _showAddMenuState.value = true
    }

    override fun hideAddMenu() {
        _showAddMenuState.value = false
    }

    override fun listArrangementSelected() {
        _notesArrangement.value = NotesArrangement.LIST
    }

    override fun gridArrangementSelected() {
        _notesArrangement.value = NotesArrangement.GRID
    }

    override fun staggeredGridArrangementSelected() {
        _notesArrangement.value = NotesArrangement.STAGGERED_GRID
    }

    @OptIn(ExperimentalTime::class)
    override fun sortingSelected(orderBy: OrderBy) {
        _orderByState.value = orderBy
        // Re-sort the current items
        val currentState = _menuItemsState.value
        if (currentState is ResultData.Complete) {
            val sorted = when (orderBy) {
                OrderBy.CREATE -> currentState.data.sortedByDescending { it.createdAt }
                OrderBy.UPDATE -> currentState.data.sortedByDescending { it.lastUpdatedAt }
                OrderBy.NAME -> currentState.data.sortedBy { it.title.lowercase() }
            }
            _menuItemsState.value = ResultData.Complete(sorted)
        }
    }

    override fun copySelectedNotes() {
        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch
            val selectedIds = _selectedNotes.value.toList()

            if (selectedIds.isEmpty()) return@launch

            val result = documentsApi.cloneDocuments(selectedIds, workspace.id)

            if (result is ResultData.Complete) {
                clearSelection()
                loadFolderContents()
            }
        }
    }

    override fun deleteSelectedNotes() {
        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch
            val selectedIds = _selectedNotes.value

            // Separate folders and documents based on current menu items
            val currentItems = (_menuItemsState.value as? ResultData.Complete)?.data ?: emptyList()
            val folderIds = mutableListOf<String>()
            val documentIds = mutableListOf<String>()

            selectedIds.forEach { id ->
                val item = currentItems.find { it.id == id }
                when (item) {
                    is Folder -> folderIds.add(id)
                    else -> documentIds.add(id)
                }
            }

            // Delete folders via API (recursive deletion on backend)
            folderIds.forEach { folderId ->
                documentsApi.deleteFolder(folderId, workspace.id)
            }

            // Delete documents via API
            if (documentIds.isNotEmpty()) {
                documentsApi.deleteDocuments(documentIds, workspace.id)
            }

            clearSelection()
            askToDelete.value = false

            // Refresh the content
            loadFolderContents()
        }
    }

    override fun favoriteSelectedNotes() {
        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch
            val selectedIds = _selectedNotes.value

            // Check if all selected notes are already favorited
            val currentItems = (_menuItemsState.value as? ResultData.Complete)?.data ?: emptyList()
            val allFavorites = currentItems
                .filter { selectedIds.contains(it.id) }
                .all { it.favorite }

            // Toggle: if all are favorites, unfavorite them; otherwise favorite them
            val newFavoriteState = !allFavorites

            selectedIds.forEach { id ->
                documentsApi.favoriteDocument(id, newFavoriteState, workspace.id)
            }

            clearSelection()
            loadFolderContents()
        }
    }

    override fun summarizeDocuments() {
        if (!hasSelectedNotes.value) return

        val selectedIds = selectedNotes.value.toList()
        val documentCount = selectedIds.size
        hideAiOptions()
        clearSelection()

        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch
            val taskId = GenerateId.generate()

            val targetFolderId = when (notesNavigation.navigationType) {
                NotesNavigationType.FOLDER -> notesNavigation.id
                else -> Folder.ROOT_PATH
            }

            val documents = selectedIds.map { documentId ->
                DocumentSyncInfo(documentId = documentId, lastSyncedAt = null)
            }

            AiTaskManager.singleton().enqueueTask(
                id = taskId,
                type = AiTaskType.SUMMARIZATION,
                description = "Summarizing $documentCount document${if (documentCount > 1) "s" else ""}"
            ) {
                val result = documentsApi.generateSummary(
                    documents = documents,
                    targetFolderId = targetFolderId,
                    workspaceId = workspace.id,
                    summaryTitle = null,
                    model = null,
                    ignoreSyncCheck = true
                )

                when (result) {
                    is GenerateSummaryApiResult.Success -> {
                        // Refresh the folder contents to show the new summary document
                        loadFolderContents()
                        Result.success(Unit)
                    }
                    is GenerateSummaryApiResult.NeedsSync -> {
                        Result.failure(Exception("Documents need sync"))
                    }
                    is GenerateSummaryApiResult.GenAiUnavailable -> {
                        Result.failure(Exception("GenAI is not available"))
                    }
                    is GenerateSummaryApiResult.Error -> {
                        Result.failure(Exception(result.message ?: "Unknown error"))
                    }
                }
            }
        }
    }

    override fun showAiOptions() {
        _showAiOptionsState.value = true
    }

    override fun hideAiOptions() {
        _showAiOptionsState.value = false
    }

    override fun requestPermissionToDeleteSelection() {
        if (_selectedNotes.value.isNotEmpty()) {
            askToDelete.value = true
        }
    }

    override fun cancelDeletion() {
        askToDelete.value = false
    }

    override fun syncFolderWithCloud() {
        // Already using backend, just refresh
        loadFolderContents()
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
            val workspace = authRepository.getWorkspace() ?: return@launch

            val parentId = when (notesNavigation.navigationType) {
                NotesNavigationType.FOLDER -> notesNavigation.id
                else -> Folder.ROOT_PATH
            }

            val iconApi = icon?.let { IconApi(label = it.label, tint = it.tint) }

            val result = documentsApi.createFolder(
                parentFolderId = parentId,
                title = name,
                workspaceId = workspace.id,
                icon = iconApi
            )

            if (result is ResultData.Complete) {
                analyticsTracker.capture("folder_created", mapOf("folder_id" to result.data.id))
                // Fetch the contents of the newly created folder
                documentsApi.getFolderContentsPreview(result.data.id, workspace.id)
                // Refresh the parent folder contents
                loadFolderContents()
            }
        }
    }

    // FolderController implementation
    override fun addFolder(parentId: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch

            val result = documentsApi.createFolder(
                parentFolderId = parentId,
                title = "Untitled",
                workspaceId = workspace.id
            )

            if (result is ResultData.Complete) {
                analyticsTracker.capture("folder_created", mapOf("folder_id" to result.data.id))
                documentsApi.getFolderContentsPreview(result.data.id, workspace.id)
                loadFolderContents()
            }
        }
    }

    override fun editFolder(folder: MenuItemUi.FolderUi) {
        _editFolderState.value = folder
    }

    override fun updateFolder(folderEdit: Folder) {
        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch

            val iconApi = folderEdit.icon?.let { icon ->
                IconApi(label = icon.label, tint = icon.tint)
            }

            val result = documentsApi.updateFolder(
                folderId = folderEdit.id,
                workspaceId = workspace.id,
                title = folderEdit.title,
                icon = iconApi,
                favorite = folderEdit.favorite
            )

            if (result is ResultData.Complete) {
                stopEditingFolder()
                loadFolderContents()
                loadFolderPath()
            }
        }
    }

    override fun deleteFolder(id: String, onDeleted: () -> Unit) {
        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch

            // On failure the folder stays, and so does the dialog that asked to delete it.
            if (documentsApi.deleteFolder(id, workspace.id) !is ResultData.Complete) return@launch

            stopEditingFolder()
            withContext(Dispatchers.Main) { onDeleted() }
            loadFolderContents()
        }
    }

    override fun stopEditingFolder() {
        _editFolderState.value = null
    }

    override fun syncFolder(folder: Folder) {
        // No-op: this ViewModel directly uses the backend API, folders are already synced on creation
    }

    private val _moveSelectionState = MutableStateFlow(false)
    override val moveSelectionState: StateFlow<Boolean> = _moveSelectionState.asStateFlow()

    override fun showMoveSelection() {
        if (_selectedNotes.value.isNotEmpty()) {
            _moveSelectionState.value = true
        }
    }

    override fun hideMoveSelection() {
        _moveSelectionState.value = false
    }

    override fun moveSelectionTo(parentId: String) {
        val ids = _selectedNotes.value - parentId
        _moveSelectionState.value = false
        if (ids.isEmpty()) return

        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch
            val items = (menuItemsState.value as? ResultData.Complete<List<MenuItem>>)
                ?.data
                ?.filter { item -> ids.contains(item.id) }
                ?: emptyList()

            _menuItemsState.value = ResultData.Loading()
            items.forEach { item ->
                when (item) {
                    is Folder -> documentsApi.moveFolder(item.id, parentId, workspace.id)
                    else -> documentsApi.moveDocument(item.id, parentId, workspace.id)
                }
            }
            _selectedNotes.value = emptySet()
            loadFolderContents()
        }
    }

    override fun moveToFolder(menuItemUi: MenuItemUi, parentId: String) {
        if (menuItemUi.documentId == parentId) return

        viewModelScope.launch(Dispatchers.Default) {
            _menuItemsState.value = ResultData.Loading()

            val workspace = authRepository.getWorkspace()

            if (workspace != null) {
                when (menuItemUi) {
                    is MenuItemUi.FolderUi -> {
                        documentsApi.moveFolder(menuItemUi.documentId, parentId, workspace.id)
                    }
                    is MenuItemUi.DocumentUi -> {
                        documentsApi.moveDocument(menuItemUi.documentId, parentId, workspace.id)
                    }
                    // The web app lists no published presentations.
                    is MenuItemUi.PresentationUi -> {}
                }

                // Refresh the folder contents to update the UI
                loadFolderContents()
            }
        }
    }

    // Moves go straight to the backend here and aren't offered to be undone.
    override val lastMoveState: StateFlow<FolderMove?> = MutableStateFlow(null)

    override fun undoMove(move: FolderMove) {}

    override fun dismissMove(move: FolderMove) {}

    override fun changeIcons(menuItemId: String, icon: String, tint: Int, iconChange: IconChange) {
        viewModelScope.launch(Dispatchers.Default) {
            val workspace = authRepository.getWorkspace() ?: return@launch

            when (iconChange) {
                IconChange.FOLDER -> {
                    val iconApi = IconApi(label = icon, tint = tint)
                    val result = documentsApi.updateFolder(
                        folderId = menuItemId,
                        workspaceId = workspace.id,
                        icon = iconApi
                    )

                    if (result is ResultData.Complete) {
                        loadFolderContents()
                    }
                }

                IconChange.DOCUMENT -> {
                    // Would need an update document icon API endpoint
                }
            }
        }
    }

    override fun toggleSelection(id: String) {
        if (_selectedNotes.value.contains(id)) {
            _selectedNotes.value -= id
        } else {
            _selectedNotes.value += id
        }
    }

    override fun onDocumentSelected(id: String, selected: Boolean) {
        if (selected) {
            _selectedNotes.value += id
        } else {
            _selectedNotes.value -= id
        }
    }

    override fun clearSelection() {
        _selectedNotes.value = emptySet()
    }

    // Local sync operations - not supported in backend-only mode
    override fun configureDirectory() {
        // Not supported
    }

    override fun directoryFilesAsMarkdown(path: String) {
        // Not supported
    }

    override fun directoryFilesAsTxt(path: String) {
        // Not supported
    }

    override fun loadFiles(filePaths: List<ExternalFile>) {
        // Not supported
    }

    override fun onSyncLocallySelected() {
        // Not supported
    }

    override fun onWriteLocallySelected() {
        // Not supported
    }

    override fun hideConfigSyncMenu() {
        _showLocalSyncConfigState.value = ConfigState.Idle
    }

    override fun pathSelected(path: String) {
        // Not supported
    }

    override fun confirmWorkplacePath() {
        // Not supported
    }
}
