package io.writeopia.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import io.writeopia.account.navigation.accountMenuNavigation
import io.writeopia.account.navigation.navigateToSettingsAccount
import io.writeopia.account.navigation.navigateToSettingsAi
import io.writeopia.account.navigation.navigateToSettingsAppearance
import io.writeopia.account.navigation.navigateToSettingsCloudAi
import io.writeopia.account.navigation.navigateToSettingsHeaderImages
import io.writeopia.account.navigation.navigateToSettingsSubscription
import io.writeopia.account.navigation.navigateToSettingsTags
import io.writeopia.account.navigation.navigateToSettingsWorkspace
import io.writeopia.account.navigation.navigateToSettingsTeams
import io.writeopia.account.navigation.navigateToUserAdd
import io.writeopia.account.navigation.navigateToUserEdit
import io.writeopia.account.navigation.navigateToUserSearch
import io.writeopia.account.navigation.navigateToWorkspaceUsers
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.documents.graph.di.DocumentsGraphInjection
import io.writeopia.documents.graph.navigation.documentsGraphNavigation
import io.writeopia.documents.graph.navigation.navigateToForceGraph
import io.writeopia.drawing.di.DrawingInjection
import io.writeopia.drawing.navigation.drawingNavigation
import io.writeopia.drawing.navigation.navigateToDrawing
import io.writeopia.editor.di.TextEditorInjector
import io.writeopia.sdk.models.drawing.DrawingData
import io.writeopia.editor.navigation.editorNavigation
import io.writeopia.features.notifications.navigation.notificationsNavigation
import io.writeopia.features.search.di.SearchInjection
import io.writeopia.features.search.navigation.searchNavigation
import io.writeopia.global.shell.SideGlobalMenu
import io.writeopia.global.shell.di.SideMenuKmpInjector
import io.writeopia.global.shell.viewmodel.GlobalShellViewModel
import io.writeopia.model.AccentColor
import io.writeopia.model.ColorThemeOption
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.navigation.notes.navigateToAccount
import io.writeopia.navigation.notes.navigateToFolder
import io.writeopia.navigation.notes.navigateToNewNote
import io.writeopia.navigation.notes.navigateToNote
import io.writeopia.navigation.notes.navigateToNoteMobile
import io.writeopia.navigation.notes.navigateToNoteWithSearch
import io.writeopia.navigation.search.navigateToSearch
import io.writeopia.notemenu.di.NotesMenuInjection
import io.writeopia.notemenu.navigation.navigateToNotes
import io.writeopia.notemenu.navigation.notesMenuNavigation
import io.writeopia.notemenu.viewmodel.FolderStateController

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Navigation(
    isDarkTheme: Boolean,
    startDestination: String,
    navController: NavHostController = rememberNavController(),
    notesMenuInjection: NotesMenuInjection,
    documentsGraphInjection: DocumentsGraphInjection? = null,
    graphNavigateBack: (() -> Unit)? = null,
    graphBottomBarPadding: Dp = 0.dp,
    graphTouchControls: Boolean = false,
    settingsAsTab: Boolean = false,
    sideMenuKmpInjector: SideMenuKmpInjector? = null,
    notesMenuWideLayout: Boolean = false,
    editorInjector: TextEditorInjector,
    drawingInjection: DrawingInjection? = null,
    searchInjection: SearchInjection? = null,
    selectedColorTheme: StateFlow<ColorThemeOption?>,
    selectedAccentColor: StateFlow<AccentColor?>,
    selectColorTheme: (ColorThemeOption) -> Unit,
    selectAccentColor: (AccentColor) -> Unit,
    onDrawingSaved: (String, String, DrawingData) -> Unit = { _, _, _ -> },
    onImagePick: () -> Unit = {},
    nestedScrollConnection: NestedScrollConnection? = null,
    isToolbarVisible: Boolean = true,
    navigationBar: @Composable () -> Unit,
    builder: NavGraphBuilder.() -> Unit
) {
    val wideNotesMenuShellViewModel: GlobalShellViewModel? =
        if (notesMenuWideLayout && sideMenuKmpInjector != null) {
            val globalShellViewModel = sideMenuKmpInjector.provideSideMenuViewModel()

            LaunchedEffect("initGlobalShellViewModelForWideNotesMenu") {
                globalShellViewModel.init()
            }

            globalShellViewModel
        } else {
            null
        }

    val notesMenuSideContent: @Composable () -> Unit = {
        val globalShellViewModel = wideNotesMenuShellViewModel

        if (globalShellViewModel != null) {
            val density = LocalDensity.current
            val sideMenuWidth by globalShellViewModel.showSideMenuState.collectAsState()

            Box {
                SideGlobalMenu(
                    modifier = Modifier.fillMaxHeight(),
                    foldersState = globalShellViewModel.sideMenuItems,
                    width = sideMenuWidth.dp,
                    homeClick = { navController.navigateToNotes(NotesNavigation.Root) },
                    favoritesClick = { navController.navigateToNotes(NotesNavigation.Favorites) },
                    graphClick = if (documentsGraphInjection != null) {
                        { navController.navigateToForceGraph() }
                    } else {
                        null
                    },
                    settingsClick = { navController.navigateToAccount() },
                    addFolder = globalShellViewModel::addFolder,
                    editFolder = globalShellViewModel::editFolder,
                    navigateToFolder = { id ->
                        navController.navigateToNotes(NotesNavigation.Folder(id))
                    },
                    navigateToEditDocument = navController::navigateToNote,
                    moveRequest = globalShellViewModel::moveToFolder,
                    expandFolder = globalShellViewModel::expandFolder,
                    searchClick = { navController.navigateToSearch() },
                    highlightContent = {},
                    changeIcon = globalShellViewModel::changeIcons,
                    toggleMaxScreen = {},
                    isSyncingState = globalShellViewModel.isSyncingState,
                    isLoadingContentState = globalShellViewModel.isLoadingContentState
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(10.dp)
                        .align(Alignment.CenterEnd)
                        .draggable(
                            orientation = Orientation.Horizontal,
                            state = rememberDraggableState { delta ->
                                globalShellViewModel.moveSideMenu(sideMenuWidth + delta / density.density)
                            },
                            onDragStopped = { globalShellViewModel.saveMenuWidth() }
                        )
                )
            }
        }
    }

    SharedTransitionLayout {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            predictivePopEnterTransition = { swipeEdge -> systemBackEnter(swipeEdge) },
            predictivePopExitTransition = { swipeEdge -> systemBackExit(swipeEdge) },
        ) {
            notesMenuNavigation(
                isDarkTheme = isDarkTheme,
                notesMenuInjection = notesMenuInjection,
                localAiConfigInjector = sideMenuKmpInjector,
                navigationController = navController,
                sharedTransitionScope = this@SharedTransitionLayout,
                selectColorTheme = selectColorTheme,
                navigateToNote = navController::navigateToNote,
                navigateToAccount = navController::navigateToAccount,
                navigateToNewNote = navController::navigateToNewNote,
                navigateToFolders = navController::navigateToFolder,
                navigateToForceGraph = navController::navigateToForceGraph,
                nestedScrollConnection = nestedScrollConnection,
                isToolbarVisible = isToolbarVisible,
                navigationBar = navigationBar,
                isWideLayout = notesMenuWideLayout,
                sideMenuContent = notesMenuSideContent
            )

            if (documentsGraphInjection != null) {
                documentsGraphNavigation(
                    documentsGraphInjection = documentsGraphInjection,
                    onOpenDocument = navController::navigateToNote,
                    onOpenFolder = { id -> navController.navigateToNotes(NotesNavigation.Folder(id)) },
                    onOpenTag = { id -> navController.navigateToNotes(NotesNavigation.Tag(id)) },
                    navigateBack = graphNavigateBack,
                    bottomBarPadding = graphBottomBarPadding,
                    touchControls = graphTouchControls,
                )
            }

            editorNavigation(
                isDarkTheme = isDarkTheme,
                navigateBack = navController::navigateUp,
                editorInjector = editorInjector,
                sharedTransitionScope = this@SharedTransitionLayout,
                nestedScrollConnection = nestedScrollConnection,
                isToolbarVisible = isToolbarVisible,
                isWideLayout = notesMenuWideLayout,
                navigateToNote = { id ->
                    navController.navigateToNote(id, title = "")
                },
                navigateToNewDrawing = { documentId ->
                    navController.navigateToDrawing(documentId)
                },
                navigateToEditDrawing = { documentId, storyStep ->
                    navController.navigateToDrawing(
                        documentId = documentId,
                        storyStepId = storyStep.id,
                        drawingJson = storyStep.text
                    )
                },
                onImagePick = onImagePick
            )

            if (drawingInjection != null) {
                drawingNavigation(
                    drawingInjection = drawingInjection,
                    navigateBack = navController::navigateUp,
                    onDrawingSaved = onDrawingSaved
                )
            }

            accountMenuNavigation(
                navigateToAuthMenu = {
                    navController.navigate(Destinations.AUTH_MENU_INNER_NAVIGATION.id)
                },
                navigateToChooseWorkspace = {
                    navController.navigate(Destinations.START_APP.id) {
                        popUpTo(navController.graph.startDestinationId) { inclusive = true }
                    }
                },
                navigateToSpaceChoice = {
                    navController.navigate(Destinations.WORKSPACE_TYPE_CHOICE.id) {
                        popUpTo(navController.graph.startDestinationId) { inclusive = true }
                    }
                },
                resetPassword = {
                    navController.navigate(Destinations.AUTH_RESET_PASSWORD.id)
                },
                navigateToAccountDeletionStarted = {
                    FolderStateController.clearInstance()

                    navController.navigate(Destinations.ACCOUNT_DELETION_STARTED.id) {
                        popUpTo(navController.graph.startDestinationId) { inclusive = true }
                    }
                },
                navigationClick = navController::navigateUp,
                showSettingsBackArrow = !settingsAsTab,
                navigateToSettingsTeams = navController::navigateToSettingsTeams,
                navigateToSettingsAppearance = navController::navigateToSettingsAppearance,
                navigateToSettingsAccount = navController::navigateToSettingsAccount,
                navigateToSettingsSubscription = navController::navigateToSettingsSubscription,
                navigateToSettingsAi = navController::navigateToSettingsAi,
                navigateToDocument = navController::navigateToNoteMobile,
                navigateToSettingsCloudAi = navController::navigateToSettingsCloudAi,
                navigateToSettingsWorkspace = navController::navigateToSettingsWorkspace,
                navigateToSettingsHeaderImages = navController::navigateToSettingsHeaderImages,
                navigateToSettingsTags = navController::navigateToSettingsTags,
                navigateToWorkspaceUsers = navController::navigateToWorkspaceUsers,
                navigateToUserSearch = navController::navigateToUserSearch,
                navigateToUserAdd = navController::navigateToUserAdd,
                navigateToUserEdit = navController::navigateToUserEdit,
                navigateBackToWorkspaceUsers = {
                    // Pop back to workspace users screen (pop search and add screens)
                    navController.popBackStack(
                        route = "${Destinations.SETTINGS_WORKSPACE_USERS.id}/{workspaceId}/{workspaceName}",
                        inclusive = false
                    )
                },
                selectedColorTheme = selectedColorTheme,
                selectedAccentColor = selectedAccentColor,
                selectColorTheme = selectColorTheme,
                selectAccentColor = selectAccentColor,
                isToolbarVisible = isToolbarVisible,
                nestedScrollConnection = nestedScrollConnection
            )

            if (searchInjection != null) {
                searchNavigation(
                    searchInjection,
                    navigateToDocument = navController::navigateToNote,
                    navigateToFolder = navController::navigateToFolder,
                    navigateToDocumentWithSearch = navController::navigateToNoteWithSearch,
                    navigationClick = navController::navigateUp,
                    nestedScrollConnection = nestedScrollConnection,
                    isToolbarVisible = isToolbarVisible,
                    navigationBar = navigationBar
                )
            }

            notificationsNavigation(
                navigationClick = navController::navigateUp,
                nestedScrollConnection = nestedScrollConnection,
                isToolbarVisible = isToolbarVisible,
                navigationBar = navigationBar
            )

            builder()
        }
    }
}
