package io.writeopia.notemenu.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.encoding.decodeFromNavigation
import io.writeopia.common.utils.encoding.encodeForNavigation
import io.writeopia.di.LocalAiConfigInjector
import io.writeopia.model.ColorThemeOption
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.common.utils.NotesNavigationType
import io.writeopia.notemenu.di.NotesMenuInjection
import io.writeopia.notemenu.ui.screen.menu.NotesMenuScreen
import io.writeopia.notemenu.ui.screen.presentation.PresentationEditRoute
import io.writeopia.notemenu.viewmodel.ChooseNoteViewModel
import io.writeopia.presentationassistant.PresentationAssistantInjector
import io.writeopia.presentationassistant.PresentationAssistantScreen

const val NAVIGATION_TYPE = "type"
const val NAVIGATION_PATH = "path"

private const val PRESENTATION_ID = "presentationId"
private const val PRESENTATION_FOLDER = "folderId"
private const val PRESENTATION_TITLE = "title"

object NoteMenuDestiny {
    fun noteMenu() = "${Destinations.CHOOSE_NOTE.id}/{$NAVIGATION_TYPE}/{$NAVIGATION_PATH}"

    fun presentationEdit() = "${Destinations.PRESENTATION_EDIT.id}/{$PRESENTATION_ID}?$PRESENTATION_TITLE={$PRESENTATION_TITLE}"

    fun presentationAssistant() = "${Destinations.PRESENTATION_ASSISTANT.id}?$PRESENTATION_FOLDER={$PRESENTATION_FOLDER}"
}

/**
 * Opens the presentation assistant (the "+" menu's Presentation); the presentation goes in
 * [folderId], the folder open, or the top level.
 */
fun NavController.navigateToPresentationAssistant(folderId: String) {
    navigate("${Destinations.PRESENTATION_ASSISTANT.id}?$PRESENTATION_FOLDER=${folderId.encodeForNavigation()}") {
        launchSingleTop = true
    }
}

/** The folder a presentation made from [this] notes screen goes in: the folder open, else the top level. */
private fun NotesNavigation.presentationFolder(): String =
    if (this is NotesNavigation.Folder) id else NotesNavigation.Root.id

