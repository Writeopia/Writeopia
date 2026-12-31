package io.writeopia.desktop

import io.writeopia.core.folders.di.DocumentTagsInjector
import io.writeopia.claudecode.RepositoryLiveTags
import io.writeopia.claudecode.ApiLivePresentations
import io.writeopia.core.folders.di.WorkspaceInjection
import io.writeopia.sdk.models.document.Folder
import io.writeopia.common.utils.NotesNavigation
import io.writeopia.notemenu.data.usecase.NotesNavigationUseCase
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.auth.core.di.AuthCoreInjectionNeo
import io.writeopia.core.folders.di.FoldersInjector
import io.writeopia.claudecode.RepositoryLiveFolders
import io.writeopia.claudecode.RepositoryLiveReader
import io.writeopia.claudecode.ClaudeCodeBridge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.writeopia.account.ui.AccountDeletionStartedScreen
import io.writeopia.auth.core.di.setupBearerTokenHandler
import io.writeopia.auth.navigation.authNavigation
import io.writeopia.auth.navigation.navigateToApp
import io.writeopia.auth.navigation.startScreen
import io.writeopia.auth.navigation.ReturnToStartOnSessionExpiry
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.keyboard.KeyboardCommands
import io.writeopia.common.utils.keyboard.isMultiSelectionTrigger
import io.writeopia.model.AccentColor
import io.writeopia.model.isDarkTheme
import io.writeopia.navigation.ScreenLoading
import io.writeopia.notemenu.di.UiConfigurationInjector
import io.writeopia.notes.desktop.components.DesktopApp
import io.writeopia.resources.CommonImages
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.sqldelight.database.DatabaseCreation
import io.writeopia.sqldelight.database.DatabaseFactory
import io.writeopia.sqldelight.database.driver.DriverFactory
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.di.LocalAiInjection
import io.writeopia.localpresentations.DesktopPresentations
import io.writeopia.localpresentations.LocalPresentationsProvider
import io.writeopia.sqldelight.di.WriteopiaDbInjector
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.update.ui.DesktopUpdatePrompt
import io.writeopia.ui.image.ImageLoadConfig
import io.writeopia.ui.keyboard.KeyboardEvent
import io.writeopia.common.utils.ALLOW_BACKEND
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.sqldelight.di.SqlDelightDaoInjector
import io.writeopia.claudecode.server.ClaudeCodeServer
import io.writeopia.genai.di.GenAiInjection
import io.writeopia.writingagent.di.WritingAgentInjection
import io.writeopia.notes.desktop.tabs.DesktopTabsHost
import io.writeopia.notes.desktop.tabs.TabPlace
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

private const val APP_DIRECTORY = ".writeopia"
private const val DB_VERSION = 1

fun main() {
    setLinuxWindowClass()

    application {
        App()
    }
}

