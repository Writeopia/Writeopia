package io.writeopia.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeViewport
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.ExperimentalBrowserHistoryApi
import androidx.navigation.bindToBrowserNavigation
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.writeopia.account.ui.AccountDeletionStartedScreen
import io.writeopia.auth.core.di.setupBearerTokenHandler
import io.writeopia.auth.navigation.authNavigation
import io.writeopia.auth.navigation.startScreen
import io.writeopia.common.utils.ALLOW_BACKEND
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.commonui.v4.LocalWrV4Input
import io.writeopia.commonui.v4.WrV4Input
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.editor.features.site.ui.SiteScreen
import io.writeopia.editor.features.site.viewmodel.SiteViewModel
import io.writeopia.model.AccentColor
import io.writeopia.model.isDarkTheme
import io.writeopia.global.shell.di.SideMenuKmpInjector
import io.writeopia.notemenu.di.NotesMenuWebInjection
import io.writeopia.notemenu.di.UiConfigurationInjector
import io.writeopia.notes.desktop.components.DesktopApp
import io.writeopia.genai.di.GenAiInjection
import io.writeopia.writingagent.di.WritingAgentInjection
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.sqldelight.di.SqlDelightDaoInjector
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.ui.drawer.factory.DefaultDrawersJs
import io.writeopia.ui.image.ImageLoadConfig
import io.writeopia.ui.keyboard.KeyboardEvent
import kotlinx.browser.window
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.configureWebResources

@OptIn(ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)
fun main() {
    // Configure web resources to use absolute paths from the domain root.
    // This is required for client-side routing (e.g., /site/{documentId}) where
    // relative paths would incorrectly resolve based on the current URL path.
    configureWebResources {
        resourcePathMapping { path -> "/$path" }
    }

    ComposeViewport {
        ImageLoadConfig.configImageLoad()

        val path = window.location.pathname

        if (path.startsWith("/site/")) {
            val documentId = path.removePrefix("/site/").takeWhile { it != '/' }
            if (documentId.isNotBlank()) {
                CreateSiteView(documentId)
            } else {
                CreateAppInMemory()
            }
        } else {
            CreateAppInMemory()
        }
    }
}

@Composable
fun CreateSiteView(documentId: String) {
    RepositoryInjector.initialize(SqlDelightDaoInjector.singleton())
    // Use the current origin for API calls (works for both app.writeopia.io and localhost)
    val baseUrl = window.location.origin
    WriteopiaConnectionInjector.setBaseUrl(baseUrl)
    // Don't call setupBearerTokenHandler() - webapp uses HttpOnly cookies for auth

    val connectionInjector = WriteopiaConnectionInjector.singleton()

    val uiConfigurationViewModel = UiConfigurationInjector.singleton()
        .provideUiConfigurationViewModel()

    val colorTheme = uiConfigurationViewModel.listenForColorTheme { "disconnected_user" }
    val accentColor = uiConfigurationViewModel.listenForAccentColor { "disconnected_user" }

    val colorThemeValue by colorTheme.collectAsState()
    val accentColorValue by accentColor.collectAsState()

    val siteViewModel: SiteViewModel = viewModel {
        val documentsApi = DocumentsApi(
            client = connectionInjector.httpClient(),
            baseUrl = connectionInjector.baseUrl()
        )
        SiteViewModel(documentsApi)
    }

    WriteopiaTheme(
        darkTheme = colorThemeValue.isDarkTheme(),
        accentColor = accentColorValue ?: AccentColor.DYNAMIC
    ) {
        SiteScreen(
            documentId = documentId,
            isDarkTheme = colorThemeValue.isDarkTheme(),
            siteViewModel = siteViewModel,
            drawersFactory = DefaultDrawersJs
        )
    }
}

@OptIn(ExperimentalBrowserHistoryApi::class)
@Composable
fun CreateAppInMemory() {
    val coroutineScope = rememberCoroutineScope()
    val selectionState = MutableStateFlow(false)
    val keyboardEventFlow = MutableStateFlow<KeyboardEvent?>(null)

    RepositoryInjector.initialize(SqlDelightDaoInjector.singleton())
    val baseUrl = window.location.origin
    WriteopiaConnectionInjector.setBaseUrl(baseUrl)
    WriteopiaConnectionInjector.setDisableWebsocket(true)
    // The webapp authenticates with HttpOnly cookies, so the handler never provides a
    // bearer token; it's registered to renew the session cookies when they expire.
    setupBearerTokenHandler()

    // Initialize GenAI (Gemini) for the webapp
    GenAiInjection.initialize(
        baseUrl = baseUrl
    )
    WritingAgentInjection.initialize(baseUrl = baseUrl)

    val uiConfigurationViewModel = UiConfigurationInjector.singleton()
        .provideUiConfigurationViewModel()

    val colorTheme =
        uiConfigurationViewModel.listenForColorTheme { "disconnected_user" }

    val accentColor =
        uiConfigurationViewModel.listenForAccentColor { "disconnected_user" }

    val accentColorValue by accentColor.collectAsState()

    val navigationController = rememberNavController()

    // Bind navigation to browser history for back/forward button support
    LaunchedEffect(navigationController) {
        navigationController.bindToBrowserNavigation()
    }

    CompositionLocalProvider(
        LocalPlatform provides PlatformType.WEB,
        LocalWrV4Input provides WrV4Input.POINTER,
    ) {
        WriteopiaTheme(
            darkTheme = colorTheme.value.isDarkTheme(),
            accentColor = accentColorValue ?: AccentColor.DYNAMIC
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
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
                    startScreen(navigationController, colorTheme, isWeb = true)

                    composable(route = Destinations.MAIN_APP.id) {
                        DesktopApp(
                            selectionState = selectionState,
                            keyboardEventFlow = keyboardEventFlow.filterNotNull(),
                            coroutineScope = coroutineScope,
                            colorThemeOption = colorTheme,
                            accentColorOption = accentColor,
                            selectColorTheme = uiConfigurationViewModel::changeColorTheme,
                            selectAccentColor = uiConfigurationViewModel::changeAccentColor,
                            toggleMaxScreen = {},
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
                                navigationController.navigate(Destinations.WORKSPACE_TYPE_CHOICE.id) {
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
                            },
                            notesMenuInjection = NotesMenuWebInjection.singleton(),
                            sideMenuInjector = SideMenuKmpInjector(
                                menuItemsRepository = NotesMenuWebInjection.singleton().provideMenuItemsRepository()
                            ),
                        )
                    }

                    composable(route = Destinations.ACCOUNT_DELETION_STARTED.id) {
                        AccountDeletionStartedScreen(
                            logout = {
                                navigationController.navigate(
                                    Destinations.AUTH_MENU_INNER_NAVIGATION.id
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
                        colorThemeOption = colorTheme,
                        isWeb = true,
                        useV4 = true,
                    ) {
                        navigationController.navigate(Destinations.MAIN_APP.id)
                    }
                }
            }
        }
    }
}

@Composable
fun ScreenLoading() {
    Box(modifier = Modifier.fillMaxSize()) {
        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
    }
}
