package io.writeopia.editor.features.editor.ui.screen

import io.writeopia.claudecode.ui.blockedInAiMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import io.writeopia.claudecode.ClaudeCodeBridge
import io.writeopia.editor.features.editor.ui.desktop.DesktopNoteEditorScreen
import io.writeopia.editor.features.editor.viewmodel.NoteEditorViewModel
import io.writeopia.editor.features.presentation.ui.PresentationsHost
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.ui.drawer.factory.DefaultDrawersDesktop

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
    // The Presentation button: the cloud AI publishes a deck of the document, online workspaces only.
    val presentations = noteEditorViewModel.presentations
    val showPresentation = presentations?.let { it.isAvailable.collectAsState().value } ?: false

    // Claude Code writes into the editor on screen: it says it is there while it shows.
    val manager = noteEditorViewModel.writeopiaManager
    DisposableEffect(manager) {
        // It can also draw header pictures for the document, through the editor's view model.
        ClaudeCodeBridge.attach(manager, noteEditorViewModel::drawHeaderImage)
        onDispose { ClaudeCodeBridge.detach(manager) }
    }

    // Desktop always shows SideEditorOptions regardless of window shape, so isWideLayout is unused here.
    DesktopNoteEditorScreen(
        isDarkTheme = isDarkTheme,
        documentId = documentId,
        noteEditorViewModel = noteEditorViewModel,
        drawersFactory = DefaultDrawersDesktop,
        onPresentationClick = { presentations?.openDialog() },
        showPresentation = showPresentation,
        onDocumentLinkClick = onDocumentLinkClick,
        onDrawingClick = onDrawingClick,
        onNewDrawingClick = onNewDrawingClick,
        onDocumentDelete = navigateBack,
        // While Claude Code writes, the person watches: no clicks nor typing in the editor.
        modifier = modifier.blockedInAiMode()
    )

    if (presentations != null) {
        PresentationsHost(presentations)
    }
}