@Composable
private fun ApplicationScope.App(onCloseRequest: () -> Unit = ::exitApplication) {
    ImageLoadConfig.configImageLoad()

    val coroutineScope = rememberCoroutineScope()

    val homeDirectory: String = System.getProperty("user.home")
    val appDirectory = File(homeDirectory, APP_DIRECTORY)

    val dbName = "writeopia_$DB_VERSION.db"
    val dbPath = "$appDirectory${File.separator}$dbName"
    val url = "jdbc:sqlite:$dbPath"

    if (!appDirectory.exists()) {
        appDirectory.mkdirs()
    }

    val databaseStateFlow = DatabaseFactory.createDatabaseAsState(
        DriverFactory(),
        url = url,
        coroutineScope = coroutineScope
    )

    val selectionState = MutableStateFlow(false)
    // A SharedFlow without replay: each key press reaches the collectors once, and a screen that
    // starts collecting later doesn't receive the last shortcut again. The buffer lets tryEmit
    // succeed from the key handler without suspending.
    val keyboardEventFlow = MutableSharedFlow<KeyboardEvent>(extraBufferCapacity = 64)
    val sendEvent = { keyboardEvent: KeyboardEvent ->
        keyboardEventFlow.tryEmit(keyboardEvent)
    }

    val handleKeyboardEvent: (KeyEvent) -> Boolean = { keyEvent ->
        selectionState.value = keyEvent.isMultiSelectionTrigger()

        when {
            // While Claude Code writes, the editor's shortcuts (undo, delete, paste...) do nothing.
            ClaudeCodeBridge.aiMode.value.isOn -> false

            KeyboardCommands.isDeleteEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.DELETE)
                false
            }

            KeyboardCommands.isSelectAllEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.SELECT_ALL)
                false
            }

            KeyboardCommands.isBoxEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.BOX)
                false
            }

            KeyboardCommands.isBoldEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.BOLD)
                false
            }

            KeyboardCommands.isItalicEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.ITALIC)
                false
            }

            KeyboardCommands.isUnderlineEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.UNDERLINE)
                false
            }

            KeyboardCommands.isLinkEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.LINK)
                false
            }

            KeyboardCommands.isLocalSaveEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.LOCAL_SAVE)
                false
            }

            KeyboardCommands.isCopyEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.COPY)
                false
            }

            KeyboardCommands.isCutEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.CUT)
                false
            }

            KeyboardCommands.isQuestionEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.AI_QUESTION)
                false
            }

            KeyboardCommands.isCancelEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.CANCEL)
                true
            }

            KeyboardCommands.isAcceptAiEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.ACCEPT_AI)
                false
            }

            KeyboardCommands.isUndoKeyboardEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.UNDO)
                false
            }

            KeyboardCommands.isRedoKeyboardEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.REDO)
                false
            }

            KeyboardCommands.isEquationEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.EQUATION)
                false
            }

            KeyboardCommands.isSearchEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.SEARCH)
                false
            }

            KeyboardCommands.isListEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.LIST)
                false
            }

            KeyboardCommands.isFontLargerEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.FONT_LARGER)
                false
            }

            KeyboardCommands.isFontSmallerEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.FONT_SMALLER)
                false
            }

            KeyboardCommands.isFontResetEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.FONT_RESET)
                false
            }

            KeyboardCommands.isShiftArrowUpEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.SHIFT_ARROW_UP)
                false
            }

            KeyboardCommands.isShiftArrowDownEvent(keyEvent) -> {
                sendEvent(KeyboardEvent.SHIFT_ARROW_DOWN)
                false
            }

            else -> false
        }
    }

    // The tabs of the workspace on screen, set by DesktopApp; the shortcuts below act on them.
    val tabsHost = remember { DesktopTabsHost() }
    val tabsStore = remember { PrefsTabsStore() }

    // A Tab pressed with Ctrl moved between tabs: its release is swallowed, even when Ctrl was
    // let go first, so the editor never reads it as an ordinary Tab (accepting the AI's text).
    val swallowTabRelease = remember { AtomicBoolean(false) }

    // Tab shortcuts are seen before the focused text field: the editor would take Ctrl + Tab.
    val handlePreviewKeyEvent: (KeyEvent) -> Boolean = { keyEvent ->
        val tabs = tabsHost.state
        when {
            KeyboardCommands.isTabKeyUp(keyEvent) && swallowTabRelease.getAndSet(false) -> true

            tabs == null -> false

            // Switching tabs would take the editor away from Claude Code while it writes.
            ClaudeCodeBridge.aiMode.value.isOn -> false

            KeyboardCommands.isNewTabEvent(keyEvent) -> {
                tabs.open(TabPlace.Root)
                true
            }

            KeyboardCommands.isCloseTabEvent(keyEvent) -> {
                tabs.closeActive()
                true
            }

            KeyboardCommands.isNextTabEvent(keyEvent) -> {
                tabs.next()
                if (KeyboardCommands.isTabKeyDown(keyEvent)) swallowTabRelease.set(true)
                true
            }

            KeyboardCommands.isPreviousTabEvent(keyEvent) -> {
                tabs.previous()
                if (KeyboardCommands.isTabKeyDown(keyEvent)) swallowTabRelease.set(true)
                true
            }

            else -> KeyboardCommands.selectTabIndex(keyEvent)
                ?.let { index ->
                    tabs.select(index)
                    true
                }
                ?: false
        }
    }

    val windowState = rememberWindowState(
        width = 1100.dp,
        height = 800.dp,
        position = WindowPosition(Alignment.Center)
    )

    val topDoubleBarClick = {
        if (windowState.placement == WindowPlacement.Floating) {
            windowState.placement = WindowPlacement.Maximized
        } else {
            windowState.placement = WindowPlacement.Floating
        }
    }

    val appFn = @Composable {
        when (val databaseState = databaseStateFlow.collectAsState().value) {
            is DatabaseCreation.Complete -> {
                val database = databaseState.writeopiaDb

                WriteopiaDbInjector.initialize(database)
                RepositoryInjector.initialize(SqlDelightDaoInjector.singleton())
                WriteopiaConnectionInjector.setBaseUrl(
                    "https://writeopia.io"
                    // "http://localhost:8080"
                )
                setupBearerTokenHandler()

                // Initialize GenAI (Cloud AI) for the desktop app
                GenAiInjection.initialize(
                    baseUrl = "https://writeopia.io"
                )
                WritingAgentInjection.initialize(baseUrl = "https://writeopia.io")
                // The presentations of the local AI: kept next to the database, never sent anywhere
                remember {
                    val presentations = DesktopPresentations(
                        folder = File(appDirectory, "presentations"),
                        aiTasks = AiTaskManager.singleton(),
                        ai = {
                            val userId = AuthCoreInjectionNeo.singleton().provideAuthRepository().getUser().id
                            LocalAiInjection.singleton().provideRepository().structuredAi(userId)
                        },
                    )
                    LocalPresentationsProvider.install(presentations::forWorkspace)
                }
                // The local MCP server for Claude Code, off until turned on in the settings
                remember {
                    ClaudeCodeServer.install(
                        appVersion = "desktop",
                        folders = RepositoryLiveFolders(
                            folderRepository = FoldersInjector.singleton().provideFoldersRepository(),
                            documentRepository = SqlDelightDaoInjector.singleton().provideDocumentRepository(),
                            workspaceId = {
                                (
                                    AuthCoreInjectionNeo.singleton().provideAuthRepository().getWorkspace()
                                        ?: Workspace.disconnectedWorkspace()
                                ).id
                            },
                            currentFolder = {
                                (NotesNavigationUseCase.singleton().navigationState.value as? NotesNavigation.Folder)?.id
                                    ?: Folder.ROOT_PATH
                            },
                        ),
                        tags = RepositoryLiveTags(
                            tagRepository = DocumentTagsInjector.singleton().provideDocumentTagRepository(),
                            workspaceId = {
                                (
                                    AuthCoreInjectionNeo.singleton().provideAuthRepository().getWorkspace()
                                        ?: Workspace.disconnectedWorkspace()
                                ).id
                            },
                        ),
                        search = AppLiveSearch(
                            workspaceId = {
                                (
                                    AuthCoreInjectionNeo.singleton().provideAuthRepository().getWorkspace()
                                        ?: Workspace.disconnectedWorkspace()
                                ).id
                            },
                        ),
                        reader = RepositoryLiveReader(
                            documentRepository = { RepositoryInjector.singleton().provideDocumentRepository() },
                            workspaceId = {
                                (
                                    AuthCoreInjectionNeo.singleton().provideAuthRepository().getWorkspace()
                                        ?: Workspace.disconnectedWorkspace()
                                ).id
                            },
                        ),
                        presentations = ApiLivePresentations(
                            api = WorkspaceInjection.singleton().provideWebPresentationsApi(),
                            onlineWorkspaceId = {
                                val auth = AuthCoreInjectionNeo.singleton().provideAuthRepository()
                                auth.getWorkspace()
                                    ?.id
                                    ?.takeIf { id -> id != Workspace.disconnectedWorkspace().id && auth.isLoggedIn() }
                            },
                        ),
                    )
                }

                val uiConfigurationInjector = UiConfigurationInjector.singleton()

                val uiConfigurationViewModel = uiConfigurationInjector
                    .provideUiConfigurationViewModel()

                val colorTheme =
                    uiConfigurationViewModel.listenForColorTheme { "disconnected_user" }
                val accentColorState =
                    uiConfigurationViewModel.listenForAccentColor { "disconnected_user" }
                val accentColor by accentColorState.collectAsState()

                val navigationController = rememberNavController()

                if (ALLOW_BACKEND) ReturnToStartOnSessionExpiry(navigationController)

                WriteopiaTheme(
                    darkTheme = colorTheme.value.isDarkTheme(),
                    accentColor = accentColor ?: AccentColor.DYNAMIC
                ) {
                    Box(
                        modifier = Modifier
                            .background(WriteopiaTheme.colorScheme.globalBackground)
                    ) {
                        NavHost(
                            navController = navigationController,
                            startDestination = if (ALLOW_BACKEND) {
                                Destinations.START_APP.id
                            } else {
                                Destinations.MAIN_APP.id
                            }
                        ) {
                            startScreen(navigationController, colorTheme)

                            composable(route = Destinations.MAIN_APP.id) {
                                DesktopApp(
                                    selectionState = selectionState,
                                    keyboardEventFlow = keyboardEventFlow,
                                    coroutineScope = coroutineScope,
                                    tabsStore = tabsStore,
                                    tabsHost = tabsHost,
                                    colorThemeOption = colorTheme,
                                    accentColorOption = accentColorState,
                                    selectColorTheme =
                                        uiConfigurationViewModel::changeColorTheme,
                                    selectAccentColor =
                                        uiConfigurationViewModel::changeAccentColor,
                                    toggleMaxScreen = topDoubleBarClick,
                                    navigateToRegister = {
                                        navigationController.navigate(
                                            Destinations.AUTH_MENU_INNER_NAVIGATION.id
                                        )
                                    },
                                    navigateToResetPassword = {
                                        navigationController.navigate(
                                            Destinations.AUTH_RESET_PASSWORD.id
                                        )
                                    },
                                    navigateToChooseWorkspace = {
                                        navigationController.navigate(Destinations.START_APP.id) {
                                            popUpTo(navigationController.graph.startDestinationId) {
                                                inclusive = true
                                            }
                                        }
                                    },
                                    navigateToSpaceChoice = {
                                        navigationController.navigate(
                                            Destinations.WORKSPACE_TYPE_CHOICE.id
                                        ) {
                                            popUpTo(navigationController.graph.startDestinationId) {
                                                inclusive = true
                                            }
                                        }
                                    },
                                    navigateToAccountDeletionStarted = {
                                        navigationController.navigate(
                                            Destinations.ACCOUNT_DELETION_STARTED.id
                                        ) {
                                            popUpTo(navigationController.graph.startDestinationId) {
                                                inclusive = true
                                            }
                                        }
                                    }
                                )
                            }

                            composable(route = Destinations.ACCOUNT_DELETION_STARTED.id) {
                                AccountDeletionStartedScreen(
                                    logout = {
                                        // Resets the nav graph back to START_APP so the login-state
                                        // check re-runs and can land on the space-choice screen.
                                        navigationController.navigate(
                                            Destinations.START_APP.id
                                        ) {
                                            popUpTo(navigationController.graph.startDestinationId) {
                                                inclusive = true
                                            }
                                        }
                                    }
                                )
                            }

                            authNavigation(
                                navController = navigationController,
                                colorThemeOption = colorTheme
                            ) {
                                navigationController.navigateToApp()
                            }
                        }

                        DesktopUpdatePrompt()
                    }
                }
            }

            DatabaseCreation.Loading -> {
                ScreenLoading()
            }
        }
    }

    Window(
        onCloseRequest = onCloseRequest,
        title = "",
        state = windowState,
        onPreviewKeyEvent = handlePreviewKeyEvent,
        onKeyEvent = handleKeyboardEvent,
        icon = CommonImages.logo()
    ) {
        Box(Modifier.fillMaxSize()) {
            LaunchedEffect(window.rootPane) {
                with(window.rootPane) {
                    putClientProperty("apple.awt.transparentTitleBar", true)
                    putClientProperty("apple.awt.fullWindowContent", true)
                }
            }

            CompositionLocalProvider(LocalPlatform provides PlatformType.DESKTOP) {
                appFn()
            }
        }
    }
}
