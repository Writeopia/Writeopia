package io.writeopia.editor.features.editor.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import io.writeopia.editor.features.editor.ui.desktop.DesktopNoteEditorScreen
import io.writeopia.editor.features.editor.viewmodel.NoteEditorViewModel
import io.writeopia.editor.features.presentation.ui.PresentationsHost
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.ui.drawer.factory.DefaultDrawersJs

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
    modifier: Modifier,
) {
    // The Presentation button: the cloud AI publishes a deck of the document.
    val presentations = noteEditorViewModel.presentations
    val showPresentation = presentations?.let { it.isAvailable.collectAsState().value } ?: false

    // Desktop/web always show SideEditorOptions regardless of window shape, so isWideLayout is unused here.
    DesktopNoteEditorScreen(
        isDarkTheme = isDarkTheme,
        documentId = documentId,
        noteEditorViewModel = noteEditorViewModel,
        drawersFactory = DefaultDrawersJs,
        onPresentationClick = { presentations?.openDialog() },
        showPresentation = showPresentation,
        onDocumentLinkClick = onDocumentLinkClick,
        onDrawingClick = onDrawingClick,
        onNewDrawingClick = onNewDrawingClick,
        onDocumentDelete = navigateBack,
        modifier = modifier
    )

    if (presentations != null) {
        PresentationsHost(presentations)
    }
}
