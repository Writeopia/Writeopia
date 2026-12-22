package io.writeopia.global.shell.viewmodel

import io.writeopia.account.ui.CloudAiUsageState
import io.writeopia.app.dto.SearchUserApi
import io.writeopia.common.utils.download.DownloadState
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.controller.LocalAiConfigController
import io.writeopia.model.AiProvider
import io.writeopia.sdk.models.document.Folder
import io.writeopia.notemenu.viewmodel.FolderController
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.auth.core.manager.DeleteWorkspaceError
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface GlobalShellViewModel : FolderController, LocalAiConfigController {
    val sideMenuItems: StateFlow<List<MenuItemUi>>

    val showSideMenuState: StateFlow<Float>

    val highlightItem: StateFlow<String?>

    val menuItemsPerFolderId: StateFlow<Map<String, List<MenuItem>>>

    val editFolderState: StateFlow<Folder?>

    val showSettingsState: StateFlow<Boolean>

    val showSearchDialog: StateFlow<Boolean>

    val workspaceLocalPath: StateFlow<String>

    val userState: StateFlow<WriteopiaUser>

    val showDeleteConfirmation: StateFlow<Boolean>

    val lastWorkspaceSync: StateFlow<ResultData<String>>

    /** Whether any sync with the backend is running, so the shell can show a spinner. */
    val isSyncingState: StateFlow<Boolean>

    /**
     * Whether content picked in the side menu is loading from the backend (a document opening,
     * a folder expanding), for the spinner by the folders.
     */
    val isLoadingContentState: StateFlow<Boolean>

    val isAutoSyncEnabled: StateFlow<Boolean>

    val availableWorkspaces: StateFlow<ResultData<List<Workspace>>>

    val workspaceToEdit: Flow<Workspace?>

    val usersOfWorkspaceToEdit: Flow<ResultData<List<String>>>

    val userSearchQuery: StateFlow<String>

    val userSearchResults: StateFlow<ResultData<List<SearchUserApi>>>

    val exportWorkspaceState: StateFlow<ResultData<Unit>>

    val logoutInProgress: StateFlow<Boolean>

    val deleteAccountInProgress: StateFlow<Boolean>

    /**
     * The workspace open in the app, the one the danger zone deletes, as the backend lists it
     * (with the user's role). Null until known.
     */
    val currentWorkspace: StateFlow<Workspace?>

    /** True while the current workspace is being deleted on the backend. */
    val deleteWorkspaceInProgress: StateFlow<Boolean>

    /** Why the last workspace deletion failed. Cleared when a new attempt starts. */
    val deleteWorkspaceError: StateFlow<DeleteWorkspaceError?>

    override val localAiSelectedModelState: StateFlow<String>

    override val localAiUrl: StateFlow<String>

    override val modelsForUrl: StateFlow<ResultData<List<String>>>

    override val downloadModelState: StateFlow<ResultData<DownloadState>>

    val cloudAiUsageState: StateFlow<CloudAiUsageState>

    /** The AI the user picked to answer the AI commands, local or cloud. */
    val aiProviderState: StateFlow<AiProvider>

    /** The providers the user can pick right now, in the order shown. No cloud while offline. */
    val aiProviderChoices: StateFlow<List<AiProvider>>

    /** True with a session in an online workspace: the cloud AI and its usage can be reached. */
    val isCloudAiAvailable: StateFlow<Boolean>

    override val autoConfigureState: StateFlow<ResultData<Unit>>

    fun init()

    fun loadCloudAiUsage()

    fun selectAiProvider(provider: AiProvider)

    fun expandFolder(id: String)

    fun toggleSideMenu()

    fun showSettings()

    fun hideSettings()

    /** Easter egg: creates the document about the writer of the version and reports it. */
    fun createVersionEasterEgg(onCreated: (id: String, title: String) -> Unit)

    fun saveMenuWidth()

    fun moveSideMenu(width: Float)

    fun showSearch()

    fun hideSearch()

    /**
     * The route the navigation is showing, so the search shortcut (Cmd/Ctrl+F) opens the global
     * search only on the documents menu: elsewhere the shortcut belongs to the screen (the editor
     * searches inside the document).
     */
    fun onDestinationChanged(route: String?)

    fun changeWorkspaceLocalPath(path: String)

    fun logout(onSuccessSideEffect: () -> Unit)

    fun changeWorkspace(sideEffect: () -> Unit)

    fun dismissDeleteConfirm()

    fun showDeleteConfirm()

    fun syncWorkspace()

    fun toggleAutoSync(enabled: Boolean)

    fun deleteAccount(sideEffect: () -> Unit)

    /**
     * Deletes [workspaceId] (the workspace the user confirmed) with all its content, for every
     * member, then leaves it. [sideEffect] runs only when it worked.
     */
    fun deleteWorkspace(workspaceId: String, sideEffect: () -> Unit)

    fun addUserToTeam(username: String)

    fun onUserSearchQueryChange(query: String)

    fun onUserSuggestionSelect(user: SearchUserApi)

    fun selectWorkspaceToManage(workspaceId: String)

    fun exportWorkspace(workspaceId: String)

    fun resetExportState()

    override fun changeLocalAiUrl(url: String)

    override fun selectLocalAiModel(model: String)

    override fun retryModels()

    override fun modelToDownload(model: String, onComplete: () -> Unit)

    override fun deleteModel(model: String)

    override fun autoConfigure()
}
