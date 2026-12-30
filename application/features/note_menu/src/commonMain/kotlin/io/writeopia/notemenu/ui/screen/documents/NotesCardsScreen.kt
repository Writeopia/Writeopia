package io.writeopia.notemenu.ui.screen.documents

import io.writeopia.commonui.sharing.ItemSharing
import io.writeopia.commonui.tabs.LocalOpenInNewTab
import io.writeopia.commonui.tabs.OpenInNewTabMenu
import io.writeopia.commonui.tabs.openInNewTabGestures
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import io.writeopia.sdk.utils.iterables.Rank
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.writeopia.common.utils.icons.IconChange
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.common.utils.icons.WrIcons.folder
import io.writeopia.commonui.IconsPicker
import io.writeopia.commonui.buttons.CommonButton
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.core.configuration.models.NotesArrangement
import io.writeopia.notemenu.ui.screen.configuration.molecules.PresentationDeleteDialog
import io.writeopia.notemenu.ui.screen.configuration.molecules.PresentationShareDialog
import io.writeopia.notemenu.ui.dto.NotesSectionType
import io.writeopia.notemenu.ui.dto.NotesUi
import io.writeopia.notemenu.ui.dto.toSections
import io.writeopia.notemenu.ui.screen.FolderSharedKeys
import io.writeopia.notemenu.utils.minimalNoteCardWidth
import io.writeopia.common.utils.presentations.LocalPresentationState
import io.writeopia.notemenu.viewmodel.LocalPresentationAction
import io.writeopia.resources.LocalPresentationStrings
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.model.draganddrop.DropInfo
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.ui.components.AutoScrollLazyVerticalGrid
import io.writeopia.ui.utils.depthIndent
import io.writeopia.ui.components.AutoScrollLazyVerticalStaggeredGrid
import io.writeopia.ui.components.SwipeBox
import io.writeopia.ui.components.multiselection.SelectableByDrag
import io.writeopia.ui.draganddrop.target.DragCardTarget
import io.writeopia.ui.draganddrop.target.DropTarget
import io.writeopia.ui.draganddrop.target.draggedData
import io.writeopia.ui.drawer.StoryStepDrawer
import io.writeopia.ui.drawer.preview.AiAnswerPreviewDrawer
import io.writeopia.ui.drawer.preview.CheckItemPreviewDrawer
import io.writeopia.ui.drawer.preview.DocumentLinkPreviewDrawer
import io.writeopia.ui.drawer.preview.LinkCardPreviewDrawer
import io.writeopia.ui.drawer.preview.HeaderPreviewDrawer
import io.writeopia.ui.drawer.preview.ImagePreviewDrawer
import io.writeopia.ui.drawer.preview.TextPreviewDrawer
import io.writeopia.ui.drawer.preview.UnOrderedListItemPreviewDrawer
import io.writeopia.ui.drawer.preview.VideoPreviewDrawer
import io.writeopia.ui.model.DrawInfo
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.date.formatRelativeTime
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.ui.tooling.preview.Preview

const val DOCUMENT_ITEM_TEST_TAG = "DocumentItem_"
const val ADD_NOTE_TEST_TAG = "addNote"

/**
 * Lets the list scroll past its last item, so it is not stuck at the bottom edge of the screen,
 * and starts it [top] lower and ends it [bottom] higher, clear of the bars drawn over it.
 */
private fun notesContentPadding(top: Dp = 0.dp, bottom: Dp = 0.dp) =
    PaddingValues(
        start = NOTES_SIDE_PADDING,
        top = 12.dp + top,
        end = NOTES_SIDE_PADDING,
        bottom = 240.dp + bottom
    )

private val NOTES_SIDE_PADDING = 12.dp

/** The header of the lists spans the whole width, out of their side padding. */
private fun Modifier.bleedOutOfNotesPadding(): Modifier = layout { measurable, constraints ->
    val bleed = NOTES_SIDE_PADDING.roundToPx()
    val width = constraints.maxWidth + bleed * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))

    layout(constraints.maxWidth, placeable.height) {
        placeable.place(-bleed, 0)
    }
}

