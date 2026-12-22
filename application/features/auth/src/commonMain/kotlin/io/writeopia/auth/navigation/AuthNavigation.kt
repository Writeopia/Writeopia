@file:OptIn(ExperimentalTime::class)

package io.writeopia.auth.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.composable
import androidx.navigation.navigation
import io.writeopia.auth.core.manager.LoginStatus
import io.writeopia.auth.di.AuthInjection
import io.writeopia.auth.email.EmailConfirmationScreen
import io.writeopia.auth.email.EmailConfirmationViewModel
import io.writeopia.auth.email.RegisterEmailScreen
import io.writeopia.auth.forgotpassword.ForgotPasswordCodeScreen
import io.writeopia.auth.forgotpassword.ForgotPasswordEmailScreen
import io.writeopia.auth.forgotpassword.ForgotPasswordNewPasswordScreen
import io.writeopia.auth.menu.AuthMenuScreen
import io.writeopia.auth.menu.AuthMenuViewModel
import io.writeopia.auth.menu.ExternalSignUpDialog
import io.writeopia.auth.register.LEGAL_TERMS
import io.writeopia.auth.register.LegalDocumentDialog
import io.writeopia.auth.paywall.PaywallScreen
import io.writeopia.auth.register.RegisterPasswordScreen
import io.writeopia.auth.register.RegisterScreen
import io.writeopia.auth.spacechoice.LocalAiSetupScreen
import io.writeopia.auth.spacechoice.LocalFolderSetupScreen
import io.writeopia.auth.spacechoice.SpaceChoiceScreen
import io.writeopia.auth.workspace.ChooseWorkspace
import io.writeopia.auth.workspace.WorkspaceSyncScreen
import io.writeopia.auth.workspace.WorkspaceSyncState
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.localaiconfig.di.LocalAiConfigKmpInjector
import io.writeopia.model.ColorThemeOption
import io.writeopia.model.isDarkTheme
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.workspaceassistant.WorkspaceAssistantExit
import io.writeopia.workspaceassistant.WorkspaceAssistantInjector
import io.writeopia.workspaceassistant.WorkspaceAssistantScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.ExperimentalTime

fun NavGraphBuilder.startScreen(
    navigationController: NavController,
    colorTheme: StateFlow<ColorThemeOption?>,
    authInjection: AuthInjection = AuthInjection.singleton(),
    isWeb: Boolean = false
) {
    composable(route = Destinations.START_APP.id) {
        val authMenuViewModel: AuthMenuViewModel =
            authInjection.provideAuthMenuViewModel()

        IntroScreen(colorTheme.value)

        LaunchedEffect(isWeb) {
            authMenuViewModel.isLoggedIn().collect { loggedIn ->
                delay(300)

                // On web, treat OFFLINE_CHOSEN as needing to login since web is backend-only
                val effectiveStatus = if (isWeb && loggedIn == LoginStatus.OFFLINE_CHOSEN) {
                    LoginStatus.OFFLINE_NOT_CHOSEN
                } else {
                    loggedIn
                }

                val destination = when (effectiveStatus) {
                    LoginStatus.OFFLINE_NOT_CHOSEN -> if (isWeb) {
                        Destinations.AUTH_MENU_INNER_NAVIGATION.id
                    } else {
                        Destinations.WORKSPACE_TYPE_CHOICE.id
                    }

                    LoginStatus.CHOOSE_WORKSPACE -> Destinations.CHOOSE_WORKSPACE.id
                    LoginStatus.SUBSCRIPTION_REQUIRED -> Destinations.PAYWALL.id
                    LoginStatus.EMAIL_NOT_CONFIRMED -> Destinations.EMAIL_CONFIRM.id
                    LoginStatus.ONLINE, LoginStatus.OFFLINE_CHOSEN -> Destinations.MAIN_APP.id
                }
                navigationController.navigateAndResetStack(destination)
            }
        }
    }
}

