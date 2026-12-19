package io.writeopia.notemenu.viewmodel

import io.writeopia.core.configuration.models.NotesArrangement
import io.writeopia.notemenu.ui.dto.NotesUi
import io.writeopia.sdk.models.document.DocumentTag
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.files.ExternalFile
import io.writeopia.sdk.models.sorting.OrderBy
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

interface ChooseNoteViewModel : FolderController {
    val hasSelectedNotes: StateFlow<Boolean>

    /** The folder shown (the root, a folder or the favorites), where the items can't be moved to. */
    val currentFolderId: String

    /**
     * True while a folder or a published presentation is part of the selection: they can't be
     * duplicated nor summarized.
     */
    val selectionHasFolders: StateFlow<Boolean>

    val userName: StateFlow<UserState<String>>

    /** The name of the selected workspace, for the title of the root screen. Null until loaded. */
    val workspaceName: StateFlow<String?>

    /**
     * Title of the folder currently being displayed. Null when in the root of the workspace.
     */
    val currentFolderTitle: StateFlow<String?>

    /**
     * The folder currently being displayed. Null when not inside a folder (root or favorites).
     */
    val currentFolder: StateFlow<Folder?>

    /** The tag whose documents are displayed. Null everywhere but on a tag screen. */
    val currentTag: StateFlow<DocumentTag?>

    /**
     * The folders from the root down to the one displayed, for the breadcrumb. Empty when not
     * inside a folder (root or favorites).
     */
    val folderPath: StateFlow<List<Folder>>

    val documentsState: StateFlow<ResultData<NotesUi>>

    /** Why the last unpublish failed; null when nothing to say. */
    val presentationError: StateFlow<String?> get() = NO_ERROR

    /** Takes a published presentation down: its link stops working for everyone. */
    fun unpublishPresentation(id: String) {}

    fun clearPresentationError() {}

    /** Edits the texts of the presentations made by the cloud AI; null where there is no backend. */
    val presentationEditor: PresentationEditor? get() = null

    /** Opens the edit screen of a presentation. */
    fun editPresentation(id: String, title: String) {
        presentationEditor?.open(id, title)
    }

    val menuItemsPerFolderId: StateFlow<Map<String, List<MenuItem>>>

    val menuItemsState: StateFlow<ResultData<List<MenuItem>>>

    val notesArrangement: StateFlow<NotesArrangement>

    val orderByState: StateFlow<OrderBy>

    val editState: StateFlow<Boolean>

    val showSortMenuState: StateFlow<Boolean>

    val showLocalSyncConfigState: StateFlow<ConfigState>

    val syncInProgress: StateFlow<SyncState>

    val titlesToDelete: StateFlow<List<String>>

    val showAddMenuState: StateFlow<Boolean>

    val editFolderState: StateFlow<Folder?>

    val showAiOptionsState: StateFlow<Boolean>

    val showCreateFolderDialogState: StateFlow<Boolean>

    /** Whether the folder is being synced with the backend right now. */
    val isSyncingState: StateFlow<Boolean>

    //    fun requestDocuments(force: Boolean)
    fun handleMenuItemTap(id: String): Boolean

    suspend fun requestUser()

    fun showEditMenu()

    fun showSortMenu()

    fun showAddMenu()

    fun hideAddMenu()

    fun cancelEditMenu()

    fun cancelSortMenu()

    fun directoryFilesAsMarkdown(path: String)

    fun directoryFilesAsTxt(path: String)

    fun loadFiles(filePaths: List<ExternalFile>)

    fun onSyncLocallySelected()

    fun configureDirectory()

    fun onWriteLocallySelected()

    fun listArrangementSelected()

    fun gridArrangementSelected()

    fun staggeredGridArrangementSelected()

    fun sortingSelected(orderBy: OrderBy)

    fun copySelectedNotes()

    fun deleteSelectedNotes()

    fun favoriteSelectedNotes()

    fun summarizeDocuments()

    /**
     * True where an index can be written: a new document with a card for each document of a
     * folder or of the selection. Not on the web, which keeps no documents of its own.
     */
    val canCreateIndex: Boolean get() = false

    /** Writes an index of the selected documents in the folder shown. */
    fun indexSelectedDocuments() {}

    /** Writes an index of the documents right inside [folderId], in that folder. */
    fun indexFolder(folderId: String) {}

    fun showAiOptions()

    fun hideAiOptions()

    fun hideConfigSyncMenu()

    fun pathSelected(path: String)

    fun confirmWorkplacePath()

    fun requestPermissionToDeleteSelection()

    fun cancelDeletion()

    fun syncFolderWithCloud()

    fun newFolder()

    fun showCreateFolderDialog()

    fun hideCreateFolderDialog()

    fun createFolderWithDetails(name: String, icon: MenuItem.Icon?)

    /** Every folder of the workspace, for the picker of where the selected items or a folder go. */
    suspend fun workspaceFolders(): List<Folder>

    /** Moves the folder [folderId] into [parentId]. */
    fun moveFolder(folderId: String, parentId: String)
}

sealed interface UserState<T> {
    class Idle<T> : UserState<T>

    class Loading<T> : UserState<T>

    class ConnectedUser<T>(val data: T) : UserState<T>

    class UserNotReturned<T> : UserState<T>

    class DisconnectedUser<T>(val data: T) : UserState<T>
}

fun <T, R> UserState<T>.map(fn: (T) -> R): UserState<R> =
    when (this) {
        is UserState.ConnectedUser -> UserState.ConnectedUser(fn(this.data))
        is UserState.Idle -> UserState.Idle()
        is UserState.Loading -> UserState.Loading()
        is UserState.DisconnectedUser -> UserState.DisconnectedUser(fn(this.data))
        is UserState.UserNotReturned -> UserState.UserNotReturned()
    }

sealed interface SyncState {
    data object LoadingSync : SyncState

    data object LoadingWrite : SyncState

    data object Idle : SyncState
}

sealed interface ConfigState {

    data class Configure(val path: String, val syncRequest: SyncRequest) : ConfigState

    data object Idle : ConfigState
}

enum class SyncRequest {
    WRITE,
    READ_WRITE,
    CONFIGURE
}

fun ConfigState.setPath(func: () -> String): ConfigState =
    when (this) {
        is ConfigState.Configure -> ConfigState.Configure(func(), this.syncRequest)
        ConfigState.Idle -> ConfigState.Idle
    }

fun ConfigState.getPath(): String? =
    when (this) {
        is ConfigState.Configure -> this.path
        ConfigState.Idle -> null
    }

fun ConfigState.getSyncRequest(): SyncRequest? =
    when (this) {
        is ConfigState.Configure -> syncRequest
        ConfigState.Idle -> null
    }

fun StateFlow<NotesArrangement>.toNumberDesktop() =
    map { notesArrangement ->
        when (notesArrangement) {
            NotesArrangement.STAGGERED_GRID -> 0
            NotesArrangement.GRID -> 1
            NotesArrangement.LIST -> 2
        }
    }

private val NO_ERROR: StateFlow<String?> = MutableStateFlow(null)