/** Opens the edit screen of a presentation as a screen of its own (mobile). */
fun NavController.navigateToPresentationEdit(presentationId: String, title: String) {
    navigate(
        "${Destinations.PRESENTATION_EDIT.id}/${presentationId.encodeForNavigation()}" +
            "?$PRESENTATION_TITLE=${title.encodeForNavigation()}"
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
fun NavGraphBuilder.notesMenuNavigation(
    isDarkTheme: Boolean,
    notesMenuInjection: NotesMenuInjection,
    localAiConfigInjector: LocalAiConfigInjector? = null,
    navigationController: NavController,
    sharedTransitionScope: SharedTransitionScope,
    selectColorTheme: (ColorThemeOption) -> Unit,
    navigateToNote: (String, String) -> Unit,
    navigateToNewNote: () -> Unit,
    navigateToAccount: () -> Unit,
    navigateToForceGraph: () -> Unit,
    navigateToFolders: (NotesNavigation) -> Unit,
    nestedScrollConnection: NestedScrollConnection? = null,
    isToolbarVisible: Boolean = true,
    navigationBar: @Composable () -> Unit,
    isWideLayout: Boolean = false,
    sideMenuContent: @Composable () -> Unit = {},
) {
    composable(
        route = NoteMenuDestiny.noteMenu(),
        arguments = listOf(
            navArgument(NAVIGATION_TYPE) {
                type = NavType.StringType
                defaultValue = NotesNavigationType.ROOT.type
            },
            navArgument(NAVIGATION_PATH) {
                type = NavType.StringType
                defaultValue = ""
            },
        ),
    ) { backStackEntry ->
        val navigationType = backStackEntry.savedStateHandle.get<String?>(NAVIGATION_TYPE)
        val navigationPath = backStackEntry.savedStateHandle.get<String?>(NAVIGATION_PATH)
        val notesNavigation = if (navigationType != null && navigationPath != null) {
            NotesNavigation.fromType(
                NotesNavigationType.fromType(navigationType),
                navigationPath
            )
        } else {
            NotesNavigation.Root
        }

        val chooseNoteViewModel: ChooseNoteViewModel =
            notesMenuInjection.provideChooseNoteViewModel(notesNavigation = notesNavigation)
        val localAiConfigController = localAiConfigInjector?.provideLocalAiConfigController()

        ClearSelectionOnEnter(chooseNoteViewModel)

        NotesMenuScreen(
            isDarkTheme = isDarkTheme,
            folderId = notesNavigation.id,
            chooseNoteViewModel = chooseNoteViewModel,
            localAiConfigController = localAiConfigController,
            navigationController = navigationController,
            animatedVisibilityScope = this@composable,
            sharedTransitionScope = sharedTransitionScope,
            onNewNoteClick = navigateToNewNote,
            onNoteClick = navigateToNote,
            onAccountClick = navigateToAccount,
            selectColorTheme = selectColorTheme,
            navigateToFolders = navigateToFolders,
            addFolder = chooseNoteViewModel::addFolder,
            editFolder = chooseNoteViewModel::editFolder,
            onForceGraphSelected = navigateToForceGraph,
            nestedScrollConnection = nestedScrollConnection,
            isToolbarVisible = isToolbarVisible,
            navigationBar = navigationBar,
            isWideLayout = isWideLayout,
            sideMenuContent = sideMenuContent,
            onNewPresentation = { navigationController.navigateToPresentationAssistant(notesNavigation.presentationFolder()) },
            modifier = Modifier.background(MaterialTheme.colorScheme.background)
        )
    }

    composable(
        route = NoteMenuDestiny.presentationEdit(),
        arguments = listOf(
            navArgument(PRESENTATION_ID) { type = NavType.StringType },
            navArgument(PRESENTATION_TITLE) {
                type = NavType.StringType
                defaultValue = ""
            },
        ),
    ) { backStackEntry ->
        val presentationId = backStackEntry.savedStateHandle.get<String?>(PRESENTATION_ID)?.decodeFromNavigation()
        val title = backStackEntry.savedStateHandle.get<String?>(PRESENTATION_TITLE)?.decodeFromNavigation().orEmpty()
        val viewModel = notesMenuInjection.providePresentationEditViewModel()

        if (presentationId != null && viewModel != null) {
            PresentationEditRoute(
                viewModel = viewModel,
                presentationId = presentationId,
                title = title,
                navigateBack = { navigationController.popBackStack() },
            )
        } else {
            LaunchedEffect(Unit) { navigationController.popBackStack() }
        }
    }

    composable(
        route = NoteMenuDestiny.presentationAssistant(),
        arguments = listOf(
            navArgument(PRESENTATION_FOLDER) {
                type = NavType.StringType
                defaultValue = NotesNavigation.Root.id
            },
        ),
    ) { backStackEntry ->
        val folderId = backStackEntry.savedStateHandle.get<String?>(PRESENTATION_FOLDER)?.decodeFromNavigation()
            ?: NotesNavigation.Root.id

        PresentationAssistantInjector.rememberAvailableAis()?.let { ais ->
            PresentationAssistantScreen(
                viewModel = PresentationAssistantInjector.provideViewModel(folderId, ais),
                onClose = { navigationController.popBackStack() },
            )
        }
    }

    composable(route = Destinations.MAIN_APP.id) { backStackEntry ->
        val notesNavigation = NotesNavigation.Root

        val chooseNoteViewModel: ChooseNoteViewModel =
            notesMenuInjection.provideChooseNoteViewModel(notesNavigation = notesNavigation)
        val localAiConfigController = localAiConfigInjector?.provideLocalAiConfigController()

        ClearSelectionOnEnter(chooseNoteViewModel)

        NotesMenuScreen(
            isDarkTheme = isDarkTheme,
            folderId = notesNavigation.id,
            chooseNoteViewModel = chooseNoteViewModel,
            localAiConfigController = localAiConfigController,
            navigationController = navigationController,
            animatedVisibilityScope = this@composable,
            sharedTransitionScope = sharedTransitionScope,
            onNewNoteClick = navigateToNewNote,
            onNoteClick = navigateToNote,
            onAccountClick = navigateToAccount,
            selectColorTheme = selectColorTheme,
            navigateToFolders = navigateToFolders,
            addFolder = chooseNoteViewModel::addFolder,
            editFolder = chooseNoteViewModel::editFolder,
            onForceGraphSelected = navigateToForceGraph,
            nestedScrollConnection = nestedScrollConnection,
            isToolbarVisible = isToolbarVisible,
            navigationBar = navigationBar,
            isWideLayout = isWideLayout,
            sideMenuContent = sideMenuContent,
            onNewPresentation = { navigationController.navigateToPresentationAssistant(notesNavigation.presentationFolder()) },
            modifier = Modifier.background(MaterialTheme.colorScheme.background)
        )
    }
}

/**
 * The selection is shared by every notes screen, so it would follow the user into another
 * folder or back to the previous one. It's dropped each time a notes screen is shown.
 */
@Composable
private fun ClearSelectionOnEnter(chooseNoteViewModel: ChooseNoteViewModel) {
    LaunchedEffect(Unit) {
        chooseNoteViewModel.clearSelection()
    }
}

/** [clearStack] removes every screen below, so back from the notes leaves the app. */
fun NavController.navigateToNotes(navigation: NotesNavigation, clearStack: Boolean = false) {
    val route = when (navigation) {
        is NotesNavigation.Folder, is NotesNavigation.Tag ->
            "${Destinations.CHOOSE_NOTE.id}/${navigation.navigationType.type}/${navigation.id}"

        NotesNavigation.Favorites, NotesNavigation.Root ->
            "${Destinations.CHOOSE_NOTE.id}/${navigation.navigationType.type}/path"
    }

    navigate(route) {
        if (clearStack) {
            popUpTo(graph.id) { inclusive = true }
        }
    }
}

/**
 * Goes back to a folder of the breadcrumb (or the root), popping the screens above it when it's
 * already on the back stack, so the stack doesn't grow with each tap; opens it otherwise.
 */
fun NavController.navigateBackToNotes(navigation: NotesNavigation) {
    // Popping by route can't tell two folders apart: the route matching ignores the arguments
    // of the entries, so the first folder screen from the top always matches. The entry is
    // found by its arguments instead and everything above it is popped.
    @Suppress("RestrictedApi")
    val stack = currentBackStack.value
    val target = stack.lastOrNull { entry -> entry.shows(navigation) }

    when {
        target == null -> navigateToNotes(navigation)

        else -> repeat(stack.size - 1 - stack.indexOf(target)) { popBackStack() }
    }
}

private fun NavBackStackEntry.shows(navigation: NotesNavigation): Boolean =
    when (navigation) {
        is NotesNavigation.Folder, is NotesNavigation.Tag ->
            destination.route == NoteMenuDestiny.noteMenu() &&
                savedStateHandle.get<String?>(NAVIGATION_TYPE) == navigation.navigationType.type &&
                savedStateHandle.get<String?>(NAVIGATION_PATH) == navigation.id

        NotesNavigation.Favorites ->
            destination.route == NoteMenuDestiny.noteMenu() &&
                savedStateHandle.get<String?>(NAVIGATION_TYPE) == navigation.navigationType.type

        NotesNavigation.Root -> destination.route == Destinations.MAIN_APP.id || showsRootNotes()
    }

private fun NavBackStackEntry.showsRootNotes(): Boolean =
    destination.route == NoteMenuDestiny.noteMenu() &&
        savedStateHandle.get<String?>(NAVIGATION_TYPE) == NotesNavigationType.ROOT.type
