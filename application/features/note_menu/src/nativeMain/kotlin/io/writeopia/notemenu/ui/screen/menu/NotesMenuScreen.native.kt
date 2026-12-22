package io.writeopia.notemenu.ui.screen.menu

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.navigation.NavController
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.controller.LocalAiConfigController
import io.writeopia.model.ColorThemeOption
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.notemenu.navigation.navigateBackToNotes
import io.writeopia.notemenu.navigation.navigateToPresentationEdit
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
actual fun NotesMenuScreen(
    isDarkTheme: Boolean,
    folderId: String,
    chooseNoteViewModel: ChooseNoteViewModel,
    localAiConfigController: LocalAiConfigController?,
    navigationController: NavController,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onNewNoteClick: () -> Unit,
    onNoteClick: (String, String) -> Unit,
    onAccountClick: () -> Unit,
    onForceGraphSelected: () -> Unit,
    selectColorTheme: (ColorThemeOption) -> Unit,
    navigateToFolders: (NotesNavigation) -> Unit,
    addFolder: () -> Unit,
    editFolder: (MenuItemUi.FolderUi) -> Unit,
    nestedScrollConnection: NestedScrollConnection?,
    isToolbarVisible: Boolean,
    navigationBar: @Composable () -> Unit,
    isWideLayout: Boolean,
    sideMenuContent: @Composable () -> Unit,
    onNewPresentation: (() -> Unit)?,
    modifier: Modifier
) {
    MobileChooseNoteScreen(
        isDarkTheme = isDarkTheme,
        folderId = folderId,
        chooseNoteViewModel = chooseNoteViewModel,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        navigateToNote = onNoteClick,
        newNote = onNewNoteClick,
        navigateToAccount = onAccountClick,
        navigateToNotes = navigateToFolders,
        navigateBack = { navigationController.navigateUp() },
        nestedScrollConnection = nestedScrollConnection,
        isToolbarVisible = isToolbarVisible,
        navigationBar = navigationBar,
        isWideLayout = isWideLayout,
        sideMenuContent = sideMenuContent,
        onCurrentFolderDeleted = { navigationController.popBackStack() },
        navigateToAncestor = navigationController::navigateBackToNotes,
        navigateToForceGraph = onForceGraphSelected,
        navigateToPresentationEdit = navigationController::navigateToPresentationEdit,
        newPresentation = onNewPresentation,
        modifier = modifier,
    )
}
