package io.writeopia.editor.features.editor.ui.screen

// import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.writeopia.commonui.ScrollAwareTopBar
import io.writeopia.commonui.splitForTopBar
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.editor.features.editor.ui.search.MobileInDocumentSearchBar
import io.writeopia.commonui.dialogs.confirmation.DeleteConfirmationDialog
import io.writeopia.commonui.folders.MoveSelectionSheet
import io.writeopia.editor.configuration.ui.DocumentIconSheet
import io.writeopia.editor.configuration.ui.HeaderEdition
import io.writeopia.editor.configuration.ui.NoteGlobalActionsMenu
import io.writeopia.editor.features.editor.ui.TextEditor
import io.writeopia.editor.features.editor.ui.desktop.edit.menu.SideEditorOptions
import io.writeopia.editor.features.editor.ui.tags.AddDocumentTagDialog
import io.writeopia.editor.features.editor.ui.tags.DocumentTagsDialog
import io.writeopia.editor.features.editor.ui.mobile.MobileAiSheet
import io.writeopia.editor.features.editor.viewmodel.AiTargetMode
import io.writeopia.editor.features.editor.viewmodel.NoteEditorViewModel
import io.writeopia.editor.features.editor.viewmodel.ShareDocument
import io.writeopia.editor.input.InputScreen
import io.writeopia.editor.input.rememberImagePickerLauncher
import io.writeopia.editor.model.EditState
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.span.Span
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.Tag
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.ui.components.EditionScreen
import io.writeopia.ui.drawer.factory.DefaultDrawersNative
import io.writeopia.ui.model.SelectionMetadata
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

const val NAVIGATE_BACK_TEST_TAG = "NoteEditorScreenNavigateBack"
const val NOTE_EDITION_SCREEN_TITLE_TEST_TAG = "noteEditionScreenTitle"