@Composable
fun NotesCardsScreen(
    isDarkTheme: Boolean,
    documents: ResultData<NotesUi>,
    showAddMenuState: StateFlow<Boolean>,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    minimalNoteWidth: Dp = minimalNoteCardWidth(),
    loadNote: (String, String) -> Unit,
    selectionListener: (String, Boolean) -> Unit,
    folderClick: (String) -> Unit,
    moveRequest: (MenuItemUi, String) -> Unit,
    changeIcon: (String, String, Int, IconChange) -> Unit,
    onSelection: (String) -> Unit,
    newNote: () -> Unit,
    newFolder: () -> Unit,
    hideShowMenu: () -> Unit,
    editFolder: (MenuItemUi.FolderUi) -> Unit,
    modifier: Modifier = Modifier,
    /** The "+" menu's Presentation (the presentation assistant); null hides it. */
    newPresentation: (() -> Unit)? = null,
    /** Only true in the root folder: inside a folder or a tag, the new note button is enough. */
    showTapToStart: Boolean = true,
    /** Shown instead of the tap to start button when the screen is empty and it is hidden. */
    emptyMessage: String = "",
    /** Shows a button to create a note below [emptyMessage]. */
    showCreateNoteWhenEmpty: Boolean = false,
    /**
     * Space at the start of what scrolls, for a top bar drawn over the notes: they scroll under
     * it instead of being cut at its edge.
     */
    contentTopPadding: Dp = 0.dp,
    /** Space at the end of what scrolls, for the bars drawn over the bottom of the notes. */
    contentBottomPadding: Dp = 0.dp,
    /** Shown above the notes, full width, and scrolled with them. */
    header: (@Composable () -> Unit)? = null,
    /** A published presentation was clicked: its id and its public link (empty while private). */
    onPresentationClick: (String, String) -> Unit = { _, _ -> },
    /** "Open in the browser" of its menu, which opens it also while items are being selected. */
    onOpenPresentation: (String, String) -> Unit = onPresentationClick,
    onDeletePresentation: (String) -> Unit = {},
    presentationSharing: (String) -> ItemSharing? = { null },
    onEditPresentation: (String, String) -> Unit = { _, _ -> },
    onLocalPresentation: (String, LocalPresentationAction) -> Unit = { _, _ -> },
    /** When set, the "…" of a presentation calls it (touch screens show a sheet) instead of a dropdown. */
    onPresentationOptions: ((MenuItemUi.PresentationUi) -> Unit)? = null,
    /** Why the last change of a presentation failed, shown until dismissed. */
    presentationError: String? = null,
    onDismissPresentationError: () -> Unit = {},
) {
    val contentPadding = notesContentPadding(contentTopPadding, contentBottomPadding)
    // Kept here and not in the card, which is made again when its link changes with the sharing.
    var presentationToShare by remember { mutableStateOf<MenuItemUi.PresentationUi?>(null) }

    presentationToShare?.let { presentation ->
        PresentationShareDialog(presentation, presentationSharing, onDismiss = { presentationToShare = null })
    }

    if (presentationError != null) {
        AlertDialog(
            onDismissRequest = onDismissPresentationError,
            title = { Text("Could not change the presentation") },
            text = { Text(presentationError) },
            confirmButton = { TextButton(onClick = onDismissPresentationError) { Text("OK") } }
        )
    }

    when (documents) {
        is ResultData.Complete -> {
            sharedTransitionScope.run {
                val isEmpty = documents.data.documentUiList.isEmpty()
                // An empty screen doesn't scroll: the header and the message start below the bar.
                val columnModifier = if (isEmpty) {
                    modifier.padding(top = contentTopPadding, bottom = contentBottomPadding)
                } else {
                    modifier
                }

                Column(modifier = columnModifier) {
                    if (isEmpty) header?.invoke()

                    if (isEmpty && !showTapToStart) {
                        EmptyMessage(
                            message = emptyMessage,
                            newNote = newNote.takeIf { showCreateNoteWhenEmpty }
                        )
                    } else if (isEmpty) {
                        TapToStartButton(isEmpty, newNote)
                    } else {
                        val notesUi: NotesUi = documents.data

                        val documentsUiList = notesUi.documentUiList

                        val listModifier = Modifier

                        when (notesUi.notesArrangement) {
                            NotesArrangement.STAGGERED_GRID -> {
                                LazyStaggeredGridNotes(
                                    isDarkTheme = isDarkTheme,
                                    documents = documentsUiList,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    sharedTransitionScope = sharedTransitionScope,
                                    minimalNoteWidth = minimalNoteWidth,
                                    selectionListener = selectionListener,
                                    onDocumentClick = loadNote,
                                    folderClick = folderClick,
                                    moveRequest = moveRequest,
                                    changeIcon = changeIcon,
                                    onDragIconClick = onSelection,
                                    newNote = newNote,
                                    editFolder = editFolder,
                                    modifier = listModifier,
                                    showTapToStart = showTapToStart,
                                    contentPadding = contentPadding,
                                    header = header,
                                    onPresentationClick = onPresentationClick,
                                    onOpenPresentation = onOpenPresentation,
                                    onDeletePresentation = onDeletePresentation,
                                    onSharePresentation = { presentationToShare = it },
                                    onEditPresentation = onEditPresentation,
                                    onLocalPresentation = onLocalPresentation,
                                    onPresentationOptions = onPresentationOptions,
                                )
                            }

                            NotesArrangement.GRID -> {
                                LazyGridNotes(
                                    isDarkTheme,
                                    documents = documentsUiList,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    sharedTransitionScope = sharedTransitionScope,
                                    minimalNoteWidth = minimalNoteWidth,
                                    selectionListener = selectionListener,
                                    onDocumentClick = loadNote,
                                    folderClick = folderClick,
                                    moveRequest = moveRequest,
                                    changeIcon = changeIcon,
                                    onDragIconClick = onSelection,
                                    newNote = newNote,
                                    editFolder = editFolder,
                                    modifier = listModifier,
                                    showTapToStart = showTapToStart,
                                    contentPadding = contentPadding,
                                    header = header,
                                    onPresentationClick = onPresentationClick,
                                    onOpenPresentation = onOpenPresentation,
                                    onDeletePresentation = onDeletePresentation,
                                    onSharePresentation = { presentationToShare = it },
                                    onEditPresentation = onEditPresentation,
                                    onLocalPresentation = onLocalPresentation,
                                    onPresentationOptions = onPresentationOptions,
                                )
                            }

                            NotesArrangement.LIST -> {
                                LazyColumnNotes(
                                    isDarkTheme = isDarkTheme,
                                    documents = documentsUiList,
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    sharedTransitionScope = sharedTransitionScope,
                                    selectionListener = selectionListener,
                                    onDocumentClick = loadNote,
                                    folderClick = folderClick,
                                    moveRequest = moveRequest,
                                    changeIcon = changeIcon,
                                    onDragIconClick = onSelection,
                                    newNote = newNote,
                                    editFolder = editFolder,
                                    modifier = listModifier,
                                    showTapToStart = showTapToStart,
                                    contentPadding = contentPadding,
                                    header = header,
                                    onPresentationClick = onPresentationClick,
                                    onOpenPresentation = onOpenPresentation,
                                    onDeletePresentation = onDeletePresentation,
                                    onSharePresentation = { presentationToShare = it },
                                    onEditPresentation = onEditPresentation,
                                    onLocalPresentation = onLocalPresentation,
                                    onPresentationOptions = onPresentationOptions,
                                )
                            }
                        }
                    }
                }
            }
        }

        is ResultData.Error -> {
            LaunchedEffect(key1 = true) {
                documents.exception?.printStackTrace()
            }

            // The header stays, so the folders above can still be reached.
            Column(modifier = modifier.fillMaxSize().padding(top = contentTopPadding)) {
                header?.invoke()

                Box(modifier = Modifier.fillMaxSize()) {
                    Text(
                        modifier = Modifier.align(Alignment.Center),
                        // stringResource(R.string.error_loading_notes)
                        text = "Error!!"
                    )
                }
            }
        }

        // Only the header is shown while the items load, as the screen is often still in its
        // transition.
        is ResultData.Loading, is ResultData.Idle, is ResultData.InProgress -> {
            Column(modifier = modifier.fillMaxSize().padding(top = contentTopPadding)) {
                header?.invoke()
            }
        }
    }

    val showAddMenu by showAddMenuState.collectAsState()

    if (showAddMenu) {
        Dialog(onDismissRequest = hideShowMenu) {
            Card(modifier = Modifier.width(320.dp), shape = MaterialTheme.shapes.large) {
                Column(
                    modifier = Modifier.padding(
                        start = 20.dp,
                        end = 20.dp,
                        bottom = 20.dp,
                        top = 20.dp
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val modifier = Modifier.height(50.dp).width(280.dp)

                    Text(
                        WrStrings.add(),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    CommonButton(
                        modifier = modifier,
                        text = WrStrings.document(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        clickListener = {
                            hideShowMenu()
                            newNote()
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    CommonButton(
                        modifier = modifier,
                        text = WrStrings.folder(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        clickListener = {
                            hideShowMenu()
                            newFolder()
                        }
                    )

                    if (newPresentation != null) {
                        Spacer(modifier = Modifier.height(10.dp))

                        CommonButton(
                            modifier = modifier.testTag("AddMenu.presentation"),
                            text = WrStrings.paAddPresentation(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            clickListener = {
                                hideShowMenu()
                                newPresentation()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LazyStaggeredGridNotes(
    isDarkTheme: Boolean,
    documents: List<MenuItemUi>,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    minimalNoteWidth: Dp,
    onDocumentClick: (String, String) -> Unit,
    selectionListener: (String, Boolean) -> Unit,
    moveRequest: (MenuItemUi, String) -> Unit,
    folderClick: (String) -> Unit,
    changeIcon: (String, String, Int, IconChange) -> Unit,
    contentPadding: PaddingValues = notesContentPadding(),
    header: (@Composable () -> Unit)? = null,
    onDragIconClick: (String) -> Unit,
    newNote: () -> Unit,
    editFolder: (MenuItemUi.FolderUi) -> Unit,
    modifier: Modifier = Modifier,
    showTapToStart: Boolean = true,
    onPresentationClick: (String, String) -> Unit = { _, _ -> },
    /** "Open in the browser" of its menu, which opens it also while items are being selected. */
    onOpenPresentation: (String, String) -> Unit = onPresentationClick,
    onDeletePresentation: (String) -> Unit = {},
    onSharePresentation: (MenuItemUi.PresentationUi) -> Unit = {},
    onEditPresentation: (String, String) -> Unit = { _, _ -> },
    onLocalPresentation: (String, LocalPresentationAction) -> Unit = { _, _ -> },
    /** When set, the "…" of a presentation calls it (touch screens show a sheet) instead of a dropdown. */
    onPresentationOptions: ((MenuItemUi.PresentationUi) -> Unit)? = null,
) {
    val spacing = 6.dp

    AutoScrollLazyVerticalStaggeredGrid(
        modifier = modifier,
        columns = StaggeredGridCells.Adaptive(minSize = minimalNoteWidth),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalItemSpacing = spacing,
        contentPadding = contentPadding,
        content = {
            if (header != null) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    Box(modifier = Modifier.bleedOutOfNotesPadding()) { header() }
                }
            }

            if (showTapToStart) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    TapToStartButton(
                        isEmpty = false,
                        newNote = newNote,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            itemsIndexed(
                documents,
                key = { _, menuItem -> menuItem.hashCode() }
            ) { i, menuItem ->
                val itemModifier = Modifier.animateItem()

                when (menuItem) {
                    is MenuItemUi.DocumentUi -> {
                        DocumentItem(
                            menuItem,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onDocumentClick,
                            selectionListener,
                            previewDrawers(isDarkTheme),
                            position = i,
                            { onDragIconClick(menuItem.documentId) },
                            modifier = itemModifier,
                        )
                    }

                    is MenuItemUi.PresentationUi -> {
                        PresentationItem(
                            presentationUi = menuItem,
                            selectionListener = selectionListener,
                            position = i,
                            onClick = onPresentationClick,
                            onOpen = onOpenPresentation,
                            onDelete = onDeletePresentation,
                            onShare = onSharePresentation,
                            onEdit = onEditPresentation,
                            onLocalAction = onLocalPresentation,
                            onOptions = onPresentationOptions,
                            onDragIconClick = { onDragIconClick(menuItem.documentId) },
                            modifier = Modifier.animateItem(),
                        )
                    }

                    is MenuItemUi.FolderUi -> {
                        FolderItem(
                            menuItem,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            folderClick = folderClick,
                            position = i,
                            selectionListener = selectionListener,
                            moveRequest = moveRequest,
                            changeIcon = { id, icon, tint ->
                                changeIcon(id, icon, tint, IconChange.FOLDER)
                            },
                            onDragIconClick = { onDragIconClick(menuItem.documentId) },
                            editFolder = editFolder,
                            modifier = itemModifier
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun LazyGridNotes(
    isDarkTheme: Boolean,
    documents: List<MenuItemUi>,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    minimalNoteWidth: Dp,
    onDocumentClick: (String, String) -> Unit,
    folderClick: (String) -> Unit,
    moveRequest: (MenuItemUi, String) -> Unit,
    selectionListener: (String, Boolean) -> Unit,
    changeIcon: (String, String, Int, IconChange) -> Unit,
    contentPadding: PaddingValues = notesContentPadding(),
    header: (@Composable () -> Unit)? = null,
    onDragIconClick: (String) -> Unit,
    newNote: () -> Unit,
    editFolder: (MenuItemUi.FolderUi) -> Unit,
    modifier: Modifier = Modifier,
    showTapToStart: Boolean = true,
    onPresentationClick: (String, String) -> Unit = { _, _ -> },
    /** "Open in the browser" of its menu, which opens it also while items are being selected. */
    onOpenPresentation: (String, String) -> Unit = onPresentationClick,
    onDeletePresentation: (String) -> Unit = {},
    onSharePresentation: (MenuItemUi.PresentationUi) -> Unit = {},
    onEditPresentation: (String, String) -> Unit = { _, _ -> },
    onLocalPresentation: (String, LocalPresentationAction) -> Unit = { _, _ -> },
    /** When set, the "…" of a presentation calls it (touch screens show a sheet) instead of a dropdown. */
    onPresentationOptions: ((MenuItemUi.PresentationUi) -> Unit)? = null,
) {
    val spacing = Arrangement.spacedBy(6.dp)

    AutoScrollLazyVerticalGrid(
        modifier = modifier,
        columns = GridCells.Adaptive(minSize = minimalNoteWidth),
        horizontalArrangement = spacing,
        verticalArrangement = spacing,
        contentPadding = contentPadding,
        content = {
            if (header != null) {
                item(span = { GridItemSpan(this.maxLineSpan) }) {
                    Box(modifier = Modifier.bleedOutOfNotesPadding()) { header() }
                }
            }

            if (showTapToStart) {
                item(span = { GridItemSpan(this.maxLineSpan) }) {
                    TapToStartButton(
                        isEmpty = false,
                        newNote = newNote,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            itemsIndexed(
                documents,
                key = { _, menuItem -> menuItem.hashCode() }
            ) { i, menuItem ->
                when (menuItem) {
                    is MenuItemUi.DocumentUi -> {
                        DocumentItem(
                            menuItem,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onDocumentClick,
                            selectionListener,
                            previewDrawers(isDarkTheme, imageMaxHeight = GRID_CARD_IMAGE_MAX_HEIGHT),
                            position = i,
                            { onDragIconClick(menuItem.documentId) },
                            // Fixed height, like the grid cards of the native apps: a long
                            // document is clipped instead of stretching its card (and its row).
                            modifier = Modifier.animateItem().height(GRID_CARD_HEIGHT)
                        )
                    }

                    is MenuItemUi.PresentationUi -> {
                        PresentationItem(
                            presentationUi = menuItem,
                            selectionListener = selectionListener,
                            position = i,
                            onClick = onPresentationClick,
                            onOpen = onOpenPresentation,
                            onDelete = onDeletePresentation,
                            onShare = onSharePresentation,
                            onEdit = onEditPresentation,
                            onLocalAction = onLocalPresentation,
                            onOptions = onPresentationOptions,
                            onDragIconClick = { onDragIconClick(menuItem.documentId) },
                            modifier = Modifier.animateItem().height(GRID_CARD_HEIGHT),
                        )
                    }

                    is MenuItemUi.FolderUi -> {
                        FolderItem(
                            menuItem,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            folderClick = folderClick,
                            moveRequest = moveRequest,
                            selectionListener = selectionListener,
                            changeIcon = { id, icon, tint ->
                                changeIcon(id, icon, tint, IconChange.FOLDER)
                            },
                            position = i,
                            editFolder = editFolder,
                            onDragIconClick = { onDragIconClick(menuItem.documentId) },
                            modifier = Modifier.animateItem().height(GRID_CARD_HEIGHT),
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun LazyColumnNotes(
    isDarkTheme: Boolean,
    documents: List<MenuItemUi>,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onDocumentClick: (String, String) -> Unit,
    folderClick: (String) -> Unit,
    selectionListener: (String, Boolean) -> Unit,
    moveRequest: (MenuItemUi, String) -> Unit,
    changeIcon: (String, String, Int, IconChange) -> Unit,
    contentPadding: PaddingValues = notesContentPadding(),
    header: (@Composable () -> Unit)? = null,
    onDragIconClick: (String) -> Unit,
    newNote: () -> Unit,
    editFolder: (MenuItemUi.FolderUi) -> Unit,
    modifier: Modifier = Modifier,
    showTapToStart: Boolean = true,
    onPresentationClick: (String, String) -> Unit = { _, _ -> },
    /** "Open in the browser" of its menu, which opens it also while items are being selected. */
    onOpenPresentation: (String, String) -> Unit = onPresentationClick,
    onDeletePresentation: (String) -> Unit = {},
    onSharePresentation: (MenuItemUi.PresentationUi) -> Unit = {},
    onEditPresentation: (String, String) -> Unit = { _, _ -> },
    onLocalPresentation: (String, LocalPresentationAction) -> Unit = { _, _ -> },
    /** When set, the "…" of a presentation calls it (touch screens show a sheet) instead of a dropdown. */
    onPresentationOptions: ((MenuItemUi.PresentationUi) -> Unit)? = null,
) {
    val sections = remember(documents) { documents.toSections() }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = contentPadding,
        content = {
            if (header != null) {
                item {
                    Box(modifier = Modifier.bleedOutOfNotesPadding()) { header() }
                }
            }

            if (showTapToStart) {
                item {
                    TapToStartButton(
                        isEmpty = false,
                        newNote = newNote,
                        modifier = Modifier.fillMaxWidth(),
                        asRow = true
                    )
                }
            }

            sections.forEach { section ->
                item(key = "section_${section.type}") {
                    SectionTitle(section.type, modifier = Modifier.animateItem())
                }

                itemsIndexed(
                    section.items,
                    key = { _, menuItem -> menuItem.hashCode() }
                ) { i, menuItem ->
                    when (menuItem) {
                        is MenuItemUi.DocumentUi -> {
                            DocumentItem(
                                menuItem,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                onDocumentClick,
                                selectionListener,
                                previewDrawers(isDarkTheme),
                                position = section.startPosition + i,
                                asRow = true,
                                onDragIconClick = { onDragIconClick(menuItem.documentId) },
                                modifier = Modifier.animateItem()
                            )
                        }

                        is MenuItemUi.PresentationUi -> {
                            PresentationItem(
                                presentationUi = menuItem,
                                selectionListener = selectionListener,
                                position = section.startPosition + i,
                                asRow = true,
                                onClick = onPresentationClick,
                                onOpen = onOpenPresentation,
                                onDelete = onDeletePresentation,
                                onShare = onSharePresentation,
                                onEdit = onEditPresentation,
                                onLocalAction = onLocalPresentation,
                                onOptions = onPresentationOptions,
                                onDragIconClick = { onDragIconClick(menuItem.documentId) },
                                modifier = Modifier.animateItem(),
                            )
                        }

                        is MenuItemUi.FolderUi -> {
                            FolderItem(
                                menuItem,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                folderClick = folderClick,
                                selectionListener = selectionListener,
                                moveRequest = moveRequest,
                                changeIcon = { id, icon, tint ->
                                    changeIcon(id, icon, tint, IconChange.FOLDER)
                                },
                                position = section.startPosition + i,
                                asRow = true,
                                editFolder = editFolder,
                                onDragIconClick = { onDragIconClick(menuItem.documentId) },
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun SectionTitle(type: NotesSectionType, modifier: Modifier = Modifier) {
    val title = when (type) {
        NotesSectionType.FOLDERS -> WrStrings.listSectionFolders()
        NotesSectionType.DOCUMENTS -> WrStrings.listSectionDocuments()
        NotesSectionType.PRESENTATIONS -> WrStrings.listSectionPresentations()
    }

    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = WriteopiaTheme.colorScheme.textLighter,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 8.dp)
            .semantics { heading() }
    )
}

@Composable
private fun FolderItem(
    folderUi: MenuItemUi.FolderUi,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    folderClick: (String) -> Unit,
    position: Int,
    moveRequest: (MenuItemUi, String) -> Unit,
    selectionListener: (String, Boolean) -> Unit,
    changeIcon: (String, String, Int) -> Unit,
    onDragIconClick: () -> Unit,
    modifier: Modifier = Modifier,
    editFolder: (MenuItemUi.FolderUi) -> Unit,
    /** Drawn as a short row of the list, instead of a card. */
    asRow: Boolean = false,
) {
    val folderId = folderUi.documentId
    val openInNewTab = LocalOpenInNewTab.current?.let { open -> { open(folderId, folderUi.title, true) } }
    var showTabMenu by remember { mutableStateOf(false) }

    // The card grows into the folder screen and the title flies into its toolbar.
    val cardModifier = with(sharedTransitionScope) {
        Modifier.padding(2.dp).sharedBounds(
            rememberSharedContentState(key = FolderSharedKeys.card(folderId)),
            animatedVisibilityScope = animatedVisibilityScope,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds
        )
    }
    val titleModifier = with(sharedTransitionScope) {
        Modifier.sharedBounds(
            rememberSharedContentState(key = FolderSharedKeys.title(folderId)),
            animatedVisibilityScope = animatedVisibilityScope
        )
    }

    // Folders are selected by the drag box too, like the documents.
    SelectableByDrag(cardModifier) { isInsideDrag ->
        if (isInsideDrag != null) {
            LaunchedEffect(isInsideDrag) {
                selectionListener(folderUi.documentId, isInsideDrag)
            }
        }

        DropTarget { inBound, data ->
            val menuItemUI = data?.info as? MenuItemUi
            if (inBound && menuItemUI != null) {
                LaunchedEffect(menuItemUI) {
                    moveRequest(menuItemUI, folderUi.documentId)
                }
            }

            // A card held over the folder, other than the folder itself, is about to be moved into it.
            val hoveringItem = draggedData()?.info as? MenuItemUi
            val isDropTarget = inBound && hoveringItem != null && hoveringItem.id != folderUi.id

            // Like the folder cards of the native apps: an accent border and tint, and the icon
            // crossfading into the move icon.
            val accent = WriteopiaTheme.colorScheme.accentForeground
            val borderColor by animateColorAsState(
                targetValue = if (isDropTarget) accent else accent.copy(alpha = 0F),
                label = "folderDropBorder"
            )

            val bgColor by animateColorAsState(
                targetValue = when {
                    isDropTarget -> accent.copy(alpha = 0.15F)
                        .compositeOver(WriteopiaTheme.colorScheme.cardBg)

                    else -> WriteopiaTheme.colorScheme.cardBg
                },
                label = "folderDropBackground"
            )

            val textColor = WriteopiaTheme.colorScheme.textLight

            SwipeBox(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(WriteopiaTheme.colorScheme.cardBg)
                    .cardBorder(folderUi.selected)
                    .border(width = 2.dp, color = borderColor, shape = MaterialTheme.shapes.large)
                    .openInNewTabGestures(openInNewTab, onContextMenu = { showTabMenu = true })
                    .clickable {
                        folderClick(folderUi.documentId)
                    },
                isOnEditState = folderUi.selected,
                swipeListener = { state ->
                    selectionListener(folderUi.documentId, state)
                },
                cornersShape = MaterialTheme.shapes.large,
                defaultColor = WriteopiaTheme.colorScheme.cardBg,
                activeColor = bgColor,
                activeBorderColor = WriteopiaTheme.colorScheme.accentForeground
            ) {
                if (openInNewTab != null) {
                    OpenInNewTabMenu(
                        expanded = showTabMenu,
                        onDismissRequest = { showTabMenu = false },
                        onOpenInNewTab = openInNewTab
                    )
                }

                DragCardTarget(
                    modifier = Modifier.clip(MaterialTheme.shapes.large),
                    position = Rank.at(position),
                    dataToDrop = DropInfo(folderUi, Rank.at(position)),
                    iconTintOnHover = MaterialTheme.colorScheme.onBackground,
                    onIconClick = onDragIconClick,
                    dragOnLongPress = true,
                ) {
                    if (asRow) {
                        ItemRow(
                            title = folderUi.title,
                            subtitle = "",
                            lastUpdatedAt = folderUi.lastUpdatedAt,
                            isFavorite = folderUi.isFavorite,
                            titleModifier = titleModifier,
                            modifier = Modifier.background(bgColor),
                            icon = {
                                FolderIcon(
                                    folderUi = folderUi,
                                    isDropTarget = isDropTarget,
                                    changeIcon = changeIcon,
                                    size = ROW_ICON_BUTTON_SIZE
                                )
                            },
                            action = {
                                Icon(
                                    modifier = Modifier
                                        .clip(MaterialTheme.shapes.large)
                                        .clickable { editFolder(folderUi) }
                                        .size(ROW_ICON_BUTTON_SIZE)
                                        .padding(6.dp),
                                    imageVector = WrIcons.moreHoriz,
                                    contentDescription = "Edit folder",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .background(color = bgColor, shape = MaterialTheme.shapes.large)
                                .fillMaxWidth()
                                .padding(bottom = 26.dp, top = 10.dp)
                                .align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            FolderIcon(
                                folderUi = folderUi,
                                isDropTarget = isDropTarget,
                                changeIcon = changeIcon,
                                modifier = Modifier.padding(6.dp),
                                size = 56.dp
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                modifier = Modifier.padding(horizontal = 12.dp).then(titleModifier),
                                text = folderUi.title,
                                color = textColor,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Text(
                                text = formatRelativeTime(folderUi.lastUpdatedAt),
                                color = textColor,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                if (!asRow) {
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (folderUi.isFavorite) {
                            Icon(
                                modifier = Modifier.size(40.dp).padding(12.dp),
                                imageVector = WrIcons.favorites,
                                contentDescription = "Favorite",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        Icon(
                            modifier = Modifier
                                .padding(4.dp)
                                .clip(MaterialTheme.shapes.large)
                                .clickable {
                                    editFolder(folderUi)
                                }
                                .size(34.dp)
                                .padding(8.dp),
                            imageVector = WrIcons.moreHoriz,
                            contentDescription = "Favorite",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }
    }
//    }
}

/** The icon of a folder: a click opens the icon picker, and it turns into the move icon under a drag. */
@Composable
private fun FolderIcon(
    folderUi: MenuItemUi.FolderUi,
    isDropTarget: Boolean,
    changeIcon: (String, String, Int) -> Unit,
    size: Dp,
    modifier: Modifier = Modifier
) {
    Box(contentAlignment = Alignment.Center) {
        var showIconsOptions by remember { mutableStateOf(false) }
        val tint = folderUi.icon?.tint?.let(::Color)
            ?: WriteopiaTheme.colorScheme.accentForeground

        Crossfade(
            targetState = if (isDropTarget) {
                WrIcons.moveToFolder
            } else {
                folderUi.icon?.label?.let(WrIcons::fromName) ?: folder
            },
            modifier = modifier
                .clip(MaterialTheme.shapes.large)
                .clickable { showIconsOptions = !showIconsOptions }
                .size(size)
                .padding(6.dp),
            animationSpec = tween(200),
            label = "folderDropIcon"
        ) { icon ->
            Icon(
                modifier = Modifier.fillMaxSize(),
                imageVector = icon,
                contentDescription = "Folder",
                tint = tint
            )
        }

        DropdownMenu(
            expanded = showIconsOptions,
            onDismissRequest = { showIconsOptions = false },
            modifier = Modifier.background(WriteopiaTheme.colorScheme.cardBg),
        ) {
            IconsPicker(
                initialIconName = folderUi.icon?.label,
                initialTint = folderUi.icon?.tint,
                iconSelect = { icon, tint ->
                    changeIcon(
                        folderUi.id,
                        icon,
                        tint
                    )
                }
            )
        }
    }
}

@Composable
private fun DocumentItem(
    documentUi: MenuItemUi.DocumentUi,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    documentClick: (String, String) -> Unit,
    selectionListener: (String, Boolean) -> Unit,
    drawers: Map<Int, StoryStepDrawer>,
    position: Int,
    onDragIconClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Drawn as a short row of the list, instead of a card with the start of the document. */
    asRow: Boolean = false,
) {
    val titleFallback = "untitled"
//        stringResource(R.string.untitled)
    val openInNewTab = LocalOpenInNewTab.current?.let { open ->
        { open(documentUi.documentId, documentUi.title, false) }
    }
    var showTabMenu by remember { mutableStateOf(false) }

    // Selection is shown by the border, the background stays the same.
    val backgroundColor = WriteopiaTheme.colorScheme.cardBg

    sharedTransitionScope.run {
        SelectableByDrag(
            Modifier.padding(2.dp).sharedBounds(
                rememberSharedContentState(key = "noteInit${documentUi.documentId}"),
                animatedVisibilityScope = animatedVisibilityScope,
                resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds
            )
        ) { isInsideDrag ->
            if (isInsideDrag != null) {
                LaunchedEffect(isInsideDrag) {
                    selectionListener(documentUi.documentId, isInsideDrag)
                }
            }

            SwipeBox(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(WriteopiaTheme.colorScheme.cardBg)
                    .cardBorder(documentUi.selected)
                    .openInNewTabGestures(openInNewTab, onContextMenu = { showTabMenu = true })
                    .clickable {
                        documentClick(
                            documentUi.documentId,
                            documentUi.title.takeIf { it.isNotEmpty() } ?: titleFallback
                        )
                    }
                    .semantics {
                        testTag = "$DOCUMENT_ITEM_TEST_TAG${documentUi.title}"
                    },
                isOnEditState = documentUi.selected,
                swipeListener = { state ->
                    selectionListener(documentUi.documentId, state)
                },
                cornersShape = MaterialTheme.shapes.large,
                defaultColor = WriteopiaTheme.colorScheme.cardBg,
                activeColor = backgroundColor
            ) {
                if (openInNewTab != null) {
                    OpenInNewTabMenu(
                        expanded = showTabMenu,
                        onDismissRequest = { showTabMenu = false },
                        onOpenInNewTab = openInNewTab
                    )
                }

                DragCardTarget(
                    position = Rank.at(position),
                    dataToDrop = DropInfo(documentUi, Rank.at(position)),
                    iconTintOnHover = MaterialTheme.colorScheme.onBackground,
                    onIconClick = onDragIconClick,
                    dragOnLongPress = true
                ) {
                    if (asRow) {
                        ItemRow(
                            title = documentUi.title.ifBlank { WrStrings.untitled() },
                            subtitle = documentUi.previewSnippet(),
                            lastUpdatedAt = documentUi.lastUpdatedAt,
                            isFavorite = documentUi.isFavorite,
                            isSynced = documentUi.isSynced,
                            icon = {
                                Icon(
                                    modifier = Modifier.size(ROW_ICON_BUTTON_SIZE).padding(4.dp),
                                    imageVector = documentUi.icon?.label?.let(WrIcons::fromName)
                                        ?: WrIcons.file,
                                    contentDescription = null,
                                    tint = documentUi.icon?.tint?.let(::Color)
                                        ?: WriteopiaTheme.colorScheme.textLight
                                )
                            }
                        )
                    } else {
                        Column(
                            modifier = Modifier.background(
                                color = backgroundColor,
                                shape = MaterialTheme.shapes.large
                            ).clip(MaterialTheme.shapes.large)
                        ) {
                            documentUi.preview.forEachIndexed { i, storyStep ->
                                val extraData = mutableMapOf<String, Any>()

                                if (storyStep.type == StoryTypes.TITLE.type) {
                                    documentUi.icon?.label?.let(WrIcons::fromName)?.let {
                                        extraData["imageVector"] = it
                                    }

                                    documentUi.icon?.tint?.let {
                                        extraData["imageVectorTint"] = it
                                    }
                                }

                                Box(modifier = Modifier.depthIndent(storyStep)) {
                                    drawers[storyStep.type.number]?.Step(
                                        step = storyStep,
                                        drawInfo = DrawInfo(
                                            editable = false,
                                            position = Rank.at(i),
                                            selectMode = documentUi.selected,
                                            extraData = extraData
                                        ),
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        Row(modifier = Modifier.align(Alignment.TopEnd).height(40.dp).padding(12.dp)) {
                            if (documentUi.isFavorite) {
                                Icon(
                                    imageVector = WrIcons.favorites,
                                    contentDescription = "Favorite",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }

                            Spacer(modifier = Modifier.width(4.dp))

                            if (!documentUi.isSynced) {
                                Icon(
                                    imageVector = WrIcons.cloudSync,
                                    contentDescription = "Cloud upload",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A presentation, among the documents: selected, dragged into folders and
 * favorited like a document card, with the same border. A click opens it in the browser (or
 * selects it, while selecting); the "…" menu edits, opens, shares or deletes it (asking first). With [onOptions] the "…" hands the card to the screen
 * instead, which shows its own sheet (touch screens).
 */
@Composable
private fun PresentationItem(
    presentationUi: MenuItemUi.PresentationUi,
    selectionListener: (String, Boolean) -> Unit,
    position: Int,
    onClick: (String, String) -> Unit,
    onOpen: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onShare: (MenuItemUi.PresentationUi) -> Unit,
    onEdit: (String, String) -> Unit,
    onLocalAction: (String, LocalPresentationAction) -> Unit,
    onDragIconClick: () -> Unit,
    modifier: Modifier = Modifier,
    onOptions: ((MenuItemUi.PresentationUi) -> Unit)? = null,
    /** Drawn as a short row of the list, instead of a card. */
    asRow: Boolean = false,
) {
    var showMenu by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    val backgroundColor = WriteopiaTheme.colorScheme.cardBg

    val closeMenu = { showMenu = false }
    val optionsButton: @Composable () -> Unit = {
        Box {
            Icon(
                imageVector = WrIcons.moreHoriz,
                contentDescription = "Presentation options",
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable {
                        if (onOptions != null) onOptions(presentationUi) else showMenu = true
                    }
                    .padding(if (asRow) 6.dp else 4.dp)
                    .size(20.dp)
            )
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                val local = presentationUi.local
                if (local == null || local.canBeOpened) {
                    MenuEntry(LocalPresentationStrings.edit(), closeMenu) {
                        onEdit(presentationUi.documentId, presentationUi.title)
                    }
                    MenuEntry(LocalPresentationStrings.openBrowser(), closeMenu) {
                        onOpen(presentationUi.documentId, presentationUi.url)
                    }
                }
                when (local) {
                    null -> MenuEntry("Share", closeMenu) { onShare(presentationUi) }

                    LocalPresentationState.STOPPED, LocalPresentationState.UNFINISHED ->
                        MenuEntry(LocalPresentationStrings.continueWriting(), closeMenu) {
                            onLocalAction(presentationUi.documentId, LocalPresentationAction.CONTINUE)
                        }

                    LocalPresentationState.READY -> MenuEntry(LocalPresentationStrings.export(), closeMenu) {
                        onLocalAction(presentationUi.documentId, LocalPresentationAction.EXPORT)
                    }

                    LocalPresentationState.PLANNING, LocalPresentationState.WRITING -> Unit
                }
                MenuEntry(WrStrings.delete(), closeMenu, MaterialTheme.colorScheme.error) { isDeleting = true }
            }
        }
    }

    SelectableByDrag(Modifier.padding(2.dp)) { isInsideDrag ->
        if (isInsideDrag != null) {
            LaunchedEffect(isInsideDrag) {
                selectionListener(presentationUi.documentId, isInsideDrag)
            }
        }

        SwipeBox(
            modifier = modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(backgroundColor)
                .cardBorder(presentationUi.selected)
                .clickable { onClick(presentationUi.documentId, presentationUi.url) }
                .semantics { testTag = "$PRESENTATION_ITEM_TEST_TAG${presentationUi.title}" },
            isOnEditState = presentationUi.selected,
            swipeListener = { state -> selectionListener(presentationUi.documentId, state) },
            cornersShape = MaterialTheme.shapes.large,
            defaultColor = backgroundColor,
            activeColor = backgroundColor
        ) {
            DragCardTarget(
                position = Rank.at(position),
                dataToDrop = DropInfo(presentationUi, Rank.at(position)),
                iconTintOnHover = MaterialTheme.colorScheme.onBackground,
                onIconClick = onDragIconClick,
                dragOnLongPress = true
            ) {
                if (asRow) {
                    ItemRow(
                        title = presentationUi.title.ifBlank { "Untitled presentation" },
                        subtitle = presentationSubtitle(presentationUi),
                        lastUpdatedAt = presentationUi.lastUpdatedAt,
                        isFavorite = presentationUi.isFavorite,
                        icon = {
                            Icon(
                                modifier = Modifier.size(ROW_ICON_BUTTON_SIZE).padding(4.dp),
                                imageVector = WrIcons.play,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        action = optionsButton
                    )
                } else {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp).padding(end = 44.dp)) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = WrIcons.play,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = presentationUi.title.ifBlank { "Untitled presentation" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = presentationSubtitle(presentationUi),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (presentationUi.isFavorite) {
                            Icon(
                                imageVector = WrIcons.favorites,
                                contentDescription = "Favorite",
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        optionsButton()
                    }
                }
            }
        }
    }

    if (isDeleting) {
        PresentationDeleteDialog(presentationUi, onDismiss = { isDeleting = false }, onDelete = onDelete)
    }
}

@Composable
private fun MenuEntry(text: String, closeMenu: () -> Unit, color: Color = Color.Unspecified, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, color = color) },
        onClick = {
            closeMenu()
            onClick()
        }
    )
}

@Composable
private fun EmptyMessage(message: String, newNote: (() -> Unit)?) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        if (newNote != null) {
            Spacer(modifier = Modifier.height(16.dp))

            // Filled with the accent color, so it stands out from the screen background.
            Button(
                modifier = Modifier.heightIn(min = 44.dp),
                shape = RoundedCornerShape(10.dp),
                onClick = newNote
            ) {
                Icon(
                    modifier = Modifier.size(18.dp),
                    imageVector = WrIcons.add,
                    contentDescription = null
                )

                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = WrStrings.folderScreenCreateNote(),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}

@Preview
@Composable
private fun NoNotesScreen() {
    Box(modifier = Modifier.fillMaxSize()) {
        Text(
            modifier = Modifier
                .padding(8.dp)
                .align(Alignment.Center),
            text = "You don\'t have notes",
//            stringResource(R.string.you_dont_have_notes),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun previewDrawers(
    isDarkTheme: Boolean,
    imageMaxHeight: Dp = 200.dp
): Map<Int, StoryStepDrawer> {
    val unOrderedListItemPreviewDrawer = UnOrderedListItemPreviewDrawer(isDarkTheme = true)

    return mapOf(
        StoryTypes.TITLE.type.number to HeaderPreviewDrawer(
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
            ),
            isDarkTheme = isDarkTheme,
        ),
        StoryTypes.CHECK_ITEM.type.number to CheckItemPreviewDrawer(),
        StoryTypes.TEXT.type.number to TextPreviewDrawer(isDarkTheme = isDarkTheme),
        StoryTypes.DOCUMENT_LINK.type.number to DocumentLinkPreviewDrawer(),
        StoryTypes.DOCUMENT_CARD.type.number to DocumentLinkPreviewDrawer(),
        StoryTypes.LINK_CARD.type.number to LinkCardPreviewDrawer(),
        StoryTypes.UNORDERED_LIST_ITEM.type.number to unOrderedListItemPreviewDrawer,
        StoryTypes.IMAGE.type.number to ImagePreviewDrawer(maxHeight = imageMaxHeight),
        StoryTypes.AI_ANSWER.type.number to AiAnswerPreviewDrawer(),
        StoryTypes.VIDEO.type.number to VideoPreviewDrawer()
    )
}

/** Documents and folders of the grid share it: a document is never taller than a folder. */
private val GRID_CARD_HEIGHT = 170.dp

const val PRESENTATION_ITEM_TEST_TAG = "presentationItem_"

@Composable
private fun presentationSubtitle(presentation: MenuItemUi.PresentationUi): String = when (presentation.local) {
    null -> if (presentation.isPublished) "Presentation · on the web" else "Presentation · private"
    LocalPresentationState.PLANNING, LocalPresentationState.WRITING -> LocalPresentationStrings.cardWriting()
    LocalPresentationState.STOPPED, LocalPresentationState.UNFINISHED -> LocalPresentationStrings.cardUnfinished()
    LocalPresentationState.READY -> LocalPresentationStrings.cardReady()
}

/** A picture in a grid card leaves room for the text under it. */
private val GRID_CARD_IMAGE_MAX_HEIGHT = 50.dp

/**
 * The card outline: one dynamic color when idle and another one when selected. It is part of the
 * swiped card (not of the box around it), so it moves with the card when swiping to select.
 */
@Composable
private fun Modifier.cardBorder(selected: Boolean): Modifier {
    val colors = WriteopiaTheme.colorScheme
    val color by animateColorAsState(
        targetValue = if (selected) colors.cardBorderSelected else colors.cardBorder,
        label = "cardBorder"
    )

    return this.border(
        width = if (selected) 3.dp else 1.dp,
        color = color,
        shape = MaterialTheme.shapes.large
    )
}

@Composable
private fun TapToStartButton(
    isEmpty: Boolean,
    newNote: () -> Unit,
    modifier: Modifier = Modifier,
    /** As short as the rows of the list. */
    asRow: Boolean = false
) {
    val isWeb = LocalPlatform.current == PlatformType.WEB

    Box(
        modifier
            .fillMaxWidth()
            .let { modifierLet ->
                if (isEmpty) {
                    modifierLet.fillMaxHeight().padding(bottom = 30.dp)
                } else if (asRow) {
                    modifierLet
                } else {
                    if (isWeb) {
                        modifierLet.height(260.dp)
                    } else {
                        modifierLet.height(400.dp)
                    }
                }
            }
            .let { modifierLet ->
                if (asRow) {
                    modifierLet.padding(2.dp)
                } else {
                    modifierLet.padding(top = if (isWeb) 0.dp else 10.dp, start = 6.dp, end = 6.dp)
                }
            }
            .background(
                WriteopiaTheme.colorScheme.cardBg,
                MaterialTheme.shapes.large
            )
            .border(
                width = 1.dp,
                color = WriteopiaTheme.colorScheme.cardBorder,
                shape = MaterialTheme.shapes.large
            )
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = newNote)
    ) {
        val text = WrStrings.tapToStart()

        Text(
            text = text,
            modifier = Modifier.align(Alignment.Center)
                .padding(if (asRow) 12.dp else 16.dp)
                .fillMaxWidth(),
            color = MaterialTheme.colorScheme.onBackground,
            style = if (asRow) {
                MaterialTheme.typography.bodyMedium
            } else {
                MaterialTheme.typography.titleLarge
            },
            fontFamily = FontFamily.Monospace,
            letterSpacing = if (asRow) 0.sp else 1.sp,
            textAlign = TextAlign.Center
        )
    }
}
