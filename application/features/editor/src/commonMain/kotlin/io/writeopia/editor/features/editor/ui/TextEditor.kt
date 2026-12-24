package io.writeopia.editor.features.editor.ui

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.drawing.ui.drawer.DrawingPreviewDrawer
import io.writeopia.editor.configuration.ui.DrawConfigFactory
import io.writeopia.editor.features.editor.ui.dialogs.DrawingOptionsDialog
import io.writeopia.editor.features.editor.ui.dialogs.EquationEditDialog
import io.writeopia.editor.features.editor.viewmodel.NoteEditorViewModel
import io.writeopia.model.Font
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.ui.WriteopiaEditor
import io.writeopia.ui.drawer.factory.DrawersFactory
import io.writeopia.ui.model.DrawStory
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun TextEditor(
    isDarkTheme: Boolean,
    noteEditorViewModel: NoteEditorViewModel,
    drawersFactory: DrawersFactory,
    modifier: Modifier = Modifier,
    keyFn: (DrawStory) -> Int = { drawStory ->
        drawStory.desktopKey + (drawStory.cursor?.position?.hashCode() ?: 0)
    },
    onDocumentLinkClick: (String) -> Unit,
    onDrawingClick: (StoryStep, String) -> Unit = { _, _ -> },
    listState: LazyListState = rememberLazyListState(),
    /** Padding inside the scroll, as for a top bar drawn over the document. */
    contentPadding: PaddingValues = PaddingValues(0.dp),
    /**
     * Keeps the line with the focus on screen (mobile, where a line drawn off screen can't take
     * the focus without the virtual keyboard closing for a moment).
     */
    followFocus: Boolean = false,
) {
    val storyState by noteEditorViewModel.toDrawWithDecoration.collectAsState()
    val editable by noteEditorViewModel.isEditable.collectAsState()
    val position by noteEditorViewModel.scrollToPosition.collectAsState()
    val commentConversations by noteEditorViewModel.commentConversations.collectAsState()

    if (position != null) {
        LaunchedEffect(position, block = {
            noteEditorViewModel.scrollToPosition.collectLatest { position ->
                if (position == -1) {
                    // With followFocus the list already brings the new line in.
                    if (!followFocus) listState.animateScrollBy(70F)
                } else if (position != null) {
                    listState.scrollToItem(position, scrollOffset = -100)
                }
            }
        })
    }

    val fontFamilyEnum by noteEditorViewModel.fontFamily.collectAsState()
    val fontFamily by remember {
        derivedStateOf {
            when (fontFamilyEnum) {
                Font.SYSTEM -> FontFamily.Default
                Font.SERIF -> FontFamily.Serif
                Font.MONOSPACE -> FontFamily.Monospace
                Font.CURSIVE -> FontFamily.Cursive
            }
        }
    }
    val isEditable by noteEditorViewModel.isEditable.collectAsState()
    val fontScale by noteEditorViewModel.fontScale.collectAsState()
    val density = LocalDensity.current
    val drawConfig = remember { DrawConfigFactory.getDrawConfig() }

    val convertingDrawingIds by noteEditorViewModel.convertingDrawingIds.collectAsState()
    val convertingDrawingIdsState = rememberUpdatedState(convertingDrawingIds)
    val drawingPreviewDrawer = remember(onDrawingClick) {
        DrawingPreviewDrawer(
            onDrawingClick = onDrawingClick,
            onDelete = noteEditorViewModel.writeopiaManager::onDelete,
            drawConfig = drawConfig,
            onSelected = noteEditorViewModel.writeopiaManager::onSelected,
            onDragStart = noteEditorViewModel.writeopiaManager::onDragStart,
            onDragStop = noteEditorViewModel.writeopiaManager::onDragStop,
            onOptionsClick = noteEditorViewModel::onDrawingOptionsClick,
            convertingIds = { convertingDrawingIdsState.value }
        )
    }

    // The dialogs of the drawings and equations live here, shared by every platform's screen.
    val drawingOptions by noteEditorViewModel.drawingOptions.collectAsState()
    drawingOptions?.let { options ->
        DrawingOptionsDialog(
            state = options,
            onConvertToEquation = noteEditorViewModel::convertDrawingToEquation,
            onDismiss = noteEditorViewModel::dismissDrawingOptions
        )
    }

    val equationEdition by noteEditorViewModel.equationEdition.collectAsState()
    equationEdition?.let { edition ->
        EquationEditDialog(
            state = edition,
            onLatexChange = noteEditorViewModel::onEquationLatexChange,
            onSave = noteEditorViewModel::saveEquation,
            onDismiss = noteEditorViewModel::dismissEquationEdition
        )
    }
//
//    val commentUiState = remember(storyState, commentConversations) {
//        resolveCommentUiState(storyState, commentConversations)
//    }

//    Box {
    // The zoom (Cmd/Ctrl + and -) scales the text only: every sp in the document, nothing in dp.
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * fontScale)
    ) {
        WriteopiaEditor(
            modifier = modifier.widthIn(max = 850.dp),
            contentPadding = contentPadding,
            editable = editable,
            listState = listState,
            keyFn = keyFn,
            followFocus = followFocus,
            drawers = drawersFactory.create(
                noteEditorViewModel.writeopiaManager,
                onHeaderClick = noteEditorViewModel::onHeaderClick,
                editable = isEditable,
                aiExplanation = WrStrings.aiExplanation(),
                isDarkTheme = isDarkTheme,
                drawConfig = drawConfig,
                fontFamily = fontFamily,
                generateSection = noteEditorViewModel::aiSection,
                receiveExternalFile = noteEditorViewModel::receiveExternalFile,
                onDocumentLinkClick = onDocumentLinkClick,
                linkLeadingIcon = WrIcons.pageStyle,
                customDrawers = mapOf(
                    StoryTypes.DRAWING.type.number to drawingPreviewDrawer
                )
            ),
            storyState = storyState,
        )
    }

//        CommentThreadOverlay(
//            uiState = commentUiState,
//            editable = editable,
//            onCreateComment = { text, target ->
//                noteEditorViewModel.createComment(text, target) != null
//            },
//            onReply = { conversationId, text ->
//                noteEditorViewModel.addComment(conversationId, text) != null
//            },
//            onDeleteComment = { conversationId, commentId ->
//                noteEditorViewModel.deleteComment(conversationId, commentId)
//            },
//            onDeleteConversation = { conversationId ->
//                noteEditorViewModel.deleteCommentConversation(conversationId)
//            },
//            modifier = Modifier
//                .align(Alignment.TopEnd)
//                .padding(top = 8.dp, end = 8.dp),
//        )
//    }
}
