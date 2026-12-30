package io.writeopia.notemenu.ui.screen

import io.writeopia.commonui.presentations.rememberPresentationOpener
import io.writeopia.notemenu.ui.screen.presentation.PresentationEditHost
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.file.directoryChooserSave
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.resources.WrStrings
import io.writeopia.notemenu.ui.screen.menu.FolderBreadcrumb
import io.writeopia.notemenu.ui.screen.menu.TagHeader
import io.writeopia.notemenu.ui.screen.actions.DesktopNoteActionsMenu
import io.writeopia.notemenu.ui.screen.configuration.molecules.NotesConfigurationMenu
import io.writeopia.notemenu.ui.screen.configuration.molecules.NotesSelectionMenu
import io.writeopia.commonui.workplace.WorkspaceConfigurationDialog
import io.writeopia.controller.LocalAiConfigController
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.ui.AiOptionsDialog
import io.writeopia.ai.task.ui.AiTaskIndicator
import io.writeopia.commonui.dialogs.confirmation.DeleteConfirmationDialog
import io.writeopia.notemenu.ui.screen.documents.NotesCardsScreen
import io.writeopia.notemenu.ui.screen.file.fileChooserLoad
import io.writeopia.notemenu.ui.screen.file.saveHtml
import io.writeopia.notemenu.ui.screen.menu.CreateFolderDialog
import io.writeopia.notemenu.ui.screen.menu.EditFileDialog
import io.writeopia.commonui.folders.MoveSelectionDialog
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel
import io.writeopia.notemenu.viewmodel.ConfigState
import io.writeopia.notemenu.viewmodel.LocalPresentationAction
import io.writeopia.notemenu.ui.screen.presentation.LocalPresentationsHost
import io.writeopia.notemenu.viewmodel.getPath
import io.writeopia.notemenu.viewmodel.toNumberDesktop

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun DesktopNotesMenu(
    isDarkTheme: Boolean,
    folderId: String,
    chooseNoteViewModel: ChooseNoteViewModel,
    localAiConfigController: LocalAiConfigController? = null,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onNewNoteClick: () -> Unit,
    onNoteClick: (String, String) -> Unit,
    navigateToNotes: (NotesNavigation) -> Unit,
    navigateToForceGraph: () -> Unit,
    /** Goes back to a folder of the breadcrumb, popping the folders above it. */
    navigateToAncestor: (NotesNavigation) -> Unit = navigateToNotes,
    /** The "+" menu's Presentation; null hides it. */
    newPresentation: (() -> Unit)? = null,
//    addFolder: () -> Unit,
//    editFolder: (MenuItemUi.FolderUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val openPresentation = rememberPresentationOpener(chooseNoteViewModel::presentationLink)
    val canCreatePresentation by chooseNoteViewModel.canCreatePresentation.collectAsState()
    // The edit screen of a presentation, over the menu while one is open.
    chooseNoteViewModel.presentationEditor?.let { editor -> PresentationEditHost(editor) }
    val localPresentations = chooseNoteViewModel.localPresentations
    localPresentations?.let { local -> LocalPresentationsHost(local, openInBrowser = { openPresentation(it, "") }) }

    LaunchedEffect(
        key1 = "refresh",
        block = {
            chooseNoteViewModel.requestUser()
            chooseNoteViewModel.syncFolderWithCloud()
        }
    )

    val borderPadding = 8.dp

    sharedTransitionScope.run {
        Box(modifier = modifier.fillMaxSize().padding(end = 12.dp)) {
            // The background is part of the shared bounds: the folder card grows as a solid
            // surface instead of fading out over an empty area.
            Column(
                modifier = Modifier.padding(top = borderPadding)
                    .sharedBounds(
                        rememberSharedContentState(key = FolderSharedKeys.card(folderId)),
                        animatedVisibilityScope = animatedVisibilityScope,
                        resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds
                    )
                    .background(MaterialTheme.colorScheme.background)
            ) {
                val currentTag by chooseNoteViewModel.currentTag.collectAsState()
                val folderPath by chooseNoteViewModel.folderPath.collectAsState()
                currentTag?.let { tag -> TagHeader(tag, modifier = Modifier.padding(start = 24.dp)) }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 40.dp)
                ) {
                    NotesCardsScreen(
                        // Where the folder shown is, scrolled with the notes like the native
                        // apps. The root and the favorites have nowhere to go back to.
                        header = if (folderPath.isNotEmpty()) {
                            {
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
                            val isHandled = chooseNoteViewModel.handleMenuItemTap(id) || localPresentations?.waitFor(id) == true
                            if (!isHandled) openPresentation(id, url)
                        },
                        onOpenPresentation = openPresentation,
                        onDeletePresentation = chooseNoteViewModel::deletePresentation,
                        presentationSharing = chooseNoteViewModel::presentationSharing,
                        onEditPresentation = chooseNoteViewModel::editPresentation,
                        onLocalPresentation = { id, action ->
                            when (action) {
                                LocalPresentationAction.CONTINUE -> localPresentations?.resume(id)
                                LocalPresentationAction.EXPORT -> localPresentations?.export(id, ::saveHtml)
                            }
                        },
                        presentationError = chooseNoteViewModel.presentationError.collectAsState().value,
                        onDismissPresentationError = chooseNoteViewModel::clearPresentationError,
                        showAddMenuState = chooseNoteViewModel.showAddMenuState,
                        loadNote = { id, title ->
                            val handled = chooseNoteViewModel.handleMenuItemTap(id)
                            if (!handled) {
                                onNoteClick(id, title)
                            }
                        },
                        selectionListener = chooseNoteViewModel::onDocumentSelected,
                        folderClick = { id ->
                            val handled = chooseNoteViewModel.handleMenuItemTap(id)
                            if (!handled) {
                                navigateToNotes(NotesNavigation.Folder(id))
                            }
                        },
                        moveRequest = chooseNoteViewModel::moveToFolder,
                        modifier = Modifier.weight(1F).fillMaxHeight()
                            .padding(
                                end = 10.dp,
                                top = if (LocalPlatform.current == PlatformType.WEB) 0.dp else 20.dp
                            ),
                        changeIcon = chooseNoteViewModel::changeIcons,
                        onSelection = chooseNoteViewModel::toggleSelection,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        newNote = onNewNoteClick,
                        newFolder = chooseNoteViewModel::newFolder,
                        newPresentation = newPresentation.takeIf { canCreatePresentation },
                        hideShowMenu = chooseNoteViewModel::hideAddMenu,
                        editFolder = chooseNoteViewModel::editFolder
                    )

                    Spacer(modifier = Modifier.width(20.dp))

                    NotesConfigurationMenu(
                        modifier = Modifier.padding(end = borderPadding),
                        showSortingOption = chooseNoteViewModel.showSortMenuState,
                        selectedState = chooseNoteViewModel.notesArrangement.toNumberDesktop(),
                        showSortOptionsRequest = chooseNoteViewModel::showSortMenu,
                        hideSortOptionsRequest = chooseNoteViewModel::cancelSortMenu,
                        staggeredGridSelected = chooseNoteViewModel::staggeredGridArrangementSelected,
                        gridSelected = chooseNoteViewModel::gridArrangementSelected,
                        listSelected = chooseNoteViewModel::listArrangementSelected,
                        selectSortOption = chooseNoteViewModel::sortingSelected,
                        sortOptionState = chooseNoteViewModel.orderByState
                    )
                }
            }

            // Hide actions menu on web platform
            if (LocalPlatform.current != PlatformType.WEB) {
                DesktopNoteActionsMenu(
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp),
                    showExtraOptions = chooseNoteViewModel.editState,
                    showExtraOptionsRequest = chooseNoteViewModel::showEditMenu,
                    hideExtraOptionsRequest = chooseNoteViewModel::cancelEditMenu,
                    exportAsMarkdownClick = {
                        directoryChooserSave("")?.let(chooseNoteViewModel::directoryFilesAsMarkdown)
                    },
                    exportAsTxtClick = {
                        directoryChooserSave("")?.let(chooseNoteViewModel::directoryFilesAsTxt)
                    },
                    importClick = {
                        chooseNoteViewModel.loadFiles(fileChooserLoad(""))
                    },
                    syncInProgressState = chooseNoteViewModel.syncInProgress,
                    onSyncLocallySelected = chooseNoteViewModel::onSyncLocallySelected,
                    onWriteLocallySelected = chooseNoteViewModel::onWriteLocallySelected,
                    onForceGraphSelected = navigateToForceGraph
                )
            }

            FloatingActionButton(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(horizontal = 40.dp - borderPadding, vertical = 40.dp)
                    .testTag("addNote"),
                onClick = chooseNoteViewModel::showAddMenu,
                content = {
                    Icon(
                        imageVector = WrIcons.add,
                        contentDescription = "New note",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                },
                containerColor = MaterialTheme.colorScheme.primary
            )

            val configState = chooseNoteViewModel.showLocalSyncConfigState.collectAsState().value

            if (configState != ConfigState.Idle) {
                WorkspaceConfigurationDialog(
                    currentPath = configState.getPath(),
                    pathChange = chooseNoteViewModel::pathSelected,
                    onDismissRequest = chooseNoteViewModel::hideConfigSyncMenu,
                    onConfirmation = chooseNoteViewModel::confirmWorkplacePath
                )
            }

            val hasSelectedNotes by chooseNoteViewModel.hasSelectedNotes.collectAsState()
            val selectionHasFolders by chooseNoteViewModel.selectionHasFolders.collectAsState()

            // The summary runs with the AI the user picked, local or cloud. Folders can't be
            // summarized nor duplicated: with one selected, only favorite and delete stay.
            val showAiSummary = !selectionHasFolders

            NotesSelectionMenu(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)
                    .width(400.dp),
                visibilityState = hasSelectedNotes,
                onDelete = chooseNoteViewModel::requestPermissionToDeleteSelection,
                onCopy = chooseNoteViewModel::copySelectedNotes,
                onFavorite = chooseNoteViewModel::favoriteSelectedNotes,
                onSummary = if (showAiSummary) chooseNoteViewModel::showAiOptions else null,
                onClose = chooseNoteViewModel::clearSelection,
                onMove = chooseNoteViewModel::showMoveSelection,
                showCopy = !selectionHasFolders,
                shape = RoundedCornerShape(CornerSize(16.dp)),
                exitAnimationOffset = 2.3F,
                enterAnimationSpec = spring(dampingRatio = 0.6F)
            )

            val aiTaskManager = AiTaskManager.singleton()

            AiTaskIndicator(
                tasksFlow = aiTaskManager.tasks,
                onClearFinished = aiTaskManager::clearFinishedTasks,
                onCancelTask = aiTaskManager::cancelTask,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 16.dp)
            )

            val showMoveSelection by chooseNoteViewModel.moveSelectionState.collectAsState()

            if (showMoveSelection) {
                val selectedNotes by chooseNoteViewModel.selectedNotes.collectAsState()

                MoveSelectionDialog(
                    loadFolders = chooseNoteViewModel::workspaceFolders,
                    excludedIds = selectedNotes,
                    currentParentId = chooseNoteViewModel.currentFolderId,
                    onMove = chooseNoteViewModel::moveSelectionTo,
                    onDismissRequest = chooseNoteViewModel::hideMoveSelection
                )
            }

            val showAiOptions by chooseNoteViewModel.showAiOptionsState.collectAsState()

            if (showAiOptions) {
                AiOptionsDialog(
                    onSummarize = chooseNoteViewModel::summarizeDocuments,
                    onDismiss = chooseNoteViewModel::hideAiOptions
                )
            }

            val titlesToDelete by chooseNoteViewModel.titlesToDelete.collectAsState()

            if (titlesToDelete.isNotEmpty()) {
                DeleteConfirmationDialog(
                    onConfirmation = chooseNoteViewModel::deleteSelectedNotes,
                    onCancel = chooseNoteViewModel::cancelDeletion,
                )
            }

            val folderEdit by chooseNoteViewModel.editFolderState.collectAsState()

            if (folderEdit != null) {
                EditFileDialog(
                    folderEdit = folderEdit!!,
                    onDismissRequest = chooseNoteViewModel::stopEditingFolder,
                    deleteFolder = chooseNoteViewModel::deleteFolder,
                    editFolder = chooseNoteViewModel::updateFolder
                )
            }

            val showCreateFolderDialog by chooseNoteViewModel.showCreateFolderDialogState.collectAsState()

            if (showCreateFolderDialog) {
                CreateFolderDialog(
                    onDismissRequest = chooseNoteViewModel::hideCreateFolderDialog,
                    onCreate = chooseNoteViewModel::createFolderWithDetails
                )
            }
        }
    }
}