@Composable
fun IntroScreen(colorThemeOption: ColorThemeOption?) {
    WriteopiaTheme(darkTheme = colorThemeOption.isDarkTheme()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    WriteopiaTheme.colorScheme.globalBackground
                )
        ) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

fun NavGraphBuilder.authNavigation(
    navController: NavController,
    colorThemeOption: StateFlow<ColorThemeOption?>,
    authInjection: AuthInjection = AuthInjection.singleton(),
    isWeb: Boolean = false,
    toAppNavigation: () -> Unit,
) {
    composable(Destinations.AUTH_RESET_PASSWORD.id) {
        val viewModel = authInjection.provideResetPasswordViewModel()
        val colorTheme by colorThemeOption.collectAsState()

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            RegisterPasswordScreen(
                modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
                passwordState = viewModel.password,
                repeatPasswordState = viewModel.repeatPassword,
                resetPasswordState = viewModel.resetPassword,
                passwordChanged = viewModel::passwordChanged,
                repeatPasswordChanged = viewModel::repeatPasswordChanged,
                onPasswordResetRequest = viewModel::onResetPassword,
                onPasswordResetSuccess = {
                    toAppNavigation()
                },
                navigateBack = {
                    navController.navigateUp()
                }
            )
        }
    }

    // Email confirmation screen - placed outside nested navigation for direct access from StartUp
    composable(Destinations.EMAIL_CONFIRM.id) {
        val emailConfirmViewModel = authInjection.provideEmailConfirmationViewModel()
        val colorTheme by colorThemeOption.collectAsState()

        LaunchedEffect(Unit) {
            emailConfirmViewModel.loadPendingEmail()
        }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            EmailConfirmationScreen(
                emailState = emailConfirmViewModel.email,
                codeState = emailConfirmViewModel.code,
                confirmState = emailConfirmViewModel.confirmState,
                resendState = emailConfirmViewModel.resendState,
                resendCooldownSeconds = emailConfirmViewModel.resendCooldownSeconds,
                codeChanged = emailConfirmViewModel::codeChanged,
                onConfirm = {
                    emailConfirmViewModel.onConfirm {
                        navController.navigateToPaywall()
                    }
                },
                onResend = emailConfirmViewModel::onResend,
                navigateBack = {
                    navController.navigateAndResetStack(Destinations.AUTH_MENU_INNER_NAVIGATION.id)
                }
            )
        }
    }

    // Space choice screen - placed outside nested navigation for direct access from StartUp
    composable(Destinations.WORKSPACE_TYPE_CHOICE.id) {
        val authMenuViewModel: AuthMenuViewModel = authInjection.provideAuthMenuViewModel()
        val colorTheme by colorThemeOption.collectAsState()
        val platform = LocalPlatform.current
        // Guards against a fast double-tap firing useOffline()/navigate() twice before this
        // composable leaves composition, which would push a duplicate back stack entry.
        var offlineSelectionInProgress by remember { mutableStateOf(false) }

        // Being here means no space is chosen: a private space chosen before ("Switch space", back
        // from its setup) must not open at the next launch.
        LaunchedEffect(Unit) {
            authMenuViewModel.forgetPrivateSpaceChoice()
        }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            SpaceChoiceScreen(
                onOfflineSelected = {
                    if (!offlineSelectionInProgress) {
                        offlineSelectionInProgress = true

                        // On desktop, offer local AI setup right away instead of leaving it
                        // buried in Settings - mobile/web keep going straight to the app.
                        if (platform == PlatformType.DESKTOP) {
                            // The private space is chosen from here on: the setup replaces the
                            // space choice, so there is no way back to it.
                            authMenuViewModel.useOffline {
                                navController.navigateAndResetStack(Destinations.LOCAL_AI_SETUP.id)
                            }
                        } else {
                            authMenuViewModel.useOffline(toAppNavigation)
                        }
                    }
                },
                onOnlineSelected = {
                    authMenuViewModel.afterForgettingSpaceChoice {
                        navController.navigate(Destinations.AUTH_MENU_INNER_NAVIGATION.id) { launchSingleTop = true }
                    }
                }
            )
        }
    }

    // Right after signing in or signing up: a user who is not premium is asked to subscribe. Signing
    // out leads back to the space choice, where the free offline space is.
    composable(Destinations.PAYWALL.id) {
        val paywallViewModel = authInjection.providePaywallViewModel()
        val colorTheme by colorThemeOption.collectAsState()
        var leaving by remember { mutableStateOf(false) }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            PaywallScreen(
                stateFlow = paywallViewModel.state,
                isWeb = isWeb,
                onPremium = navController::navigateToWorkspaceChoice,
                onCheckAgain = paywallViewModel::checkAgain,
                onStoreAvailable = paywallViewModel::attachStore,
                onSubscribe = paywallViewModel::subscribe,
                onSubscribeWithStripe = paywallViewModel::subscribeWithStripe,
                onSignOut = {
                    if (!leaving) {
                        leaving = true
                        paywallViewModel.signOut(onFailed = { leaving = false }) {
                            // Back to choosing a space, like signing out from the settings. The
                            // web has no offline space: its only choice is the login.
                            val destination = if (isWeb) {
                                Destinations.AUTH_MENU_INNER_NAVIGATION.id
                            } else {
                                Destinations.WORKSPACE_TYPE_CHOICE.id
                            }
                            navController.navigateAndResetStack(destination)
                        }
                    }
                }
            )
        }
    }

    // Local AI first-run setup - desktop only, shown right after choosing the offline space.
    composable(Destinations.LOCAL_AI_SETUP.id) {
        val colorTheme by colorThemeOption.collectAsState()
        val localAiConfigInjector = remember {
            LocalAiConfigKmpInjector(userId = WriteopiaUser.DISCONNECTED)
        }
        val localAiConfigController = localAiConfigInjector.provideLocalAiConfigController()

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            LocalAiSetupScreen(
                controller = localAiConfigController,
                onContinueClick = {
                    // Once: Skip and the wizard's download callback can both get here.
                    navController.navigate(Destinations.LOCAL_FOLDER_SETUP.id) { launchSingleTop = true }
                },
                // Back to choosing a space, which forgets the private space chosen: the space
                // choice was taken off the stack when the setup opened.
                onBack = {
                    navController.navigateAndResetStack(Destinations.WORKSPACE_TYPE_CHOICE.id)
                }
            )
        }
    }

    // Local folder first-run setup - desktop only, shown right after the local AI setup.
    composable(Destinations.LOCAL_FOLDER_SETUP.id) {
        val colorTheme by colorThemeOption.collectAsState()
        val localFolderSetupViewModel = authInjection.provideLocalFolderSetupViewModel()

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            LocalFolderSetupScreen(
                workplacePathState = localFolderSetupViewModel.workspaceLocalPath,
                savedPathState = localFolderSetupViewModel.savedLocalPath,
                selectWorkplacePath = localFolderSetupViewModel::changeWorkspaceLocalPath,
                onContinueClick = toAppNavigation,
                onBack = navController::navigateUp
            )
        }
    }

    navigation(
        startDestination = Destinations.AUTH_MENU.id,
        route = Destinations.AUTH_MENU_INNER_NAVIGATION.id
    ) {
        composable(Destinations.AUTH_MENU.id) {
            val authMenuViewModel: AuthMenuViewModel = authInjection.provideAuthMenuViewModel()
            val colorTheme by colorThemeOption.collectAsState()
            val emailConfirmationRequired by authMenuViewModel.emailConfirmationRequired.collectAsState()

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                AuthMenuScreen(
                    emailState = authMenuViewModel.email,
                    passwordState = authMenuViewModel.password,
                    loginState = authMenuViewModel.loginState,
                    accountDeletionPending = authMenuViewModel.accountDeletionPending,
                    emailChanged = authMenuViewModel::emailChanged,
                    passwordChanged = authMenuViewModel::passwordChanged,
                    onLoginRequest = authMenuViewModel::onLoginRequest,
                    onGoogleLoginRequest = authMenuViewModel::onGoogleLoginRequest,
                    onAppleLoginRequest = authMenuViewModel::onAppleLoginRequest,
                    onExternalSignInFailed = authMenuViewModel::onExternalSignInFailed,
                    navigateToRegister = navController::navigateAuthRegister,
                    navigateToForgotPassword = navController::navigateToForgotPasswordEmail,
                    onOpenTerms = { authMenuViewModel.openLegalDocument(LEGAL_TERMS) },
                    navigateUp = navController::navigateUp,
                    navigateNext = {
                        if (emailConfirmationRequired) {
                            navController.navigateToEmailConfirm()
                        } else {
                            navController.navigateToPaywall()
                        }
                    },
                    navigateToAccountDeletionPending = navController::navigateToAccountDeletionPending
                )

                // The first sign-in with Google or Apple: the username and the Terms.
                val externalSignUp by authMenuViewModel.externalSignUp.collectAsState()
                externalSignUp?.let { signUp ->
                    ExternalSignUpDialog(
                        state = signUp,
                        onUsernameChanged = authMenuViewModel::signUpUsernameChanged,
                        onTermsAcceptedChanged = authMenuViewModel::signUpTermsAcceptedChanged,
                        onOpenLegalDocument = authMenuViewModel::openLegalDocument,
                        onConfirm = authMenuViewModel::confirmExternalSignUp,
                        onDismiss = authMenuViewModel::dismissExternalSignUp,
                    )
                }

                val legalDocument by authMenuViewModel.legalDocument.collectAsState()
                LegalDocumentDialog(
                    state = legalDocument,
                    onRetry = authMenuViewModel::openLegalDocument,
                    onDismiss = authMenuViewModel::closeLegalDocument,
                )
            }
        }

        composable(Destinations.CHOOSE_WORKSPACE.id) { backStackEntry ->
            val workspacesViewModel = authInjection.provideChooseWorkspaceViewModel()
            val platform = LocalPlatform.current
            // The person skipped the workspace assistant: the name dialog opens on return.
            val openCreateDialog by backStackEntry.savedStateHandle
                .getStateFlow(OPEN_CREATE_WORKSPACE_KEY, false)
                .collectAsState()

            val canGoBack =
                navController.previousBackStackEntry?.destination?.route == Destinations.MAIN_APP.id

            val colorTheme by colorThemeOption.collectAsState()

            LaunchedEffect(Unit) {
                workspacesViewModel.loadWorkspaces()
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                ChooseWorkspace(
                    workspacesState = workspacesViewModel.workspacesState,
                    createWorkspaceState = workspacesViewModel.createWorkspaceState,
                    userEmailState = workspacesViewModel.userEmail,
                    lastUsedWorkspaceIdState = workspacesViewModel.lastUsedWorkspaceId,
                    signOutState = workspacesViewModel.signOutState,
                    onWorkspaceSelected = { workspace ->
                        workspacesViewModel.chooseWorkspace(
                            workspace.copy(selected = true),
                            sideEffect = {
                                // The web keeps nothing on the device: there is no sync to
                                // wait for before the documents.
                                if (isWeb) toAppNavigation() else navController.navigateToWorkspaceSync()
                            }
                        )
                    },
                    onCreateWorkspace = { name -> workspacesViewModel.createWorkspace(name) },
                    onResetCreateWorkspaceState = workspacesViewModel::resetCreateWorkspaceState,
                    retry = workspacesViewModel::loadWorkspaces,
                    onBackClick = { navController.navigateUp() },
                    onSignOut = {
                        workspacesViewModel.signOut {
                            // Like the paywall's sign out: back to choosing a space; the web,
                            // which has no offline space, to the login.
                            val destination = if (isWeb) {
                                Destinations.AUTH_MENU_INNER_NAVIGATION.id
                            } else {
                                Destinations.WORKSPACE_TYPE_CHOICE.id
                            }
                            navController.navigateAndResetStack(destination)
                        }
                    },
                    canGoBack = canGoBack,
                    // Desktop and mobile ask the workspace assistant first; the web, which keeps
                    // nothing on the device, the name dialog as before.
                    onNewWorkspace = if (platform != PlatformType.WEB) {
                        { navController.navigate(Destinations.WORKSPACE_ASSISTANT.id) { launchSingleTop = true } }
                    } else {
                        null
                    },
                    openCreateDialog = openCreateDialog,
                    onCreateDialogOpened = { backStackEntry.savedStateHandle[OPEN_CREATE_WORKSPACE_KEY] = false },
                )
            }
        }

        // "New workspace" on desktop and mobile: the AI interviews the person about the
        // workspace, then it is created as it proposed (or they skip to the name dialog).
        composable(Destinations.WORKSPACE_ASSISTANT.id) { assistantEntry ->
            val assistantViewModel = WorkspaceAssistantInjector.provideViewModel()
            val colorTheme by colorThemeOption.collectAsState()
            // Left once: the exit and a back press may come together. And only while the assistant
            // is still on top, so a late exit never pops the screen under it.
            var left by remember { mutableStateOf(false) }

            fun isOnTop() = navController.currentBackStackEntry?.id == assistantEntry.id

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                WorkspaceAssistantScreen(
                    viewModel = assistantViewModel,
                    onClose = {
                        if (!left && isOnTop()) {
                            left = true
                            navController.popBackStack()
                        }
                    },
                    onExit = { exit ->
                        if (!left && isOnTop()) {
                            left = true
                            if (exit == WorkspaceAssistantExit.SKIPPED) {
                                navController.previousBackStackEntry
                                    ?.savedStateHandle
                                    ?.set(OPEN_CREATE_WORKSPACE_KEY, true)
                            }
                            // Back on the list, which loads the workspaces again.
                            navController.popBackStack()
                        }
                    }
                )
            }
        }

        composable(Destinations.WORKSPACE_SYNC.id) {
            val syncViewModel = authInjection.provideWorkspaceSyncViewModel()
            val state by syncViewModel.state.collectAsState()
            // Left once: the sync may end right as the person asks to go on.
            var left by remember { mutableStateOf(false) }
            val leave = {
                if (!left) {
                    left = true
                    // This screen takes no place in the stack: back from the documents goes
                    // where it went before, and the sync goes on in the background.
                    navController.popBackStack()
                    toAppNavigation()
                }
            }

            LaunchedEffect(Unit) {
                syncViewModel.startSync()
            }

            LaunchedEffect(state) {
                if (state == WorkspaceSyncState.DONE) leave()
            }

            val workspaceName by syncViewModel.workspaceName.collectAsState()
            val colorTheme by colorThemeOption.collectAsState()

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                WorkspaceSyncScreen(state = state, workspaceName = workspaceName, onContinue = leave)
            }
        }

        // Sign-up verifies the email first (email, then code) and only then asks for the
        // account details. One view model, scoped to this graph, carries the email and code.
        composable(Destinations.AUTH_REGISTER_EMAIL.id) { backStackEntry ->
            val emailViewModel = registrationEmailViewModel(navController, backStackEntry, authInjection)
            val colorTheme by colorThemeOption.collectAsState()

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                RegisterEmailScreen(
                    emailState = emailViewModel.email,
                    sendCodeState = emailViewModel.sendCodeState,
                    canSendCodeState = emailViewModel.canSendCode,
                    emailChanged = emailViewModel::emailChanged,
                    onSendCode = {
                        emailViewModel.onSendCode {
                            navController.navigate(Destinations.AUTH_REGISTER_CODE.id)
                        }
                    },
                    navigateBack = navController::navigateUp
                )
            }
        }

        composable(Destinations.AUTH_REGISTER_CODE.id) { backStackEntry ->
            val emailViewModel = registrationEmailViewModel(navController, backStackEntry, authInjection)
            val colorTheme by colorThemeOption.collectAsState()

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                EmailConfirmationScreen(
                    emailState = emailViewModel.email,
                    codeState = emailViewModel.code,
                    confirmState = emailViewModel.confirmState,
                    resendState = emailViewModel.resendState,
                    resendCooldownSeconds = emailViewModel.resendCooldownSeconds,
                    codeChanged = emailViewModel::codeChanged,
                    onConfirm = {
                        emailViewModel.onConfirm {
                            navController.navigate(Destinations.AUTH_REGISTER.id)
                        }
                    },
                    onResend = emailViewModel::onResend,
                    navigateBack = navController::navigateUp,
                    title = { WrStrings.obVerifyYourEmail() },
                    subtitle = { email -> WrStrings.obRegisterCodeSubtitle(email) },
                    confirmLabel = { WrStrings.obVerifyCode() },
                    codeLabel = { WrStrings.obCode() },
                    backLabel = { WrStrings.obBack() },
                )
            }
        }

        composable(Destinations.AUTH_REGISTER.id) { backStackEntry ->
            val emailViewModel = registrationEmailViewModel(navController, backStackEntry, authInjection)
            val registerViewModel = authInjection.provideRegisterViewModel()
            val colorTheme by colorThemeOption.collectAsState()

            LaunchedEffect(Unit) {
                registerViewModel.setVerifiedEmail(
                    email = emailViewModel.email.value,
                    code = emailViewModel.code.value
                )
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                RegisterScreen(
                    nameState = registerViewModel.name,
                    usernameState = registerViewModel.username,
                    companyState = registerViewModel.company,
                    emailState = registerViewModel.email,
                    passwordState = registerViewModel.password,
                    registerState = registerViewModel.register,
                    usernameAvailabilityState = registerViewModel.usernameAvailability,
                    passwordValidationState = registerViewModel.passwordValidation,
                    canRegisterState = registerViewModel.canRegister,
                    termsAcceptedState = registerViewModel.termsAccepted,
                    legalDocumentState = registerViewModel.legalDocument,
                    nameChanged = registerViewModel::nameChanged,
                    usernameChanged = registerViewModel::usernameChanged,
                    companyChanged = registerViewModel::workspaceChanged,
                    passwordChanged = registerViewModel::passwordChanged,
                    termsAcceptedChanged = registerViewModel::termsAcceptedChanged,
                    onOpenLegalDocument = registerViewModel::openLegalDocument,
                    onCloseLegalDocument = registerViewModel::closeLegalDocument,
                    onRegisterRequest = registerViewModel::onRegister,
                    // The email was verified before the account was created, so the new
                    // account is already active and signed in.
                    onRegisterSuccess = navController::navigateToPaywall,
                    navigateBack = navController::navigateUp
                )
            }
        }

        composable(Destinations.FORGOT_PASSWORD_EMAIL.id) {
            val forgotPasswordViewModel = authInjection.provideForgotPasswordViewModel()
            val colorTheme by colorThemeOption.collectAsState()

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                ForgotPasswordEmailScreen(
                    emailState = forgotPasswordViewModel.email,
                    sendCodeState = forgotPasswordViewModel.sendCodeState,
                    emailChanged = forgotPasswordViewModel::emailChanged,
                    onSendCode = {
                        forgotPasswordViewModel.onSendCode {
                            navController.navigateToForgotPasswordCode()
                        }
                    },
                    navigateBack = navController::navigateUp
                )
            }
        }

        composable(Destinations.FORGOT_PASSWORD_CODE.id) {
            val forgotPasswordViewModel = authInjection.provideForgotPasswordViewModel()
            val colorTheme by colorThemeOption.collectAsState()

            LaunchedEffect(Unit) {
                forgotPasswordViewModel.loadForgotPasswordData()
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                ForgotPasswordCodeScreen(
                    emailState = forgotPasswordViewModel.email,
                    codeState = forgotPasswordViewModel.code,
                    verifyCodeState = forgotPasswordViewModel.verifyCodeState,
                    sendCodeState = forgotPasswordViewModel.sendCodeState,
                    resendCooldownSeconds = forgotPasswordViewModel.resendCooldownSeconds,
                    codeChanged = forgotPasswordViewModel::codeChanged,
                    onVerifyCode = {
                        forgotPasswordViewModel.onVerifyCode {
                            navController.navigateToForgotPasswordNewPassword()
                        }
                    },
                    onResendCode = forgotPasswordViewModel::onResendCode,
                    navigateBack = navController::navigateUp
                )
            }
        }

        composable(Destinations.FORGOT_PASSWORD_NEW_PASSWORD.id) {
            val forgotPasswordViewModel = authInjection.provideForgotPasswordViewModel()
            val colorTheme by colorThemeOption.collectAsState()

            LaunchedEffect(Unit) {
                forgotPasswordViewModel.loadForgotPasswordData()
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                ForgotPasswordNewPasswordScreen(
                    emailState = forgotPasswordViewModel.email,
                    passwordState = forgotPasswordViewModel.password,
                    repeatPasswordState = forgotPasswordViewModel.repeatPassword,
                    resetPasswordState = forgotPasswordViewModel.resetPasswordState,
                    passwordChanged = forgotPasswordViewModel::passwordChanged,
                    repeatPasswordChanged = forgotPasswordViewModel::repeatPasswordChanged,
                    // The screen says the password changed; "Sign in" goes back to the login.
                    onResetPassword = { forgotPasswordViewModel.onResetPassword {} },
                    onSignIn = {
                        navController.navigate(Destinations.AUTH_MENU.id) {
                            popUpTo(Destinations.AUTH_MENU_INNER_NAVIGATION.id) { inclusive = false }
                        }
                    },
                    navigateBack = navController::navigateUp
                )
            }
        }
    }
}