@Composable
internal fun NoteEditorScreen(
    isDarkTheme: Boolean,
    documentId: String?,
    title: String?,
    noteEditorViewModel: NoteEditorViewModel,
    navigateBack: () -> Unit,
    onDocumentLinkClick: (String) -> Unit,
    onNewDrawingClick: () -> Unit = {},
    onNewImageClick: () -> Unit = {},
    onDrawingClick: (StoryStep, String) -> Unit = { _, _ -> },
    nestedScrollConnection: NestedScrollConnection? = null,
    isToolbarVisible: Boolean = true,
    isWideLayout: Boolean = false,
    onPresentationClick: () -> Unit = {},
    showPresentation: Boolean = false,
    onDocumentDelete: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (documentId != null) {
        noteEditorViewModel.loadDocument(documentId)
    } else {
        noteEditorViewModel.createNewDocument(
            GenerateId.generate(),
            "Untitled",
//            stringResource(R.string.untitled)
        )
    }

    val launchImagePicker = rememberImagePickerLauncher { imagePath ->
        noteEditorViewModel.addImage(imagePath)
    }

    var showAiDialog by remember { mutableStateOf(false) }
    var showSelectedLinesAiDialog by remember { mutableStateOf(false) }
    var showFolderSelection by remember { mutableStateOf(false) }
    var showIconSheet by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            ScrollAwareTopBar(visible = isToolbarVisible) {
                TopBar(
                    titleState = noteEditorViewModel.currentTitle,
                    editableState = noteEditorViewModel.isEditable,
                    notFavoriteState = noteEditorViewModel.notFavorite,
                    navigationClick = {
                        noteEditorViewModel.handleBackAction(navigateBack = navigateBack)
                    },
                    shareDocument = noteEditorViewModel::onMoreOptionsClick,
                )
            }
        },
    ) { paddingValues ->
        // The document scrolls under the top bar when it fades away: its space goes in the list.
        val (outerPadding, contentTopPadding) = paddingValues.splitForTopBar()
        // The find bar keeps the space below the top bar until it has fully left, then the
        // document takes it: switching when it starts to leave would make the text jump.
        val searchBarState = remember {
            MutableTransitionState(noteEditorViewModel.showSearchState.value)
        }
        val searchBarTakesSpace = searchBarState.currentState || searchBarState.targetState
        val bottomPadding by animateDpAsState(
            targetValue = if (isToolbarVisible) 80.dp else 8.dp,
            label = "bottomPadding"
        )
        val scrollModifier = if (nestedScrollConnection != null) {
            Modifier
                .padding(top = outerPadding.calculateTopPadding())
                .padding(bottom = bottomPadding)
                .fillMaxSize()
                .nestedScroll(nestedScrollConnection)
                .imePadding()
        } else {
            Modifier
                .padding(top = outerPadding.calculateTopPadding())
                .padding(bottom = bottomPadding)
                .fillMaxSize()
                .imePadding()
        }
        Box(modifier = scrollModifier) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Below the bar, which it would otherwise sit under.
                MobileInDocumentSearchBar(
                    noteEditorViewModel,
                    modifier = Modifier.padding(top = contentTopPadding),
                    visibleState = searchBarState
                )

                TextEditor(
                    isDarkTheme,
                    noteEditorViewModel,
                    DefaultDrawersNative,
                    Modifier.weight(1F).padding(horizontal = 6.dp),
                    keyFn = { drawStory -> drawStory.mobileKey },
                    followFocus = true,
                    onDocumentLinkClick = onDocumentLinkClick,
                    onDrawingClick = onDrawingClick,
                    contentPadding = PaddingValues(
                        top = if (searchBarTakesSpace) 0.dp else contentTopPadding
                    )
                )

                if (!isWideLayout) {
                    BottomScreen(
                        noteEditorViewModel.isEditState,
                        metadataState = noteEditorViewModel.writeopiaManager.selectionMetadataState,
                        isDarkTheme,
                        noteEditorViewModel::undo,
                        noteEditorViewModel::redo,
                        noteEditorViewModel.canUndo,
                        noteEditorViewModel.canRedo,
                        noteEditorViewModel::onAddSpanClick,
                        noteEditorViewModel::deleteSelection,
                        noteEditorViewModel::copySelection,
                        noteEditorViewModel::cutSelection,
                        noteEditorViewModel::clearSelections,
                        noteEditorViewModel::onAddCheckListClick,
                        noteEditorViewModel::onAddListItemClick,
                        noteEditorViewModel::onAddCodeBlockClick,
                        noteEditorViewModel::addPage,
                        noteEditorViewModel::titleClick,
                        onAddPageCard = noteEditorViewModel::addPageCard,
                        onDrawingClick = onNewDrawingClick,
                        onImageClick = launchImagePicker,
                        onBoxClick = noteEditorViewModel::toggleHighLightBlock,
                        onCardClick = noteEditorViewModel::toggleCardBlock,
                        onAiClick = { showAiDialog = true },
                        onSelectedLinesAiClick = { showSelectedLinesAiDialog = true },
                        onIndentClick = noteEditorViewModel::onIndentClick,
                        onOutdentClick = noteEditorViewModel::onOutdentClick,
                        isWorkspaceOfflineState = noteEditorViewModel.isWorkspaceOffline
                    )
                }
            }

            if (isWideLayout) {
                SideEditorOptions(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 40.dp),
                    alignment = Alignment.CenterEnd,
                    isDarkTheme = isDarkTheme,
                    fontStyleSelected = { noteEditorViewModel.fontFamily },
                    currentModel = noteEditorViewModel.currentModel,
                    models = noteEditorViewModel.models,
                    isEditableState = noteEditorViewModel.isEditable,
                    isFavorite = noteEditorViewModel.notFavorite,
                    selectedMetadataState = noteEditorViewModel.selectionMetadataState,
                    sideMenuTabState = noteEditorViewModel.sideMenuTabState,
                    hasSelectedLinesState = noteEditorViewModel.hasSelectedLines,
                    boldClick = noteEditorViewModel::onAddSpanClick,
                    setEditable = noteEditorViewModel::toggleEditable,
                    checkItemClick = noteEditorViewModel::onAddCheckListClick,
                    listItemClick = noteEditorViewModel::onAddListItemClick,
                    codeBlockClick = noteEditorViewModel::onAddCodeBlockClick,
                    spreadsheetClick = { noteEditorViewModel.onAddSpreadsheetClick(3) },
                    highLightBlockClick = noteEditorViewModel::toggleHighLightBlock,
                    cardBlockClick = noteEditorViewModel::toggleCardBlock,
                    onPresentationClick = onPresentationClick,
                    showPresentation = showPresentation,
                    changeFontFamily = noteEditorViewModel::changeFontFamily,
                    addImage = noteEditorViewModel::addImage,
                    onImagePickRequest = launchImagePicker,
                    exportMarkdown = noteEditorViewModel::exportMarkdown,
                    exportJson = noteEditorViewModel::exportJson,
                    moveToClick = { showFolderSelection = true },
                    aiCommand = noteEditorViewModel::aiCommand,
                    addPage = noteEditorViewModel::addPage,
                    addPageCard = noteEditorViewModel::addPageCard,
                    deleteDocument = { showDeleteConfirmation = true },
                    toggleFavorite = noteEditorViewModel::toggleFavorite,
                    aiSummary = noteEditorViewModel::aiSummary,
                    aiActionPoints = noteEditorViewModel::aiActionPoints,
                    aiFaq = noteEditorViewModel::aiFaq,
                    aiTags = noteEditorViewModel::aiTags,
                    selectModel = noteEditorViewModel::selectModel,
                    changeSideMenuTab = noteEditorViewModel::changeSideMenu,
                    titleClick = noteEditorViewModel::titleClick,
                    onDrawingClick = onNewDrawingClick,
                    onPublishClick = noteEditorViewModel::showPublishDialog,
                    documentTagsState = noteEditorViewModel.documentTags,
                    onViewTagsClick = noteEditorViewModel::showTagsDialog,
                    onAddTagClick = noteEditorViewModel::showAddTagDialog,
                    onRemoveTagClick = noteEditorViewModel::removeTagFromDocument,
                    documentIconState = noteEditorViewModel.documentIcon,
                    onDocumentIconSelect = noteEditorViewModel::changeDocumentIcon,
                    onRemoveDocumentIcon = noteEditorViewModel::removeDocumentIcon,
                )
            }

            // Opened by the side menu on wide layouts and by the global actions menu on phones.
            if (showDeleteConfirmation) {
                DeleteConfirmationDialog(
                    onConfirmation = {
                        showDeleteConfirmation = false
                        noteEditorViewModel.deleteDocument(onDeleted = onDocumentDelete)
                    },
                    onCancel = { showDeleteConfirmation = false }
                )
            }

            if (showIconSheet) {
                DocumentIconSheet(
                    documentIconState = noteEditorViewModel.documentIcon,
                    onIconSelect = noteEditorViewModel::changeDocumentIcon,
                    onRemoveIcon = noteEditorViewModel::removeDocumentIcon,
                    onDismissRequest = { showIconSheet = false }
                )
            }

            if (showFolderSelection) {
                MoveSelectionSheet(
                    loadFolders = noteEditorViewModel::workspaceFolders,
                    excludedIds = emptySet(),
                    currentParentId = noteEditorViewModel.documentFolderId(),
                    onMove = { folderId ->
                        showFolderSelection = false
                        noteEditorViewModel.moveToFolder(folderId)
                    },
                    onDismissRequest = { showFolderSelection = false }
                )
            }

            // Both menus open these dialogs: the side menu on wide layouts and the global
            // actions menu on phones, so they live outside the wide-layout branch.
            val showTagsDialog by noteEditorViewModel.showTagsDialog.collectAsState()
            if (showTagsDialog) {
                val documentTags by noteEditorViewModel.documentTags.collectAsState()
                val isEditableForTags by noteEditorViewModel.isEditable.collectAsState()
                DocumentTagsDialog(
                    tags = documentTags,
                    isEditable = isEditableForTags,
                    onRemove = noteEditorViewModel::removeTagFromDocument,
                    onAddTag = {
                        noteEditorViewModel.hideTagsDialog()
                        noteEditorViewModel.showAddTagDialog()
                    },
                    onDismiss = noteEditorViewModel::hideTagsDialog
                )
            }

            val showAddTagDialog by noteEditorViewModel.showAddTagDialog.collectAsState()
            if (showAddTagDialog) {
                val workspaceTags by noteEditorViewModel.workspaceTags.collectAsState()
                val documentTagIds by noteEditorViewModel.writeopiaManager.documentTagIds.collectAsState()
                val canSuggestWithAi by noteEditorViewModel.canSuggestTagWithAi.collectAsState()
                val aiDraft by noteEditorViewModel.aiTagDraft.collectAsState()
                AddDocumentTagDialog(
                    workspaceTags = workspaceTags,
                    documentTagIds = documentTagIds,
                    canSuggestWithAi = canSuggestWithAi,
                    aiDraft = aiDraft,
                    onPickTag = noteEditorViewModel::addTagToDocument,
                    onCreateTag = noteEditorViewModel::createTag,
                    onSuggestWithAi = noteEditorViewModel::suggestTagWithAi,
                    onDismiss = noteEditorViewModel::hideAddTagDialog
                )
            }

            val headerEdition by noteEditorViewModel.editHeader.collectAsState()

            HeaderEdition(
                noteEditorViewModel = noteEditorViewModel,
                visibilityState = headerEdition,
                onDismissRequest = noteEditorViewModel::onHeaderEditionCancel
            )

            val showGlobalMenu by noteEditorViewModel.showGlobalMenu.collectAsState()

            AnimatedVisibility(
                visible = showGlobalMenu,
                enter = slideInVertically(
                    animationSpec = spring(
                        dampingRatio = 0.8F,
                        stiffness = Spring.StiffnessMediumLow,
                        visibilityThreshold = IntOffset.VisibilityThreshold
                    ),
                    initialOffsetY = { fullHeight -> fullHeight }
                ),
                exit = slideOutVertically(
                    targetOffsetY = { fullHeight -> fullHeight }
                )
            ) {
                NoteGlobalActionsMenu(
                    isEditableState = noteEditorViewModel.isEditable,
                    setEditable = noteEditorViewModel::toggleEditable,
                    isFavoriteState = noteEditorViewModel.notFavorite,
                    toggleFavorite = noteEditorViewModel::toggleFavorite,
                    onMoveToClick = { showFolderSelection = true },
                    onDeleteClick = { showDeleteConfirmation = true },
                    onShareJson = { noteEditorViewModel.shareDocumentInJson() },
                    onShareMd = { noteEditorViewModel.shareDocumentInMarkdown() },
                    changeFontFamily = noteEditorViewModel::changeFontFamily,
                    selectedState = noteEditorViewModel.fontFamily,
                    showPresentation = showPresentation,
                    onPresentationClick = onPresentationClick,
                    documentTagsState = noteEditorViewModel.documentTags,
                    onViewTagsClick = noteEditorViewModel::showTagsDialog,
                    onAddTagClick = noteEditorViewModel::showAddTagDialog,
                    onRemoveTagClick = noteEditorViewModel::removeTagFromDocument,
                    onIconClick = { showIconSheet = true },
                    onSearchClick = {
                        // The menu covers the editor: it closes, and the find bar takes its place.
                        noteEditorViewModel.onMoreOptionsClick()
                        noteEditorViewModel.showSearch()
                    },
                )
            }

            if (showAiDialog) {
                MobileAiSheet(
                    onDismissRequest = { showAiDialog = false },
                    hasSelectedLinesState = noteEditorViewModel.hasSelectedLines,
                    aiSummary = noteEditorViewModel::aiSummary,
                    aiActionPoints = noteEditorViewModel::aiActionPoints,
                    aiFaq = noteEditorViewModel::aiFaq,
                    aiTags = noteEditorViewModel::aiTags,
                    aiCommand = noteEditorViewModel::aiCommand,
                )
            }

            if (showSelectedLinesAiDialog) {
                MobileAiSheet(
                    onDismissRequest = { showSelectedLinesAiDialog = false },
                    hasSelectedLinesState = noteEditorViewModel.hasSelectedLines,
                    aiSummary = noteEditorViewModel::aiSummary,
                    aiActionPoints = noteEditorViewModel::aiActionPoints,
                    aiFaq = noteEditorViewModel::aiFaq,
                    aiTags = noteEditorViewModel::aiTags,
                    aiCommand = noteEditorViewModel::aiCommand,
                    fixedTargetMode = AiTargetMode.SELECTED_LINES,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    titleState: StateFlow<String>,
    editableState: StateFlow<Boolean>,
    notFavoriteState: StateFlow<Boolean>,
    modifier: Modifier = Modifier,
    navigationClick: () -> Unit = {},
    shareDocument: () -> Unit
) {
    val title by titleState.collectAsState()
    val isEditable by editableState.collectAsState()
    val notFavorite by notFavoriteState.collectAsState()

    TopAppBar(
        modifier = modifier.height(44.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    modifier = Modifier.semantics {
                        testTag = NOTE_EDITION_SCREEN_TITLE_TEST_TAG
                    },
                    text = title,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (!isEditable) {
                    Icon(
                        imageVector = WrIcons.lock,
                        contentDescription = "Lock",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }

                if (!notFavorite) {
                    Icon(
                        imageVector = WrIcons.favorites,
                        contentDescription = "Favorite",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        },
        navigationIcon = {
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    modifier = Modifier
                        .semantics {
                            testTag = NAVIGATE_BACK_TEST_TAG
                        }
                        .clip(CircleShape)
                        .clickable(onClick = navigationClick)
                        .padding(10.dp),
                    imageVector = WrIcons.backArrowMobile,
                    contentDescription = "",
//                    stringResource(R.string.back),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        },
        actions = {
            Icon(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = shareDocument)
                    .padding(9.dp),
                imageVector = WrIcons.moreVert,
                contentDescription = "",
                tint = MaterialTheme.colorScheme.onBackground
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background
        )
    )
}

private fun shareDocument(shareDocument: ShareDocument) {}

// @Preview
// @Composable
// private fun TopBar_Preview() {
//    Box(modifier = Modifier.background(Color.LightGray)) {
//        TopBar(titleState = MutableStateFlow("Title"), shareDocument = {})
//    }
// }
@Composable
private fun BottomScreen(
    editState: StateFlow<EditState>,
    metadataState: Flow<Set<SelectionMetadata>>,
    isDarkTheme: Boolean,
    unDo: () -> Unit = {},
    reDo: () -> Unit = {},
    canUndo: StateFlow<Boolean>,
    canRedo: StateFlow<Boolean>,
    onSpanSelected: (Span) -> Unit = {},
    deleteSelection: () -> Unit = {},
    copySelection: () -> Unit = {},
    cutSelection: () -> Unit = {},
    onClose: () -> Unit = {},
    onCheckItem: () -> Unit = {},
    onListItem: () -> Unit = {},
    onCodeBlock: () -> Unit = {},
    onAddPage: () -> Unit = {},
    titleClick: (Tag) -> Unit,
    onDrawingClick: () -> Unit = {},
    onImageClick: () -> Unit = {},
    onBoxClick: () -> Unit = {},
    onCardClick: () -> Unit = {},
    onAiClick: () -> Unit = {},
    onSelectedLinesAiClick: () -> Unit = {},
    onIndentClick: () -> Unit = {},
    onOutdentClick: () -> Unit = {},
    isWorkspaceOfflineState: StateFlow<Boolean> = MutableStateFlow(false),
    onAddPageCard: () -> Unit = {},
) {
    val edit by editState.collectAsState()

    val containerModifier = Modifier
        .widthIn(max = 500.dp)
        .padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
        .clip(MaterialTheme.shapes.large)
        .background(MaterialTheme.colorScheme.primary)

    AnimatedContent(
        targetState = edit,
        label = "bottomSheetAnimation",
        transitionSpec = {
            slideInVertically(
                animationSpec = spring(dampingRatio = 0.65F),
                initialOffsetY = { fullHeight -> fullHeight }
            ) togetherWith slideOutVertically(
                animationSpec = tween(durationMillis = 130),
                targetOffsetY = { fullHeight -> fullHeight }
            )
        }
    ) { editStateAnimated ->
        when (editStateAnimated) {
            EditState.TEXT -> {
                InputScreen(
                    modifier = containerModifier,
                    metadataState = metadataState,
                    isDarkTheme = isDarkTheme,
                    onAddSpan = onSpanSelected,
                    onBackPress = unDo,
                    onForwardPress = reDo,
                    canUndoState = canUndo,
                    canRedoState = canRedo,
                    onDrawingClick = onDrawingClick,
                    onImageClick = onImageClick,
                    onAiClick = onAiClick,
                    onIndentClick = onIndentClick,
                    onOutdentClick = onOutdentClick,
                    isWorkspaceOfflineState = isWorkspaceOfflineState
                )
            }

            EditState.SELECTED_TEXT -> {
                EditionScreen(
                    modifier = containerModifier,
                    metadataState = metadataState,
                    highlightButtonColor = WriteopiaTheme.colorScheme.optionsSelector,
                    onSpanClick = onSpanSelected,
                    onBoxClick = onBoxClick,
                    onCardClick = onCardClick,
                    onDelete = deleteSelection,
                    onCopy = copySelection,
                    onCut = cutSelection,
                    onClose = onClose,
                    checkboxClick = onCheckItem,
                    listItemClick = onListItem,
                    codeBlockClick = onCodeBlock,
                    onAiClick = onSelectedLinesAiClick,
                    onAddPage = onAddPage,
                    titleClick = titleClick,
                    isWorkspaceOfflineState = isWorkspaceOfflineState,
                    onAddPageCard = onAddPageCard,
                    pageLinkLabel = WrStrings.pageLink(),
                    pageCardLabel = WrStrings.pageCard()
                )
            }
        }
    }
}
