package io.writeopia.notemenu.ui.screen.menu

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun ChooseNoteScreen(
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
    navigateToPresentationEdit: ((String, String) -> Unit)? = null,
    newPresentation: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val hasSelectedNotes by chooseNoteViewModel.hasSelectedNotes.collectAsState()
    val editState by chooseNoteViewModel.editState.collectAsState()

    BackHandler(hasSelectedNotes || editState) {
        when {
            editState -> {
                chooseNoteViewModel.cancelEditMenu()
            }

            hasSelectedNotes -> {
                chooseNoteViewModel.clearSelection()
            }
        }
    }

    MobileChooseNoteScreen(
        isDarkTheme = isDarkTheme,
        folderId = folderId,
        chooseNoteViewModel = chooseNoteViewModel,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        navigateToNote = navigateToNote,
        newNote = newNote,
        navigateToAccount = navigateToAccount,
        navigateToNotes = navigateToNotes,
        navigateBack = navigateBack,
        nestedScrollConnection = nestedScrollConnection,
        isToolbarVisible = isToolbarVisible,
        navigationBar = navigationBar,
        isWideLayout = isWideLayout,
        sideMenuContent = sideMenuContent,
        onCurrentFolderDeleted = onCurrentFolderDeleted,
        navigateToAncestor = navigateToAncestor,
        navigateToForceGraph = navigateToForceGraph,
        navigateToPresentationEdit = navigateToPresentationEdit,
        newPresentation = newPresentation,
        modifier = modifier,
    )
}
