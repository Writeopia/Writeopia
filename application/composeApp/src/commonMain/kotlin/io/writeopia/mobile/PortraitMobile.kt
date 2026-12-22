package io.writeopia.mobile

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.currentBackStackEntryAsState
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.ui.AiTaskIndicator
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.common.utils.NotesNavigationType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.commonui.BarsDim
import io.writeopia.commonui.BarsDimOverlay
import io.writeopia.commonui.LocalBarsDim
import io.writeopia.commonui.LocalScrollAwareState
import io.writeopia.commonui.rememberScrollAwareState
import io.writeopia.drawing.di.DrawingInjection
import io.writeopia.editor.di.TextEditorInjector
import io.writeopia.features.search.di.SearchInjection
import io.writeopia.global.shell.di.SideMenuKmpInjector
import io.writeopia.model.AccentColor
import io.writeopia.model.isDarkTheme
import io.writeopia.navigation.NavItemName
import io.writeopia.navigation.Navigation
import io.writeopia.navigation.NavigationViewModel
import io.writeopia.sdk.models.drawing.DrawingData
import io.writeopia.navigation.notes.navigateToAccount
import io.writeopia.navigation.search.navigateToSearch
import io.writeopia.notemenu.data.usecase.NotesNavigationUseCase
import io.writeopia.documents.graph.di.DocumentsGraphInjection
import io.writeopia.notemenu.di.NotesMenuInjection
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.notemenu.navigation.NAVIGATION_PATH
import io.writeopia.notemenu.ui.screen.menu.ADD_MENU_ANIMATION_MILLIS
import io.writeopia.notemenu.navigation.NAVIGATION_TYPE
import io.writeopia.notemenu.navigation.NoteMenuDestiny
import io.writeopia.notemenu.navigation.navigateBackToNotes
import io.writeopia.notemenu.navigation.navigateToNotes
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.theme.accentWithContrast
import io.writeopia.viewmodel.UiConfigurationViewModel

