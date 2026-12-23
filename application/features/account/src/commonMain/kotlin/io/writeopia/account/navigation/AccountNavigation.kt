package io.writeopia.account.navigation

import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import io.writeopia.commonui.ScrollAwareTopBar
import io.writeopia.commonui.splitForTopBar
import io.writeopia.account.di.AccountMenuKmpInjector
import io.writeopia.account.ui.AccountMenuScreen
import io.writeopia.account.ui.ScrollingSettingsPage
import io.writeopia.account.ui.SettingsHeaderImagesRoute
import io.writeopia.account.ui.SettingsTagsRoute
import io.writeopia.account.ui.SettingsWorkspaceScreen
import io.writeopia.account.ui.SettingsAccountScreen
import io.writeopia.account.ui.SettingsAiScreen
import io.writeopia.account.ui.SettingsAppearanceScreen
import io.writeopia.account.ui.SettingsCloudAiScreen
import io.writeopia.account.ui.SettingsTeamsScreen
import io.writeopia.account.ui.SubscriptionScreen
import io.writeopia.account.ui.UserAddScreen
import io.writeopia.account.ui.UserEditScreen
import io.writeopia.account.ui.UserSearchScreen
import io.writeopia.account.ui.WorkspaceUsersScreen
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.model.AccentColor
import io.writeopia.model.ColorThemeOption
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.flow.StateFlow

fun NavController.navigateToSettingsTeams() {
    navigate(Destinations.SETTINGS_TEAMS.id)
}

fun NavController.navigateToSettingsAppearance() {
    navigate(Destinations.SETTINGS_APPEARANCE.id)
}

fun NavController.navigateToSettingsAccount() {
    navigate(Destinations.SETTINGS_ACCOUNT.id)
}

fun NavController.navigateToSettingsSubscription() {
    navigate(Destinations.SETTINGS_SUBSCRIPTION.id)
}

fun NavController.navigateToSettingsAi() {
    navigate(Destinations.SETTINGS_AI.id)
}

fun NavController.navigateToSettingsCloudAi() {
    navigate(Destinations.SETTINGS_CLOUD_AI.id)
}

fun NavController.navigateToSettingsWorkspace() {
    navigate(Destinations.SETTINGS_WORKSPACE.id)
}

fun NavController.navigateToSettingsHeaderImages() {
    navigate(Destinations.SETTINGS_HEADER_IMAGES.id)
}

fun NavController.navigateToSettingsTags() {
    navigate(Destinations.SETTINGS_TAGS.id)
}

fun NavController.navigateToWorkspaceUsers(workspaceId: String, workspaceName: String) {
    // Replace special characters that could break the URL
    val safeName = workspaceName.replace("/", "_").replace("?", "_").replace("#", "_")
    navigate("${Destinations.SETTINGS_WORKSPACE_USERS.id}/$workspaceId/$safeName")
}

fun NavController.navigateToUserSearch(workspaceId: String, workspaceName: String) {
    val safeName = workspaceName.replace("/", "_").replace("?", "_").replace("#", "_")
    navigate("${Destinations.SETTINGS_USER_SEARCH.id}/$workspaceId/$safeName")
}

fun NavController.navigateToUserAdd(
    workspaceId: String,
    workspaceName: String,
    userId: String,
    userName: String,
    username: String
) {
    val safeName = workspaceName.replace("/", "_").replace("?", "_").replace("#", "_")
    val safeUserName = userName.replace("/", "_").replace("?", "_").replace("#", "_")
    val safeUsername = username.replace("/", "_").replace("?", "_").replace("#", "_")
    navigate("${Destinations.SETTINGS_USER_ADD.id}/$workspaceId/$safeName/$userId/$safeUserName/$safeUsername")
}

fun NavController.navigateToUserEdit(
    workspaceId: String,
    workspaceName: String,
    userId: String,
    userName: String,
    userEmail: String,
    currentRole: String
) {
    val safeName = workspaceName.replace("/", "_").replace("?", "_").replace("#", "_")
    val safeUserName = userName.replace("/", "_").replace("?", "_").replace("#", "_")
    val safeEmail = userEmail.replace("/", "_").replace("?", "_").replace("#", "_")
    navigate("${Destinations.SETTINGS_USER_EDIT.id}/$workspaceId/$safeName/$userId/$safeUserName/$safeEmail/$currentRole")
}

