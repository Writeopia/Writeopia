package io.writeopia.notemenu.ui.screen.menu

import io.writeopia.commonui.presentations.rememberPresentationOpener
import io.writeopia.notemenu.ui.screen.configuration.molecules.PresentationChange
import io.writeopia.notemenu.ui.screen.configuration.molecules.PresentationChangeDialog
import io.writeopia.notemenu.ui.screen.presentation.PresentationEditHost
import io.writeopia.notemenu.ui.screen.configuration.molecules.PresentationOptionsSheet
import io.writeopia.commonui.dtos.MenuItemUi
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.writeopia.commonui.LocalScrollAwareState
import io.writeopia.commonui.ScrollAwareTopBar
import io.writeopia.commonui.splitForTopBar
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.resources.WrStrings
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.ai.task.ui.AiOptionsSheet
import io.writeopia.notemenu.ui.screen.FolderSharedKeys
import io.writeopia.notemenu.ui.screen.configuration.molecules.FolderOptionsSheet
import io.writeopia.notemenu.ui.screen.configuration.molecules.MobileConfigurationsMenu
import io.writeopia.notemenu.ui.screen.configuration.molecules.NotesSelectionMenu
import io.writeopia.commonui.dialogs.confirmation.DeleteConfirmationDialog
import io.writeopia.commonui.folders.MoveSelectionSheet
import io.writeopia.commonui.snackbar.WriteopiaSnackbar
import io.writeopia.notemenu.ui.screen.documents.NotesCardsScreen
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel
import io.writeopia.notemenu.viewmodel.UserState
import io.writeopia.notemenu.viewmodel.toNumberDesktop
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.ui.draganddrop.target.DraggableScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MobileChooseNoteScreen(
    isDarkTheme: Boolean,
    folderId: String,
    chooseNoteViewModel: ChooseNoteViewModel,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    navigateToNote: (String, String) -> Unit,
    newNote: () -> Unit,
    navigateToAccount: () -> Unit,
    navigateToNotes: (NotesNavigation) -> Unit,
    navigateBack: () -> Unit,
    nestedScrollConnection: NestedScrollConnection? = null,
    isToolbarVisible: Boolean = true,
    navigationBar: @Composable () -> Unit,
    isWideLayout: Boolean = false,
    sideMenuContent: @Composable () -> Unit = {},
    onCurrentFolderDeleted: () -> Unit = {},
    navigateToAncestor: (NotesNavigation) -> Unit = navigateToNotes,
    navigateToForceGraph: (() -> Unit)? = null,
    /** Opens the edit screen of a presentation as a screen of its own; null shows it over the menu. */
    navigateToPresentationEdit: ((String, String) -> Unit)? = null,
    /** The "+" menu's Presentation; null hides it. */
    newPresentation: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(key1 = "refresh", block = {
        chooseNoteViewModel.requestUser()
        chooseNoteViewModel.syncFolderWithCloud()
//        chooseNoteViewModel.requestDocuments(false)
    })

    // The edit screen of a presentation, over the menu while one is open, unless it is a screen of its own.
    if (navigateToPresentationEdit == null) {
        chooseNoteViewModel.presentationEditor?.let { editor -> PresentationEditHost(editor) }
    }
    val editPresentation = navigateToPresentationEdit ?: chooseNoteViewModel::editPresentation

    // The presentation whose "…" was tapped: its options open in a sheet.
    var presentationWithOptions by remember { mutableStateOf<MenuItemUi.PresentationUi?>(null) }
    var presentationToChange by remember {
        mutableStateOf<Pair<MenuItemUi.PresentationUi, PresentationChange>?>(null)
    }
    val openPresentation = rememberPresentationOpener(chooseNoteViewModel::presentationLink)

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val hasSelectedNotes by chooseNoteViewModel.hasSelectedNotes.collectAsState()
    val selectionHasFolders by chooseNoteViewModel.selectionHasFolders.collectAsState()
    val editState by chooseNoteViewModel.editState.collectAsState()
    // The folder whose "more" button was tapped: its options open in a sheet.
    val folderWithOptions = chooseNoteViewModel.editFolderState.collectAsState().value
    val currentFolder by chooseNoteViewModel.currentFolder.collectAsState()
    // One flow for every folder: the one of a card and the one being displayed share it.
    var folderAction by remember { mutableStateOf<FolderAction?>(null) }

    // The options sheet of the current folder closes before what it opened shows up.
    val actOnCurrentFolder = { action: (Folder) -> FolderAction ->
        chooseNoteViewModel.cancelEditMenu()
        folderAction = currentFolder?.let(action)
    }

    // The options sheet of the card closes before what it opened shows up.
    val actOnFolderWithOptions = { action: (Folder) -> FolderAction ->
        folderAction = folderWithOptions?.let(action)
        chooseNoteViewModel.stopEditingFolder()
    }

    // Deleting the folder being displayed leaves it, but only once it's deleted locally: leaving
    // first could cancel the deletion.
    val deleteFolder = { folderId: String ->
        folderAction = null
        val onDeleted = if (folderId == currentFolder?.id) onCurrentFolderDeleted else ({})
        chooseNoteViewModel.deleteFolder(folderId, onDeleted)
    }

    val showFab by derivedStateOf { !editState && !hasSelectedNotes }
    val canCreatePresentation by chooseNoteViewModel.canCreatePresentation.collectAsState()
    val addMenu = rememberAddMenuState()

    // An empty screen doesn't scroll, so nothing could bring back a top bar that faded while
    // the notes were there (deleted or moved away): it shows again, as on a screen just opened.
    val scrollAwareState = LocalScrollAwareState.current
    val documents by chooseNoteViewModel.documentsState.collectAsState()
    val isEmpty = (documents as? ResultData.Complete)?.data?.documentUiList?.isEmpty() == true
    LaunchedEffect(isEmpty, scrollAwareState) {
        if (isEmpty) scrollAwareState?.show()
    }

    // The folder card of the previous screen explodes into this whole screen. The background
    // is drawn inside the shared bounds so it grows with the animation as a solid surface.
    val sharedModifier = with(sharedTransitionScope) {
        Modifier.sharedBounds(
            rememberSharedContentState(key = FolderSharedKeys.card(folderId)),
            animatedVisibilityScope = animatedVisibilityScope,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds
        )
            .background(MaterialTheme.colorScheme.background)
            .then(modifier)
    }
    val toolbarTitleModifier = with(sharedTransitionScope) {
        Modifier.sharedBounds(
            rememberSharedContentState(key = FolderSharedKeys.title(folderId)),
            animatedVisibilityScope = animatedVisibilityScope
        )
    }

    val scrollModifier = if (nestedScrollConnection != null) {
        sharedModifier.fillMaxSize().nestedScroll(nestedScrollConnection)
    } else {
        sharedModifier.fillMaxSize()
    }

    // Animate FAB offset based on navigation bar visibility
    // When nav bar is visible, FAB needs to be higher (negative offset to move up)
    val fabOffsetY by animateDpAsState(
        targetValue = if (isToolbarVisible) (-96).dp else 0.dp,
        animationSpec = tween(durationMillis = 300),
        label = "fabOffset"
    )

    val snackbarHostState = remember { SnackbarHostState() }

    FolderMoveSnackbarEffect(
        snackbarHostState = snackbarHostState,
        lastMoveState = chooseNoteViewModel.lastMoveState,
        undoMove = chooseNoteViewModel::undoMove,
        dismissMove = chooseNoteViewModel::dismissMove
    )

    Box(modifier = scrollModifier) {
        // Its own layout of shared elements: the "+" grows into the add menu's card.
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    ScrollAwareTopBar(visible = isToolbarVisible) {
                        TopBar(
                            titleState = chooseNoteViewModel.userName,
                            workspaceNameState = chooseNoteViewModel.workspaceName,
                            folderTitleState = chooseNoteViewModel.currentFolderTitle,
                            isSyncingState = chooseNoteViewModel.isSyncingState,
                            folder = currentFolder,
                            folderTitleModifier = toolbarTitleModifier,
                            accountClick = navigateToAccount,
                            backClick = navigateBack,
                            menuClick = chooseNoteViewModel::showEditMenu
                        )
                    }
                },
                floatingActionButton = {
                    if (showFab) {
                        AddMenuButton(
                            state = addMenu,
                            modifier = Modifier.offset { IntOffset(0, fabOffsetY.roundToPx()) }
                        )
                    }
                },
                // The scaffold stacks the snackbar above the FAB and draws it over the content.
                // It moves with the FAB, which rises over the navigation bar drawn by the parent.
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.offset { IntOffset(0, fabOffsetY.roundToPx()) }
                    ) { data ->
                        WriteopiaSnackbar(snackbarData = data)
                    }
                },
                bottomBar = navigationBar
            ) { paddingValues ->
                // Add extra bottom padding when navigation bar is visible
                val contentBottomPadding by animateDpAsState(
                    targetValue = if (isToolbarVisible) 80.dp else 0.dp,
                    animationSpec = tween(durationMillis = 300),
                    label = "contentBottomPadding"
                )
                val adjustedPaddingValues = PaddingValues(
                    start = paddingValues.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                    top = paddingValues.calculateTopPadding(),
                    end = paddingValues.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                    bottom = paddingValues.calculateBottomPadding() + contentBottomPadding
                )

                DraggableScreen {
                    Content(
                        isDarkTheme = isDarkTheme,
                        chooseNoteViewModel = chooseNoteViewModel,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        loadNote = navigateToNote,
                        selectionListener = chooseNoteViewModel::onDocumentSelected,
                        paddingValues = adjustedPaddingValues,
                        newNote = newNote,
                        navigateToNotes = navigateToNotes,
                        navigateToAncestor = navigateToAncestor,
                        isWideLayout = isWideLayout,
                        sideMenuContent = sideMenuContent,
                        onEditPresentation = editPresentation,
                        onPresentationOptions = { presentation -> presentationWithOptions = presentation },
                        newPresentation = newPresentation,
                    )

                    val selected = chooseNoteViewModel.notesArrangement.toNumberDesktop()

                    MobileConfigurationsMenu(
                        selected = selected,
                        visibilityState = editState,
                        outsideClick = chooseNoteViewModel::cancelEditMenu,
                        staggeredGridOptionClick = chooseNoteViewModel::staggeredGridArrangementSelected,
                        gridOptionClick = chooseNoteViewModel::gridArrangementSelected,
                        listOptionClick = chooseNoteViewModel::listArrangementSelected,
                        sortingSelected = chooseNoteViewModel::sortingSelected,
                        sortingState = chooseNoteViewModel.orderByState,
                        folderTitle = currentFolder?.title,
                        onEditFolder = { actOnCurrentFolder(FolderAction::Edit) },
                        onMoveFolder = { actOnCurrentFolder(FolderAction::Move) },
                        onDeleteFolder = { actOnCurrentFolder(FolderAction::Delete) },
                        // Closes the sheet for good: it would otherwise still be open on return.
                        onOpenGraph = navigateToForceGraph?.let { navigate ->
                            {
                                chooseNoteViewModel.cancelEditMenu()
                                navigate()
                            }
                        },
                    )

                    presentationWithOptions?.let { presentation ->
                        PresentationOptionsSheet(
                            title = presentation.title,
                            onDismissRequest = { presentationWithOptions = null },
                            onEdit = {
                                presentationWithOptions = null
                                editPresentation(presentation.documentId, presentation.title)
                            },
                            onOpen = {
                                presentationWithOptions = null
                                openPresentation(presentation.documentId, presentation.url)
                            },
                            onCopyLink = {
                                presentationWithOptions = null
                                clipboard.setText(AnnotatedString(presentation.url))
                            },
                            isPublished = presentation.isPublished,
                            onPublish = {
                                presentationWithOptions = null
                                presentationToChange = presentation to PresentationChange.PUBLISH
                            },
                            onUnpublish = {
                                presentationWithOptions = null
                                presentationToChange = presentation to PresentationChange.UNPUBLISH
                            },
                            onDelete = {
                                presentationWithOptions = null
                                presentationToChange = presentation to PresentationChange.DELETE
                            },
                        )
                    }

                    presentationToChange?.let { (presentation, change) ->
                        PresentationChangeDialog(
                            change = change,
                            presentation = presentation,
                            onDismiss = { presentationToChange = null },
                            onDelete = chooseNoteViewModel::deletePresentation,
                            onPublish = chooseNoteViewModel::publishPresentation,
                        )
                    }

                    if (folderWithOptions != null) {
                        FolderOptionsSheet(
                            folderTitle = folderWithOptions.title,
                            onDismissRequest = chooseNoteViewModel::stopEditingFolder,
                            onEditFolder = { actOnFolderWithOptions(FolderAction::Edit) },
                            onMoveFolder = { actOnFolderWithOptions(FolderAction::Move) },
                            onDeleteFolder = { actOnFolderWithOptions(FolderAction::Delete) },
                        )
                    }

                    when (val action = folderAction) {
                        is FolderAction.Edit -> EditFolderSheet(
                            folderEdit = action.folder,
                            onDismissRequest = { folderAction = null },
                            deleteFolder = deleteFolder,
                            editFolder = chooseNoteViewModel::updateFolder,
                            colorSize = TOUCH_COLOR_SIZE,
                        )

                        // The same picker as moving the selected documents. The folder and what's
                        // inside it aren't offered: a folder can't go inside itself.
                        is FolderAction.Move -> MoveSelectionSheet(
                            loadFolders = chooseNoteViewModel::workspaceFolders,
                            excludedIds = setOf(action.folder.id),
                            currentParentId = action.folder.parentId,
                            onMove = { parentId ->
                                folderAction = null
                                chooseNoteViewModel.moveFolder(action.folder.id, parentId)
                            },
                            onDismissRequest = { folderAction = null }
                        )

                        is FolderAction.Delete -> DeleteConfirmationDialog(
                            onConfirmation = { deleteFolder(action.folder.id) },
                            onCancel = { folderAction = null },
                        )

                        null -> {}
                    }

                    val showCreateFolderDialog by chooseNoteViewModel.showCreateFolderDialogState.collectAsState()

                    if (showCreateFolderDialog) {
                        CreateFolderDialog(
                            onDismissRequest = chooseNoteViewModel::hideCreateFolderDialog,
                            onCreate = chooseNoteViewModel::createFolderWithDetails,
                            colorSize = TOUCH_COLOR_SIZE,
                        )
                    }

                    val titlesToDelete by chooseNoteViewModel.titlesToDelete.collectAsState()

                    if (titlesToDelete.isNotEmpty()) {
                        DeleteConfirmationDialog(
                            onConfirmation = chooseNoteViewModel::deleteSelectedNotes,
                            onCancel = chooseNoteViewModel::cancelDeletion,
                        )
                    }

                    NotesSelectionMenu(
                        // Narrow, so it covers less of the notes: the actions scroll inside it.
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 340.dp)
                            .padding(
                                start = 8.dp,
                                end = 8.dp,
                                top = 8.dp,
                                bottom = contentBottomPadding + 32.dp
                            ),
                        visibilityState = hasSelectedNotes,
                        onDelete = chooseNoteViewModel::requestPermissionToDeleteSelection,
                        onCopy = chooseNoteViewModel::copySelectedNotes,
                        onFavorite = chooseNoteViewModel::favoriteSelectedNotes,
                        // Like the desktop, the AI action is picked before it runs.
                        onSummary = if (selectionHasFolders) null else chooseNoteViewModel::showAiOptions,
                        onClose = chooseNoteViewModel::clearSelection,
                        onMove = chooseNoteViewModel::showMoveSelection,
                        showCopy = !selectionHasFolders,
                        shape = MaterialTheme.shapes.large
                    )

                    val showAiOptions by chooseNoteViewModel.showAiOptionsState.collectAsState()

                    if (showAiOptions) {
                        AiOptionsSheet(
                            onSummarize = chooseNoteViewModel::summarizeDocuments,
                            onDismiss = chooseNoteViewModel::hideAiOptions
                        )
                    }

                    val showMoveSelection by chooseNoteViewModel.moveSelectionState.collectAsState()

                    if (showMoveSelection) {
                        val selectedNotes by chooseNoteViewModel.selectedNotes.collectAsState()

                        MoveSelectionSheet(
                            loadFolders = chooseNoteViewModel::workspaceFolders,
                            excludedIds = selectedNotes,
                            currentParentId = chooseNoteViewModel.currentFolderId,
                            onMove = chooseNoteViewModel::moveSelectionTo,
                            onDismissRequest = chooseNoteViewModel::hideMoveSelection
                        )
                    }
                }
            }

            AddMenuCard(
                state = addMenu,
                newDocument = newNote,
                newFolder = chooseNoteViewModel::newFolder,
                newPresentation = newPresentation.takeIf { canCreatePresentation },
            )
        }
    }
}

