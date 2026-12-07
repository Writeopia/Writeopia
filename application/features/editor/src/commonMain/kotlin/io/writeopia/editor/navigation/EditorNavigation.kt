package io.writeopia.editor.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.encoding.decodeFromNavigation
import io.writeopia.editor.di.TextEditorInjector
import io.writeopia.editor.features.editor.copy.CopyManager
import io.writeopia.editor.features.editor.ui.screen.TextEditorScreen
import io.writeopia.editor.features.editor.viewmodel.NoteEditorViewModel
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.theme.WriteopiaTheme

@OptIn(ExperimentalSharedTransitionApi::class)
fun NavGraphBuilder.editorNavigation(
    isDarkTheme: Boolean,
    navigateBack: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope,
    editorInjector: TextEditorInjector,
    navigateToNote: (String) -> Unit,
    nestedScrollConnection: NestedScrollConnection? = null,
    isToolbarVisible: Boolean = true,
    isWideLayout: Boolean = false,
    navigateToNewDrawing: (String) -> Unit = {},
    navigateToEditDrawing: (String, StoryStep) -> Unit = { _, _ -> },
    onImagePick: () -> Unit = {}
) {
    sharedTransitionScope.run {
        composable(
            route = "${Destinations.EDITOR.id}/{noteId}/{noteTitle}?searchQuery={searchQuery}",
            arguments = listOf(
                navArgument("noteId") { type = NavType.StringType },
                // Words to find in the document once it opens: the global search found it by them.
                navArgument("searchQuery") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            ),
            enterTransition = {
                slideInHorizontally(
                    initialOffsetX = { intSize -> intSize }
                )
            },
            exitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { intSize -> intSize }
                )
            }
        ) { backStackEntry ->
            val noteId = backStackEntry.savedStateHandle.get<String?>("noteId")
            val noteTitle = backStackEntry.savedStateHandle.get<String?>("noteTitle")
                ?.decodeFromNavigation()
            val parentFolderId = backStackEntry.savedStateHandle.get<String?>("parentFolderId")

            if (noteId != null && noteTitle != null) {
                val noteDetailsViewModel =
                    editorInjector.provideNoteDetailsViewModel(
                        parentFolderId ?: "root",
                        copyManager = CopyManager(LocalClipboardManager.current)
                    )

                noteDetailsViewModel.setTheme(isDarkTheme)

                val searchQuery = backStackEntry.savedStateHandle.get<String?>("searchQuery")
                LaunchedEffect(searchQuery) {
                    if (searchQuery != null) {
                        // Consumed, so coming back to the document doesn't search it again.
                        backStackEntry.savedStateHandle["searchQuery"] = null
                        noteDetailsViewModel.showSearch()
                        noteDetailsViewModel.searchInDocument(searchQuery.decodeFromNavigation())
                    }
                }

                TextEditorScreen(
                    noteId.takeIf { it != "null" },
                    noteTitle.takeIf { it != "null" },
                    isDarkTheme,
                    noteDetailsViewModel,
                    navigateBack = navigateBack,
                    onDocumentLinkClick = navigateToNote,
                    onNewDrawingClick = { navigateToNewDrawing(noteId) },
                    onNewImageClick = onImagePick,
                    onDrawingClick = { storyStep, _ ->
                        navigateToEditDrawing(noteId, storyStep)
                    },
                    nestedScrollConnection = nestedScrollConnection,
                    isToolbarVisible = isToolbarVisible,
                    isWideLayout = isWideLayout,
                    modifier = sharedModifier(this, noteId)
                )
            } else {
                throw IllegalArgumentException("The arguments for this route are wrong!")
            }
        }

        composable(route = "${Destinations.EDITOR.id}/{parentFolderId}") { backStackEntry ->
            val parentFolderId = backStackEntry.savedStateHandle.get<String?>("parentFolderId")
            val notesDetailsViewModel: NoteEditorViewModel =
                editorInjector.provideNoteDetailsViewModel(
                    parentFolderId ?: "root",
                    copyManager = CopyManager(LocalClipboardManager.current)
                ).apply {
                    setTheme(isDarkTheme)
                }

            val documentId = notesDetailsViewModel.writeopiaManager.documentInfo.value.id

            TextEditorScreen(
                documentId = null,
                title = null,
                isDarkTheme = isDarkTheme,
                noteEditorViewModel = notesDetailsViewModel,
                navigateBack = navigateBack,
                onDocumentLinkClick = navigateToNote,
                onNewDrawingClick = { navigateToNewDrawing(documentId) },
                onNewImageClick = onImagePick,
                onDrawingClick = { storyStep, _ ->
                    navigateToEditDrawing(documentId, storyStep)
                },
                nestedScrollConnection = nestedScrollConnection,
                isToolbarVisible = isToolbarVisible,
                isWideLayout = isWideLayout,
                modifier = Modifier.background(
                    WriteopiaTheme.colorScheme.cardBg,
                    MaterialTheme.shapes.large
                ),
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.sharedModifier(
    animatedVisibilityScope: AnimatedVisibilityScope,
    documentId: String
) =
    Modifier
        .sharedBounds(
            rememberSharedContentState(key = "noteInit$documentId"),
            animatedVisibilityScope = animatedVisibilityScope,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds
        )
        .background(WriteopiaTheme.colorScheme.cardBg, MaterialTheme.shapes.large)