@OptIn(ExperimentalMaterial3Api::class)
fun NavGraphBuilder.accountMenuNavigation(
    navigateToAuthMenu: () -> Unit,
    navigateToChooseWorkspace: () -> Unit,
    navigateToSpaceChoice: () -> Unit,
    resetPassword: () -> Unit,
    navigateToAccountDeletionStarted: () -> Unit,
    navigationClick: () -> Unit,
    showSettingsBackArrow: Boolean = true,
    navigateToSettingsTeams: () -> Unit,
    navigateToSettingsAppearance: () -> Unit,
    navigateToSettingsAccount: () -> Unit,
    navigateToSettingsSubscription: () -> Unit,
    navigateToSettingsAi: () -> Unit,
    navigateToDocument: (id: String, title: String) -> Unit = { _, _ -> },
    navigateToSettingsCloudAi: () -> Unit,
    navigateToSettingsWorkspace: () -> Unit,
    navigateToSettingsHeaderImages: () -> Unit,
    navigateToSettingsTags: () -> Unit,
    navigateToWorkspaceUsers: (String, String) -> Unit,
    navigateToUserSearch: (String, String) -> Unit,
    navigateToUserAdd: (String, String, String, String, String) -> Unit,
    navigateToUserEdit: (String, String, String, String, String, String) -> Unit,
    navigateBackToWorkspaceUsers: () -> Unit,
    selectedColorTheme: StateFlow<ColorThemeOption?>,
    selectedAccentColor: StateFlow<AccentColor?>,
    selectColorTheme: (ColorThemeOption) -> Unit,
    selectAccentColor: (AccentColor) -> Unit,
    isToolbarVisible: Boolean = true,
    nestedScrollConnection: NestedScrollConnection? = null,
) {
    composable(
        Destinations.ACCOUNT.id,
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { intSize -> -intSize }
            )
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { intSize -> -intSize }
            )
        }
    ) {
        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.settings(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            if (showSettingsBackArrow) {
                                Row(
                                    modifier = Modifier.fillMaxHeight(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = navigationClick)
                                            .padding(10.dp),
                                        imageVector = WrIcons.backArrowMobile,
                                        contentDescription = "",
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            val accountMenuViewModel = AccountMenuKmpInjector.singleton().provideAccountMenuViewModel()

            AccountMenuScreen(
                onVersionEasterEgg = {
                    accountMenuViewModel.createVersionEasterEgg(navigateToDocument)
                },
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                navigateToAppearance = navigateToSettingsAppearance,
                navigateToTeams = navigateToSettingsTeams,
                navigateToAccount = navigateToSettingsAccount,
                navigateToAi = navigateToSettingsAi,
                navigateToWorkspace = navigateToSettingsWorkspace,
            )
        }
    }

    // Teams Section
    composable(
        Destinations.SETTINGS_TEAMS.id,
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
    ) {
        val accountMenuViewModel = AccountMenuKmpInjector.singleton().provideAccountMenuViewModel()

        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.teams(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            SettingsTeamsScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                workspacesState = accountMenuViewModel.availableWorkspaces,
                onWorkspaceClick = { workspaceId, workspaceName ->
                    navigateToWorkspaceUsers(workspaceId, workspaceName)
                }
            )
        }
    }

    // Workspace Users Section
    composable(
        route = "${Destinations.SETTINGS_WORKSPACE_USERS.id}/{workspaceId}/{workspaceName}",
        arguments = listOf(
            navArgument("workspaceId") { type = NavType.StringType },
            navArgument("workspaceName") { type = NavType.StringType }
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
        val workspaceId = backStackEntry.savedStateHandle.get<String?>("workspaceId") ?: ""
        val workspaceName = backStackEntry.savedStateHandle.get<String?>("workspaceName") ?: ""

        val viewModel = AccountMenuKmpInjector.singleton()
            .provideWorkspaceUsersViewModel(workspaceId, workspaceName)

        LaunchedEffect(workspaceId) {
            viewModel.loadUsers()
        }

        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.teams(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            WorkspaceUsersScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                workspaceName = viewModel.getWorkspaceName(),
                usersState = viewModel.users,
                isLoadingMore = viewModel.isLoadingMore,
                hasMorePages = viewModel.hasMorePages,
                onLoadMore = viewModel::loadMoreUsers,
                onRetry = viewModel::retry,
                onNavigateToUserSearch = {
                    navigateToUserSearch(workspaceId, workspaceName)
                },
                onUserClick = { user ->
                    navigateToUserEdit(workspaceId, workspaceName, user.id, user.name, user.email, user.role)
                }
            )
        }
    }

    // User Search Screen
    composable(
        route = "${Destinations.SETTINGS_USER_SEARCH.id}/{workspaceId}/{workspaceName}",
        arguments = listOf(
            navArgument("workspaceId") { type = NavType.StringType },
            navArgument("workspaceName") { type = NavType.StringType }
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
        val workspaceId = backStackEntry.savedStateHandle.get<String?>("workspaceId") ?: ""
        val workspaceName = backStackEntry.savedStateHandle.get<String?>("workspaceName") ?: ""

        val viewModel = AccountMenuKmpInjector.singleton()
            .provideUserSearchViewModel(workspaceId, workspaceName)

        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                "Search Users",
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            UserSearchScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                workspaceName = viewModel.getWorkspaceName(),
                searchQuery = viewModel.searchQuery,
                searchResults = viewModel.searchResults,
                isLoadingMore = viewModel.isLoadingMore,
                hasMorePages = viewModel.hasMorePages,
                onSearchQueryChange = viewModel::updateSearchQuery,
                onLoadMore = viewModel::loadMoreResults,
                onUserClick = { user ->
                    navigateToUserAdd(workspaceId, workspaceName, user.id, user.name, user.username)
                }
            )
        }
    }

    // User Add Screen
    composable(
        route = "${Destinations.SETTINGS_USER_ADD.id}/{workspaceId}/{workspaceName}/{userId}/{userName}/{username}",
        arguments = listOf(
            navArgument("workspaceId") { type = NavType.StringType },
            navArgument("workspaceName") { type = NavType.StringType },
            navArgument("userId") { type = NavType.StringType },
            navArgument("userName") { type = NavType.StringType },
            navArgument("username") { type = NavType.StringType }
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
        val workspaceId = backStackEntry.savedStateHandle.get<String?>("workspaceId") ?: ""
        val workspaceName = backStackEntry.savedStateHandle.get<String?>("workspaceName") ?: ""
        val userId = backStackEntry.savedStateHandle.get<String?>("userId") ?: ""
        val userName = backStackEntry.savedStateHandle.get<String?>("userName") ?: ""
        val username = backStackEntry.savedStateHandle.get<String?>("username") ?: ""

        val viewModel = AccountMenuKmpInjector.singleton()
            .provideUserAddViewModel(workspaceId, workspaceName, userId, userName, username)

        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                "Add User",
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            UserAddScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                workspaceName = viewModel.getWorkspaceName(),
                userName = viewModel.getUserName(),
                username = viewModel.getUsername(),
                selectedRole = viewModel.selectedRole,
                addUserState = viewModel.addUserState,
                onRoleSelect = viewModel::selectRole,
                onAddUser = {
                    viewModel.addUser(onSuccess = navigateBackToWorkspaceUsers)
                },
                onCancel = navigationClick
            )
        }
    }

    // User Edit Screen
    composable(
        route = "${Destinations.SETTINGS_USER_EDIT.id}/{workspaceId}/{workspaceName}/{userId}/{userName}/{userEmail}/{currentRole}",
        arguments = listOf(
            navArgument("workspaceId") { type = NavType.StringType },
            navArgument("workspaceName") { type = NavType.StringType },
            navArgument("userId") { type = NavType.StringType },
            navArgument("userName") { type = NavType.StringType },
            navArgument("userEmail") { type = NavType.StringType },
            navArgument("currentRole") { type = NavType.StringType }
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
        val workspaceId = backStackEntry.savedStateHandle.get<String?>("workspaceId") ?: ""
        val workspaceName = backStackEntry.savedStateHandle.get<String?>("workspaceName") ?: ""
        val userId = backStackEntry.savedStateHandle.get<String?>("userId") ?: ""
        val userName = backStackEntry.savedStateHandle.get<String?>("userName") ?: ""
        val userEmail = backStackEntry.savedStateHandle.get<String?>("userEmail") ?: ""
        val currentRole = backStackEntry.savedStateHandle.get<String?>("currentRole") ?: ""

        val viewModel = AccountMenuKmpInjector.singleton()
            .provideUserEditViewModel(workspaceId, workspaceName, userId, userName, userEmail, currentRole)

        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.editUserRole(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            UserEditScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                workspaceName = viewModel.getWorkspaceName(),
                userName = viewModel.getUserName(),
                userEmail = viewModel.getUserEmail(),
                currentRole = viewModel.getCurrentRole(),
                selectedRole = viewModel.selectedRole,
                updateUserState = viewModel.updateUserState,
                onRoleSelect = viewModel::selectRole,
                onSave = {
                    viewModel.updateUserRole(onSuccess = navigateBackToWorkspaceUsers)
                },
                onCancel = navigationClick
            )
        }
    }

    // Appearance Section
    composable(
        Destinations.SETTINGS_APPEARANCE.id,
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
    ) {
        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.appearance(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            SettingsAppearanceScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                selectedColorTheme = selectedColorTheme,
                selectedAccentColor = selectedAccentColor,
                selectColorTheme = selectColorTheme,
                selectAccentColor = selectAccentColor
            )
        }
    }

    // Account Section
    composable(
        Destinations.SETTINGS_ACCOUNT.id,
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
    ) {
        val accountMenuViewModel = AccountMenuKmpInjector.singleton().provideAccountMenuViewModel()

        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.account(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            SettingsAccountScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                isLoggedInState = accountMenuViewModel.isLoggedIn,
                workspacesState = accountMenuViewModel.availableWorkspaces,
                exportWorkspaceState = accountMenuViewModel.exportWorkspaceState,
                deleteAccountInProgress = accountMenuViewModel.deleteAccountInProgress,
                deleteAccountFailed = accountMenuViewModel.deleteAccountFailed,
                userEmail = accountMenuViewModel.userEmail,
                currentWorkspace = accountMenuViewModel.currentWorkspace,
                deleteWorkspaceInProgress = accountMenuViewModel.deleteWorkspaceInProgress,
                deleteWorkspaceError = accountMenuViewModel.deleteWorkspaceError,
                goToRegister = navigateToAuthMenu,
                switchSpace = navigateToSpaceChoice,
                changeWorkspace = {
                    accountMenuViewModel.changeWorkspace {
                        navigateToChooseWorkspace()
                    }
                },
                navigateToSubscription = navigateToSettingsSubscription,
                exportWorkspace = { workspaceId ->
                    accountMenuViewModel.exportWorkspace(workspaceId)
                },
                resetExportState = accountMenuViewModel::resetExportState,
                resetPassword = resetPassword,
                logout = {
                    // Resets the nav graph back to START_APP so the login-state
                    // check re-runs and can land on the space-choice screen.
                    accountMenuViewModel.logout {
                        navigateToChooseWorkspace()
                    }
                },
                deleteAccount = {
                    accountMenuViewModel.deleteAccount(navigateToAccountDeletionStarted)
                },
                deleteWorkspace = { workspaceId ->
                    accountMenuViewModel.deleteWorkspace(workspaceId) {
                        navigateToChooseWorkspace()
                    }
                }
            )
        }
    }

    composable(
        Destinations.SETTINGS_SUBSCRIPTION.id,
        enterTransition = { slideInHorizontally(initialOffsetX = { intSize -> intSize }) },
        exitTransition = { slideOutHorizontally(targetOffsetX = { intSize -> intSize }) }
    ) {
        SettingsScaffold(
            title = WrStrings.subscriptionTitle(),
            isToolbarVisible = isToolbarVisible,
            navigationClick = navigationClick
        ) { paddingValues ->
            val (outerPadding, contentTopPadding, contentBottomPadding) = paddingValues.splitForTopBar()

            ScrollingSettingsPage(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(outerPadding),
                nestedScrollConnection = nestedScrollConnection,
                contentTopPadding = contentTopPadding,
                contentBottomPadding = contentBottomPadding,
            ) {
                SubscriptionScreen()
            }
        }
    }

    // AI Section
    composable(
        Destinations.SETTINGS_AI.id,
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
    ) {
        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.ai(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            val aiSettingsViewModel = AccountMenuKmpInjector.singleton().provideAiSettingsViewModel()

            SettingsAiScreen(
                aiProviderState = aiSettingsViewModel.aiProvider,
                aiProviderChoices = aiSettingsViewModel.aiProviderChoices,
                isOnlineState = aiSettingsViewModel.isOnline,
                selectAiProvider = aiSettingsViewModel::selectAiProvider,
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                navigateToCloudAi = navigateToSettingsCloudAi
            )
        }
    }

    // Cloud AI Section
    composable(
        Destinations.SETTINGS_CLOUD_AI.id,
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
    ) {
        val cloudAiViewModel = AccountMenuKmpInjector.singleton().provideCloudAiUsageViewModel()

        Scaffold(
            topBar = {
                ScrollAwareTopBar(visible = isToolbarVisible) {
                    TopAppBar(
                        title = {
                            Text(
                                WrStrings.cloudAi(),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        },
                        navigationIcon = {
                            Row(
                                modifier = Modifier.fillMaxHeight(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable(onClick = navigationClick)
                                        .padding(10.dp),
                                    imageVector = WrIcons.backArrowMobile,
                                    contentDescription = "",
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    )
                }
            }
        ) { paddingValues ->
            SettingsCloudAiScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                usageState = cloudAiViewModel.usageState
            )
        }
    }

    // Workspace Section: what the workspace keeps, each on a page of its own
    composable(
        Destinations.SETTINGS_WORKSPACE.id,
        enterTransition = { slideInHorizontally(initialOffsetX = { intSize -> intSize }) },
        exitTransition = { slideOutHorizontally(targetOffsetX = { intSize -> intSize }) }
    ) {
        SettingsScaffold(
            title = WrStrings.workspaceName(),
            isToolbarVisible = isToolbarVisible,
            navigationClick = navigationClick
        ) { paddingValues ->
            SettingsWorkspaceScreen(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(paddingValues),
                navigateToHeaderImages = navigateToSettingsHeaderImages,
                navigateToTags = navigateToSettingsTags,
            )
        }
    }

    composable(
        Destinations.SETTINGS_HEADER_IMAGES.id,
        enterTransition = { slideInHorizontally(initialOffsetX = { intSize -> intSize }) },
        exitTransition = { slideOutHorizontally(targetOffsetX = { intSize -> intSize }) }
    ) {
        SettingsScaffold(
            title = WrStrings.settingsHeaderImages(),
            isToolbarVisible = isToolbarVisible,
            navigationClick = navigationClick
        ) { paddingValues ->
            val (outerPadding, contentTopPadding, contentBottomPadding) = paddingValues.splitForTopBar()

            ScrollingSettingsPage(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(outerPadding),
                nestedScrollConnection = nestedScrollConnection,
                contentTopPadding = contentTopPadding,
                contentBottomPadding = contentBottomPadding,
            ) {
                SettingsHeaderImagesRoute()
            }
        }
    }

    composable(
        Destinations.SETTINGS_TAGS.id,
        enterTransition = { slideInHorizontally(initialOffsetX = { intSize -> intSize }) },
        exitTransition = { slideOutHorizontally(targetOffsetX = { intSize -> intSize }) }
    ) {
        SettingsScaffold(
            title = WrStrings.settingsTags(),
            isToolbarVisible = isToolbarVisible,
            navigationClick = navigationClick
        ) { paddingValues ->
            val (outerPadding, contentTopPadding, contentBottomPadding) = paddingValues.splitForTopBar()

            ScrollingSettingsPage(
                modifier = Modifier.background(MaterialTheme.colorScheme.background)
                    .padding(outerPadding),
                nestedScrollConnection = nestedScrollConnection,
                contentTopPadding = contentTopPadding,
                contentBottomPadding = contentBottomPadding,
            ) {
                SettingsTagsRoute()
            }
        }
    }
}

/** A settings page of the phones: the toolbar with its title and the back arrow, over [content]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScaffold(
    title: String,
    isToolbarVisible: Boolean,
    navigationClick: () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            ScrollAwareTopBar(visible = isToolbarVisible) {
                TopAppBar(
                    title = { Text(title, color = MaterialTheme.colorScheme.onPrimary) },
                    navigationIcon = {
                        Row(
                            modifier = Modifier.fillMaxHeight(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = navigationClick)
                                    .padding(10.dp),
                                imageVector = WrIcons.backArrowMobile,
                                contentDescription = "",
                                tint = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                )
            }
        },
        content = content
    )
}