@Composable
fun PortraitMobile(
    startDestination: String,
    navController: NavHostController,
    searchInjector: SearchInjection,
    uiConfigViewModel: UiConfigurationViewModel,
    notesMenuInjection: NotesMenuInjection,
    editorInjector: TextEditorInjector,
    navigationViewModel: NavigationViewModel,
    drawingInjection: DrawingInjection? = null,
    onDrawingSaved: (String, String, DrawingData) -> Unit = { _, _, _ -> },
    onBackgroundColor: (Color) -> Unit = {},
    modifier: Modifier = Modifier,
    builder: NavGraphBuilder.() -> Unit
) {
    val colorThemeState = uiConfigViewModel.listenForColorTheme { "disconnected_user" }
    val colorTheme by colorThemeState.collectAsState()
    val accentColorState = uiConfigViewModel.listenForAccentColor { "disconnected_user" }
    val accentColor by accentColorState.collectAsState()
    val scrollAwareState = rememberScrollAwareState()
    val sideMenuKmpInjector = remember { SideMenuKmpInjector() }
    // The documents graph reuses the desktop screen; the route must be registered to open it.
    val documentsGraphInjection = remember { DocumentsGraphInjection(RepositoryInjector.singleton()) }

    LaunchedEffect(navController) {
        navController.currentBackStackEntryFlow.collect { navEntry ->
            val navigationType = navEntry.savedStateHandle.get<String?>(NAVIGATION_TYPE)
            val navigationPath = navEntry.savedStateHandle.get<String?>(NAVIGATION_PATH)
            if (navigationType != null && navigationPath != null) {
                NotesNavigation.fromType(
                    NotesNavigationType.fromType(navigationType),
                    navigationPath
                ).let(NotesNavigationUseCase.singleton()::setNoteNavigation)
            }
        }
    }

    WriteopiaTheme(
        darkTheme = colorTheme.isDarkTheme(),
        accentColor = accentColor ?: AccentColor.DYNAMIC
    ) {
        val appBackground = WriteopiaTheme.colorScheme.globalBackground
        SideEffect { onBackgroundColor(appBackground) }

        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val isWideScreen = maxWidth > maxHeight

            // A screen just opened starts at its top, so its bars show, whatever the previous
            // screen was scrolled to.
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            // Lets a screen (the add menu of the phone) dim the navigation bar with itself.
            val barsDim = remember { BarsDim() }
            LaunchedEffect(navBackStackEntry?.id) { scrollAwareState.show() }

            // In portrait the top bars fade away with the scroll, over the content (like the
            // YouTube app). The wide layout has no top bars over its lists.
            CompositionLocalProvider(
                LocalScrollAwareState provides scrollAwareState.takeIf { !isWideScreen },
                LocalBarsDim provides barsDim,
            ) {
                Navigation(
                    isDarkTheme = colorTheme.isDarkTheme(),
                    startDestination = startDestination,
                    notesMenuInjection = notesMenuInjection,
                    sideMenuKmpInjector = sideMenuKmpInjector,
                    notesMenuWideLayout = isWideScreen,
                    navController = navController,
                    editorInjector = editorInjector,
                    drawingInjection = drawingInjection,
                    documentsGraphInjection = documentsGraphInjection,
                    // There is no side menu over the graph on mobile: the arrow is the way back, and
                    // its controls must sit above the overlaid bottom navigation bar.
                    graphNavigateBack = navController::navigateUp,
                    graphBottomBarPadding = if (scrollAwareState.isVisible && !isWideScreen) 80.dp else 0.dp,
                    graphTouchControls = true,
                    // In portrait Settings is a tab of the bottom bar, so it has no way back.
                    settingsAsTab = !isWideScreen,
                    selectedColorTheme = colorThemeState,
                    selectedAccentColor = accentColorState,
                    selectColorTheme = uiConfigViewModel::changeColorTheme,
                    selectAccentColor = uiConfigViewModel::changeAccentColor,
                    onDrawingSaved = onDrawingSaved,
                    searchInjection = searchInjector,
                    nestedScrollConnection = scrollAwareState.nestedScrollConnection,
                    isToolbarVisible = scrollAwareState.isVisible && !isWideScreen,
                    navigationBar = {},
                    builder = builder
                )
            }

            // Overlay navigation bar on top of content
            val currentDestination = navBackStackEntry?.destination
            val navigationItems by navigationViewModel.selectedNavigation.collectAsState()

            // Hide navigation bar on the sign-in and onboarding screens: every screen of the
            // sign-in graph (login, register, workspace sync, forgot password...) and the ones
            // outside it.
            val isAuthScreen = currentDestination == null ||
                currentDestination.hierarchy.any { destination ->
                    destination.route == Destinations.AUTH_MENU_INNER_NAVIGATION.id
                } ||
                currentDestination.route?.let { route ->
                    route.startsWith(Destinations.AUTH_MENU.id) ||
                        route.startsWith(Destinations.AUTH_REGISTER.id) ||
                        route.startsWith(Destinations.AUTH_RESET_PASSWORD.id) ||
                        route.startsWith(Destinations.AUTH_LOGIN.id) ||
                        route.startsWith(Destinations.EMAIL_CONFIRM.id) ||
                        route.startsWith(Destinations.PAYWALL.id) ||
                        route.startsWith(Destinations.CHOOSE_WORKSPACE.id) ||
                        route.startsWith(Destinations.WORKSPACE_TYPE_CHOICE.id) ||
                        route.startsWith(Destinations.START_APP.id)
                } == true

            // Screens of their own, with their own close button and a keyboard often open.
            val isFullScreen = currentDestination?.route?.let { route ->
                route.startsWith(Destinations.PRESENTATION_EDIT.id) ||
                    route.startsWith(Destinations.PRESENTATION_ASSISTANT.id)
            } == true

            // Hide the bottom navigation bar for every screen while in landscape (wide) mode.
            val showBottomBar = !isAuthScreen && !isFullScreen && !isWideScreen

            // The bar hides by its whole height, which includes the system navigation bar under
            // it: a fixed offset would leave a strip of it over the content at the bottom edge.
            var navBarHeightPx by remember { mutableIntStateOf(0) }
            val hiddenOffset = with(LocalDensity.current) { navBarHeightPx.toDp() }.coerceAtLeast(100.dp)
            val offsetY by animateDpAsState(
                targetValue = if (scrollAwareState.isVisible && showBottomBar) 0.dp else hiddenOffset,
                animationSpec = tween(durationMillis = 300),
                label = "navBarOffset"
            )

            if (showBottomBar) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .onSizeChanged { size -> navBarHeightPx = size.height }
                        .offset { IntOffset(0, offsetY.roundToPx()) }
                ) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.background,
                    ) {
                        // The home and the favorites share the notes screen, so the route alone
                        // can't tell them apart: the favorites are told by the navigation type.
                        val isFavoritesScreen = navBackStackEntry
                            ?.takeIf { entry -> entry.destination.route == NoteMenuDestiny.noteMenu() }
                            ?.savedStateHandle
                            ?.get<String?>(NAVIGATION_TYPE) == NotesNavigationType.FAVORITES.type

                        // The selected icon is the accent pushed away from the bar background until it
                        // reads well (the dynamic accent can be pale in light mode and dark in dark
                        // mode), and the others are dimmed so the difference is clear.
                        val barBackground = MaterialTheme.colorScheme.background
                        val selectedIconColor = accentWithContrast(
                            MaterialTheme.colorScheme.primary,
                            barBackground
                        )
                        val unselectedIconColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6F)

                        navigationItems.forEach { item ->
                            val matchesRoute =
                                currentDestination?.hierarchy?.any { destination ->
                                    destination.route?.let {
                                        NavItemName.selectRoute(it)
                                    }?.value == item.navItemName.value
                                } ?: false

                            val isSelected = when (item.navItemName) {
                                NavItemName.FAVORITES -> isFavoritesScreen
                                NavItemName.HOME -> matchesRoute && !isFavoritesScreen
                                else -> matchesRoute
                            }

                            val iconSize by animateDpAsState(
                                targetValue = if (isSelected) 28.dp else 24.dp,
                                animationSpec = tween(durationMillis = 200),
                                label = "iconSize"
                            )

                            NavigationBarItem(
                                selected = isSelected,
                                icon = {
                                    Icon(
                                        imageVector = item.navItemName.iconForNavItem(),
                                        contentDescription = item.navItemName.value,
                                        modifier = Modifier.size(iconSize)
                                    )
                                },
                                onClick = {
                                    if (!isSelected) {
                                        navController.navigateToItem(item.navItemName) {
                                            popUpTo(navController.graph.findStartDestination().route!!) {
                                                saveState = item.navItemName != NavItemName.SEARCH
                                            }
                                            launchSingleTop = true
                                            restoreState = item.navItemName != NavItemName.SEARCH
                                        }
                                    }
                                },
                                colors = NavigationBarItemDefaults.colors()
                                    .copy(
                                        selectedIconColor = selectedIconColor,
                                        unselectedIconColor = unselectedIconColor,
                                        selectedIndicatorColor = selectedIconColor.copy(alpha = 0.15F),
                                    )
                            )
                        }
                    }

                    BarsDimOverlay(barsDim, ADD_MENU_ANIMATION_MILLIS, Modifier.matchParentSize())
                }
            }

            // Progress of the AI tasks (summaries, presentations, model downloads), which run in
            // the background, so it floats over every screen of the app. It sits at the top, below
            // the top bars, away from the selection menu and the navigation bar.
            if (!isAuthScreen) {
                val aiTaskManager = remember { AiTaskManager.singleton() }

                AiTaskIndicator(
                    tasksFlow = aiTaskManager.tasks,
                    onClearFinished = aiTaskManager::clearFinishedTasks,
                    onCancelTask = aiTaskManager::cancelTask,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(start = 16.dp, top = 72.dp)
                )
            }
        }
    }
}

fun NavHostController.navigateToItem(
    navItem: NavItemName,
    builder: NavOptionsBuilder.() -> Unit
) {
    when (navItem) {
        // The home and the favorites are the same destination with different arguments, so a
        // single-top navigation between them would reuse the entry and keep the screen shown.
        // Both pop back to the home instead, and the favorites are opened right over it.
        NavItemName.HOME -> this.navigateBackToNotes(NotesNavigation.Root)
        NavItemName.FAVORITES -> {
            this.navigateBackToNotes(NotesNavigation.Root)
            this.navigateToNotes(NotesNavigation.Favorites)
        }
        NavItemName.SEARCH -> this.navigateToSearch(builder)
        NavItemName.SETTINGS -> this.navigateToAccount(builder)
    }
}

fun NavItemName.iconForNavItem(): ImageVector =
    when (this) {
        NavItemName.HOME -> WrIcons.home
        NavItemName.FAVORITES -> WrIcons.favorites
        NavItemName.SEARCH -> WrIcons.search
        NavItemName.SETTINGS -> WrIcons.settings
    }
