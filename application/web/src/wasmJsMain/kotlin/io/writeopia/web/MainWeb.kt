package io.writeopia.web

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeViewport
import androidx.navigation.compose.rememberNavController
import io.writeopia.auth.navigation.ReturnToStartOnSessionExpiry
import io.writeopia.common.utils.ALLOW_BACKEND
import io.writeopia.auth.core.di.setupBearerTokenHandler
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.global.shell.di.SideMenuKmpInjector
import io.writeopia.notemenu.di.NotesMenuWebInjection
import io.writeopia.notemenu.di.UiConfigurationInjector
import io.writeopia.notes.desktop.components.DesktopApp
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import io.writeopia.sdk.persistence.core.di.RepositoryInjector
import io.writeopia.sqldelight.di.SqlDelightDaoInjector
import io.writeopia.ui.image.ImageLoadConfig
import io.writeopia.ui.keyboard.KeyboardEvent
import kotlinx.coroutines.flow.MutableStateFlow

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport("composeApp") {
        ImageLoadConfig.configImageLoad()
        CreateAppInMemory()
    }
}

@Composable
fun CreateAppInMemory() {
    val coroutineScope = rememberCoroutineScope()
    val selectionState = MutableStateFlow(false)

//    WriteopiaDbInjector.initialize(null)
    RepositoryInjector.initialize(SqlDelightDaoInjector.singleton())
    WriteopiaConnectionInjector.setBaseUrl(
        "https://writeopia.io"
//                        "http://localhost:8080"
    )
    setupBearerTokenHandler()

    val uiConfigurationViewModel = UiConfigurationInjector.singleton()
        .provideUiConfigurationViewModel()

    val colorTheme =
        uiConfigurationViewModel.listenForColorTheme { "disconnected_user" }

    val accentColor =
        uiConfigurationViewModel.listenForAccentColor { "disconnected_user" }

    val navigationController = rememberNavController()

    if (ALLOW_BACKEND) ReturnToStartOnSessionExpiry(navigationController)

//    val databaseStateFlow = DatabaseFactory.createDatabaseAsState(
//        DriverFactory(),
//        url = "",
//        coroutineScope = coroutineScope
//    )

//    val databaseCreation = databaseStateFlow.collectAsState().value

//    when (databaseCreation) {
//        is DatabaseCreation.Complete -> {
//            val database = databaseCreation.writeopiaDb
//
//            DesktopApp(
//                writeopiaDb = database,
//                selectionState = selectionState,
//                colorThemeOption = colorTheme,
//                selectColorTheme = uiConfigurationViewModel::changeColorTheme,
//                coroutineScope = coroutineScope,
//                keyboardEventFlow = MutableStateFlow(KeyboardEvent.IDLE),
//                toggleMaxScreen = {},
//                navigateToRegister = {
//                    navigationController.navigate(
//                        Destinations.AUTH_MENU_INNER_NAVIGATION.id
//                    )
//                },
//                navigateToResetPassword = {
//                    navigationController.navigate(
//                        Destinations.AUTH_RESET_PASSWORD.id
//                    )
//                }
//            )
//        }
//
//        DatabaseCreation.Loading -> {
//            ScreenLoading()
//        }
//    }

    CompositionLocalProvider(LocalPlatform provides PlatformType.WEB) {
        DesktopApp(
            selectionState = selectionState,
            colorThemeOption = colorTheme,
            accentColorOption = accentColor,
            selectColorTheme = uiConfigurationViewModel::changeColorTheme,
            selectAccentColor = uiConfigurationViewModel::changeAccentColor,
            coroutineScope = coroutineScope,
            keyboardEventFlow = MutableStateFlow(KeyboardEvent.IDLE),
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
                    popUpTo(navigationController.graph.startDestinationId) { inclusive = true }
                }
            },
            navigateToSpaceChoice = {
                navigationController.navigate(Destinations.WORKSPACE_TYPE_CHOICE.id) {
                    popUpTo(navigationController.graph.startDestinationId) { inclusive = true }
                }
            },
            navigateToAccountDeletionStarted = {
                navigationController.navigate(Destinations.ACCOUNT_DELETION_STARTED.id) {
                    popUpTo(navigationController.graph.startDestinationId) { inclusive = true }
                }
            },
            notesMenuInjection = NotesMenuWebInjection.singleton(),
            sideMenuInjector = SideMenuKmpInjector(
                menuItemsRepository = NotesMenuWebInjection.singleton().provideMenuItemsRepository()
            ),
        )
    }
}

@Composable
fun ScreenLoading() {
    Box(modifier = Modifier.fillMaxSize()) {
        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
    }
}