// Big enough for a finger, the default of the icon picker is sized for a mouse.
private val TOUCH_COLOR_SIZE = 30.dp

const val NAVIGATE_BACK_TEST_TAG = "NotesMenuNavigateBack"
const val SYNCING_TEST_TAG = "NotesMenuSyncing"
const val WORKSPACE_NAME_TEST_TAG = "NotesMenuWorkspaceName"

/** What's being done to a folder, picked in its options sheet. */
private sealed interface FolderAction {
    val folder: Folder

    data class Edit(override val folder: Folder) : FolderAction

    data class Move(override val folder: Folder) : FolderAction

    data class Delete(override val folder: Folder) : FolderAction
}

@OptIn(ExperimentalMaterial3Api::class)
// @Preview(backgroundColor = 0xFF000000)
@Composable
private fun TopBar(
    titleState: StateFlow<UserState<String>> = MutableStateFlow(UserState.ConnectedUser("Title")),
    workspaceNameState: StateFlow<String?> = MutableStateFlow(null),
    folderTitleState: StateFlow<String?> = MutableStateFlow(null),
    isSyncingState: StateFlow<Boolean> = MutableStateFlow(false),
    folder: Folder? = null,
    folderTitleModifier: Modifier = Modifier,
    accountClick: () -> Unit = {},
    backClick: () -> Unit = {},
    menuClick: () -> Unit = {}
) {
    val title = titleState.collectAsState().value
    val workspaceName = workspaceNameState.collectAsState().value
    val folderTitle = folderTitleState.collectAsState().value
    val isSyncing = isSyncingState.collectAsState().value

    TopAppBar(
        navigationIcon = {
            // Only folders and favorites sit on top of the root screen, so only they can go back.
            if (folderTitle != null) {
                Icon(
                    modifier = Modifier
                        .semantics { testTag = NAVIGATE_BACK_TEST_TAG }
                        .clip(CircleShape)
                        .clickable(onClick = backClick)
                        .padding(10.dp),
                    imageVector = WrIcons.backArrowMobile,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
        },
        title = {
            if (folderTitle != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (folder != null) {
                        Icon(
                            modifier = Modifier.size(24.dp),
                            imageVector = folder.icon?.label?.let(WrIcons::fromName)
                                ?: WrIcons.folder,
                            contentDescription = null,
                            tint = folder.icon?.tint?.let(::Color)
                                ?: MaterialTheme.colorScheme.onPrimary
                        )

                        Spacer(modifier = Modifier.width(10.dp))
                    }

                    Text(
                        modifier = folderTitleModifier,
                        text = folderTitle,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Row(
                    modifier = Modifier.clickable(onClick = accountClick),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary)
                            .clickable(onClick = accountClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = getUserInitials(title),
                            color = MaterialTheme.colorScheme.onSecondary,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    // The workspace shown; the user describes it until it's loaded.
                    Text(
                        modifier = Modifier.semantics { testTag = WORKSPACE_NAME_TEST_TAG },
                        text = workspaceName?.takeIf { it.isNotBlank() } ?: getUserName(title),
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        actions = {
            // The folder is being synced with the backend.
            if (isSyncing) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .semantics { testTag = SYNCING_TEST_TAG }
                        .padding(end = 4.dp)
                        .size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            }

            Icon(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = menuClick)
                    .padding(10.dp),
                imageVector = WrIcons.moreVert,
                contentDescription = "More options",
//                stringResource(R.string.more_options),
                tint = MaterialTheme.colorScheme.onPrimary
            )
        }
    )
}

@Composable
private fun getUserName(userNameState: UserState<String>): String =
    when (userNameState) {
        is UserState.ConnectedUser ->
            "${userNameState.data.takeIf { it.isNotEmpty() } ?: "Unkown"}\'s Workspace"
//            stringResource(id = R.string.name_space, userNameState.data)
        is UserState.DisconnectedUser -> "Offline Workspace"
//            stringResource(id = R.string.offline_workspace)
        is UserState.Idle -> ""
        is UserState.Loading -> ""
        is UserState.UserNotReturned -> "Disconnected"
//            stringResource(id = R.string.disconnected)
    }

private fun getUserInitials(userNameState: UserState<String>): String =
    when (userNameState) {
        is UserState.ConnectedUser -> {
            val name = userNameState.data
            if (name.isNotEmpty()) {
                name.split(" ")
                    .filter { it.isNotEmpty() }
                    .take(2)
                    .mapNotNull { it.firstOrNull()?.uppercaseChar() }
                    .joinToString("")
                    .ifEmpty { "U" }
            } else {
                "U"
            }
        }

        is UserState.DisconnectedUser -> "OF"
        is UserState.Idle -> ""
        is UserState.Loading -> ""
        is UserState.UserNotReturned -> "D"
    }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Content(
    isDarkTheme: Boolean,
    chooseNoteViewModel: ChooseNoteViewModel,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    loadNote: (String, String) -> Unit,
    selectionListener: (String, Boolean) -> Unit,
    newNote: () -> Unit,
    navigateToNotes: (NotesNavigation) -> Unit,
    navigateToAncestor: (NotesNavigation) -> Unit,
    paddingValues: PaddingValues,
    isWideLayout: Boolean,
    sideMenuContent: @Composable () -> Unit,
    onEditPresentation: (String, String) -> Unit,
    onPresentationOptions: (MenuItemUi.PresentationUi) -> Unit,
    newPresentation: (() -> Unit)?,
) {
    val openPresentation = rememberPresentationOpener(chooseNoteViewModel::presentationLink)
    val canCreatePresentation by chooseNoteViewModel.canCreatePresentation.collectAsState()
    // The notes scroll under the top bar when it fades away and under the system navigation bar:
    // their space is given to the list.
    val (outerPadding, contentTopPadding, contentBottomPadding) = paddingValues.splitForTopBar()

    Row(
        modifier = Modifier
            .padding(outerPadding)
            .fillMaxSize()
    ) {
        if (isWideLayout) {
            sideMenuContent()
        }

        Column(modifier = Modifier.weight(1F).fillMaxHeight()) {
            val folderPath by chooseNoteViewModel.folderPath.collectAsState()
            val currentTag by chooseNoteViewModel.currentTag.collectAsState()

            NotesCardsScreen(
                contentTopPadding = contentTopPadding,
                contentBottomPadding = contentBottomPadding,
                // Scrolled with the notes, so it goes under the top bar with them.
                header = if (folderPath.isNotEmpty() || currentTag != null) {
                    {
                        Column {
                            // Only inside a folder: the root and the favorites have nowhere to
                            // go back to.
                            if (folderPath.isNotEmpty()) {
                                FolderBreadcrumb(
                                    path = folderPath,
                                    onSelect = { folder ->
                                        navigateToAncestor(
                                            folder?.let { NotesNavigation.Folder(it.id) }
                                                ?: NotesNavigation.Root
                                        )
                                    }
                                )
                            }

                            currentTag?.let { tag -> TagHeader(tag) }
                        }
                    }
                } else {
                    null
                },
                showTapToStart = chooseNoteViewModel.currentFolderId == NotesNavigation.Root.id,
                emptyMessage = if (currentTag != null) {
                    WrStrings.tagScreenEmpty()
                } else {
                    WrStrings.folderScreenEmpty()
                },
                showCreateNoteWhenEmpty = currentTag == null,
                isDarkTheme = isDarkTheme,
                documents = chooseNoteViewModel.documentsState.collectAsState().value,
                onPresentationClick = { id, url ->
                    if (!chooseNoteViewModel.handleMenuItemTap(id)) openPresentation(id, url)
                },
                onOpenPresentation = openPresentation,
                onDeletePresentation = chooseNoteViewModel::deletePresentation,
                onPublishPresentation = chooseNoteViewModel::publishPresentation,
                onEditPresentation = onEditPresentation,
                onPresentationOptions = onPresentationOptions,
                presentationError = chooseNoteViewModel.presentationError.collectAsState().value,
                onDismissPresentationError = chooseNoteViewModel::clearPresentationError,
                showAddMenuState = chooseNoteViewModel.showAddMenuState,
                animatedVisibilityScope = animatedVisibilityScope,
                sharedTransitionScope = sharedTransitionScope,
                loadNote = loadNote,
                selectionListener = selectionListener,
                hideShowMenu = chooseNoteViewModel::hideAddMenu,
                folderClick = { id ->
                    val handled = chooseNoteViewModel.handleMenuItemTap(id)
                    if (!handled) {
                        navigateToNotes(NotesNavigation.Folder(id))
                    }
                },
                changeIcon = chooseNoteViewModel::changeIcons,
                moveRequest = chooseNoteViewModel::moveToFolder,
                onSelection = {},
                newNote = newNote,
                newFolder = chooseNoteViewModel::newFolder,
                newPresentation = newPresentation.takeIf { canCreatePresentation },
                editFolder = chooseNoteViewModel::editFolder,
                modifier = Modifier
                    .weight(1F)
                    .fillMaxWidth()
            )
        }
    }
}
