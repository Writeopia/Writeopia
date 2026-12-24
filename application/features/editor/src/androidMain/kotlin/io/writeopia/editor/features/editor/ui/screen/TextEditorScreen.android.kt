package io.writeopia.editor.features.editor.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import io.writeopia.editor.features.editor.viewmodel.NoteEditorViewModel
import io.writeopia.editor.features.presentation.ui.PresentationsHost
import io.writeopia.sdk.models.story.StoryStep

@Composable
actual fun TextEditorScreen(
    documentId: String?,
    title: String?,
    isDarkTheme: Boolean,
    noteEditorViewModel: NoteEditorViewModel,
    navigateBack: () -> Unit,
    onDocumentLinkClick: (String) -> Unit,
    onNewDrawingClick: () -> Unit,
    onNewImageClick: () -> Unit,
    onDrawingClick: (StoryStep, String) -> Unit,
    nestedScrollConnection: NestedScrollConnection?,
    isToolbarVisible: Boolean,
    isWideLayout: Boolean,
    modifier: Modifier
) {
    // The Presentation button: the cloud AI publishes a deck of the document, online workspaces only.
    val presentations = noteEditorViewModel.presentations
    val showPresentation = presentations?.let { it.isAvailable.collectAsState().value } ?: false

    NoteEditorScreen(
        isDarkTheme = isDarkTheme,
        documentId = documentId,
        title = title,
        noteEditorViewModel = noteEditorViewModel,
        navigateBack = navigateBack,
        onDocumentLinkClick = onDocumentLinkClick,
        onNewDrawingClick = onNewDrawingClick,
        onNewImageClick = onNewImageClick,
        onDrawingClick = onDrawingClick,
        nestedScrollConnection = nestedScrollConnection,
        isToolbarVisible = isToolbarVisible,
        isWideLayout = isWideLayout,
        onPresentationClick = { presentations?.openDialog() },
        showPresentation = showPresentation,
        onDocumentDelete = navigateBack,
        modifier = modifier
    )

    if (presentations != null) {
        PresentationsHost(presentations, shareAsSheet = true)
    }
}