/** Set on the workspace list when the person skipped the workspace assistant. */
private const val OPEN_CREATE_WORKSPACE_KEY = "openCreateWorkspace"

fun NavController.navigateAuthRegister() {
    navigate(Destinations.AUTH_REGISTER_EMAIL.id)
}

@Composable
private fun registrationEmailViewModel(
    navController: NavController,
    backStackEntry: NavBackStackEntry,
    authInjection: AuthInjection,
): EmailConfirmationViewModel {
    val graphEntry = remember(backStackEntry) {
        navController.getBackStackEntry(Destinations.AUTH_MENU_INNER_NAVIGATION.id)
    }

    return authInjection.provideRegistrationEmailViewModel(graphEntry)
}

fun NavController.navigateAndResetStack(
    destination: String,
    builder: (NavOptionsBuilder.() -> Unit)? = null
) {
    val popTarget = currentBackStack.value
        .getOrNull(1)
        ?.destination?.id ?: graph.startDestinationId

    navigate(destination) {
        popUpTo(popTarget) {
            inclusive = true
        }
        builder?.invoke(this)
    }
}

fun NavController.navigateToApp() {
    navigateAndResetStack(Destinations.MAIN_APP.id)
}

/** Checks whether the user who just signed in is premium, before the workspaces. */
fun NavController.navigateToPaywall() {
    navigateAndResetStack(Destinations.PAYWALL.id)
}

fun NavController.navigateToWorkspaceChoice() {
    navigateAndResetStack(Destinations.CHOOSE_WORKSPACE.id)
}

/** The sync of the chosen workspace, shown before the documents. */
fun NavController.navigateToWorkspaceSync() {
    navigate(Destinations.WORKSPACE_SYNC.id)
}

fun NavController.navigateToEmailConfirm() {
    navigate(Destinations.EMAIL_CONFIRM.id)
}

fun NavController.navigateToForgotPasswordEmail() {
    navigate(Destinations.FORGOT_PASSWORD_EMAIL.id)
}

fun NavController.navigateToForgotPasswordCode() {
    navigate(Destinations.FORGOT_PASSWORD_CODE.id)
}

fun NavController.navigateToForgotPasswordNewPassword() {
    navigate(Destinations.FORGOT_PASSWORD_NEW_PASSWORD.id)
}

fun NavController.navigateToAccountDeletionPending() {
    navigateAndResetStack(Destinations.ACCOUNT_DELETION_STARTED.id)
}
