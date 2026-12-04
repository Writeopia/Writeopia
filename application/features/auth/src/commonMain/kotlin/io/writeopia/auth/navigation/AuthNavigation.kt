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
import io.writeopia.auth.menu.GoogleSignUpDialog
import io.writeopia.auth.register.LegalDocumentDialog
import io.writeopia.auth.paywall.PaywallScreen
import io.writeopia.auth.register.RegisterPasswordScreen
import io.writeopia.auth.register.RegisterScreen
import io.writeopia.auth.spacechoice.LocalAiSetupScreen
import io.writeopia.auth.spacechoice.LocalFolderSetupScreen
import io.writeopia.auth.spacechoice.SpaceChoiceScreen
import io.writeopia.auth.workspace.ChooseWorkspace
import io.writeopia.auth.v4.ChooseWorkspaceV4Screen
import io.writeopia.auth.v4.CodeStepV4Screen
import io.writeopia.auth.v4.EmailStepV4Screen
import io.writeopia.auth.v4.LocalAiSetupV4Screen
import io.writeopia.auth.v4.LocalFolderSetupV4Screen
import io.writeopia.auth.v4.NewPasswordV4Screen
import io.writeopia.auth.v4.PaywallV4Screen
import io.writeopia.auth.v4.RegisterDetailsV4Screen
import io.writeopia.auth.v4.SpaceChoiceV4Screen
import io.writeopia.auth.v4.WelcomeBackV4Screen
import io.writeopia.auth.v4.WorkspaceSyncV4Screen
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import io.writeopia.auth.workspace.WorkspaceSyncScreen
import io.writeopia.auth.workspace.WorkspaceSyncState
import io.writeopia.common.utils.Destinations
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.file.directoryChooserSave
import io.writeopia.localaiconfig.di.LocalAiConfigKmpInjector
import io.writeopia.model.ColorThemeOption
import io.writeopia.model.isDarkTheme
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.theme.WriteopiaTheme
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
    // The v4 onboarding of the native apps: on Android, desktop and web. iOS (Compose) keeps the
    // earlier screens.
    useV4: Boolean = false,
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

        if (useV4) {
            CodeStepV4Screen(
                darkTheme = colorTheme.isDarkTheme(),
                title = WrStrings.v4ConfirmEmail(),
                subtitle = { email -> WrStrings.v4ConfirmEmailSubtitle(email) },
                fieldLabel = WrStrings.v4ConfirmationCode(),
                actionLabel = WrStrings.confirm(),
                emailState = emailConfirmViewModel.email,
                codeState = emailConfirmViewModel.code,
                verifyState = emailConfirmViewModel.confirmState,
                resendState = emailConfirmViewModel.resendState,
                resendCooldownSeconds = emailConfirmViewModel.resendCooldownSeconds,
                codeChanged = emailConfirmViewModel::codeChanged,
                onVerify = {
                    emailConfirmViewModel.onConfirm {
                        navController.navigateToPaywall()
                    }
                },
                onResend = emailConfirmViewModel::onResend,
                navigateBack = {
                    navController.navigateAndResetStack(Destinations.AUTH_MENU_INNER_NAVIGATION.id)
                }
            )
            return@composable
        }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            EmailConfirmationScreen(
                modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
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

        if (useV4) {
            SpaceChoiceV4Screen(
                darkTheme = colorTheme.isDarkTheme(),
                onOfflineSelected = {
                    if (!offlineSelectionInProgress) {
                        offlineSelectionInProgress = true
                        if (platform == PlatformType.DESKTOP) {
                            // Like the Mac: the local AI, then the folder, then the documents.
                            authMenuViewModel.useOffline {
                                navController.navigate(Destinations.LOCAL_AI_SETUP.id)
                            }
                        } else {
                            // Like the iPhone without Apple Intelligence: Android has no AI on
                            // the device to set up and no folder to pick, so the private space
                            // opens.
                            authMenuViewModel.useOffline(toAppNavigation)
                        }
                    }
                },
                onOnlineSelected = {
                    navController.navigate(Destinations.AUTH_MENU_INNER_NAVIGATION.id)
                }
            )
            return@composable
        }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            SpaceChoiceScreen(
                modifier = Modifier
                    .fillMaxSize()
                    .background(WriteopiaTheme.colorScheme.globalBackground),
                onOfflineSelected = {
                    if (!offlineSelectionInProgress) {
                        offlineSelectionInProgress = true

                        // On desktop, offer local AI setup right away instead of leaving it
                        // buried in Settings - mobile/web keep going straight to the app.
                        if (platform == PlatformType.DESKTOP) {
                            authMenuViewModel.useOffline {
                                navController.navigate(Destinations.LOCAL_AI_SETUP.id)
                            }
                        } else {
                            authMenuViewModel.useOffline(toAppNavigation)
                        }
                    }
                },
                onOnlineSelected = {
                    navController.navigate(Destinations.AUTH_MENU_INNER_NAVIGATION.id)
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

        val signOutOfPaywall = {
            if (!leaving) {
                leaving = true
                paywallViewModel.signOut(onFailed = { leaving = false }) {
                    // Back to choosing a space, like signing out from the settings. The web has
                    // no offline space: its only choice is the login.
                    val destination = if (isWeb) {
                        Destinations.AUTH_MENU_INNER_NAVIGATION.id
                    } else {
                        Destinations.WORKSPACE_TYPE_CHOICE.id
                    }
                    navController.navigateAndResetStack(destination)
                }
            }
        }

        if (useV4) {
            PaywallV4Screen(
                darkTheme = colorTheme.isDarkTheme(),
                isWeb = isWeb,
                stateFlow = paywallViewModel.state,
                onPremium = navController::navigateToWorkspaceChoice,
                onCheckAgain = paywallViewModel::checkAgain,
                onSignOut = signOutOfPaywall,
            )
            return@composable
        }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            PaywallScreen(
                modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
                stateFlow = paywallViewModel.state,
                isWeb = isWeb,
                onPremium = navController::navigateToWorkspaceChoice,
                onCheckAgain = paywallViewModel::checkAgain,
                onSignOut = signOutOfPaywall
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

        if (useV4) {
            LocalAiSetupV4Screen(
                darkTheme = colorTheme.isDarkTheme(),
                controller = localAiConfigController,
                onContinue = { navController.navigate(Destinations.LOCAL_FOLDER_SETUP.id) },
                navigateBack = navController::navigateUp,
            )
            return@composable
        }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            LocalAiSetupScreen(
                controller = localAiConfigController,
                onContinueClick = {
                    navController.navigate(Destinations.LOCAL_FOLDER_SETUP.id)
                }
            )
        }
    }

    // Local folder first-run setup - desktop only, shown right after the local AI setup.
    composable(Destinations.LOCAL_FOLDER_SETUP.id) {
        val colorTheme by colorThemeOption.collectAsState()
        val localFolderSetupViewModel = authInjection.provideLocalFolderSetupViewModel()

        if (useV4) {
            val folderPath by localFolderSetupViewModel.workspaceLocalPath.collectAsState()
            LocalFolderSetupV4Screen(
                darkTheme = colorTheme.isDarkTheme(),
                folderPath = folderPath,
                chooseFolder = {
                    directoryChooserSave()?.let(localFolderSetupViewModel::changeWorkspaceLocalPath)
                },
                onContinue = toAppNavigation,
                navigateBack = navController::navigateUp,
            )
            return@composable
        }

        WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
            LocalFolderSetupScreen(
                workplacePathState = localFolderSetupViewModel.workspaceLocalPath,
                selectWorkplacePath = localFolderSetupViewModel::changeWorkspaceLocalPath,
                onContinueClick = toAppNavigation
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

            if (useV4) {
                WelcomeBackV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
                    emailState = authMenuViewModel.email,
                    passwordState = authMenuViewModel.password,
                    loginState = authMenuViewModel.loginState,
                    accountDeletionPending = authMenuViewModel.accountDeletionPending,
                    emailChanged = authMenuViewModel::emailChanged,
                    passwordChanged = authMenuViewModel::passwordChanged,
                    onLoginRequest = authMenuViewModel::onLoginRequest,
                    onGoogleLoginRequest = authMenuViewModel::onGoogleLoginRequest,
                    onGoogleSignInFailed = authMenuViewModel::onGoogleSignInFailed,
                    navigateToRegister = navController::navigateAuthRegister,
                    navigateToForgotPassword = navController::navigateToForgotPasswordEmail,
                    // The web has no space choice: the sign in is its first screen.
                    navigateUp = if (isWeb) null else ({ navController.navigateUp() }),
                    navigateNext = {
                        if (emailConfirmationRequired) {
                            navController.navigateToEmailConfirm()
                        } else {
                            navController.navigateToPaywall()
                        }
                    },
                    navigateToAccountDeletionPending = navController::navigateToAccountDeletionPending
                )

                WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                    val googleSignUp by authMenuViewModel.googleSignUp.collectAsState()
                    googleSignUp?.let { signUp ->
                        GoogleSignUpDialog(
                            state = signUp,
                            onUsernameChanged = authMenuViewModel::googleUsernameChanged,
                            onTermsAcceptedChanged = authMenuViewModel::googleTermsAcceptedChanged,
                            onOpenLegalDocument = authMenuViewModel::openLegalDocument,
                            onConfirm = authMenuViewModel::confirmGoogleSignUp,
                            onDismiss = authMenuViewModel::dismissGoogleSignUp,
                        )
                    }

                    val legalDocument by authMenuViewModel.legalDocument.collectAsState()
                    LegalDocumentDialog(
                        state = legalDocument,
                        onRetry = authMenuViewModel::openLegalDocument,
                        onDismiss = authMenuViewModel::closeLegalDocument,
                    )
                }
                return@composable
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                AuthMenuScreen(
                    modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
                    emailState = authMenuViewModel.email,
                    passwordState = authMenuViewModel.password,
                    loginState = authMenuViewModel.loginState,
                    accountDeletionPending = authMenuViewModel.accountDeletionPending,
                    emailChanged = authMenuViewModel::emailChanged,
                    passwordChanged = authMenuViewModel::passwordChanged,
                    onLoginRequest = authMenuViewModel::onLoginRequest,
                    onGoogleLoginRequest = authMenuViewModel::onGoogleLoginRequest,
                    onGoogleSignInFailed = authMenuViewModel::onGoogleSignInFailed,
                    navigateToRegister = navController::navigateAuthRegister,
                    navigateToForgotPassword = navController::navigateToForgotPasswordEmail,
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

                // The first sign-in of a Google account: the username and the Terms.
                val googleSignUp by authMenuViewModel.googleSignUp.collectAsState()
                googleSignUp?.let { signUp ->
                    GoogleSignUpDialog(
                        state = signUp,
                        onUsernameChanged = authMenuViewModel::googleUsernameChanged,
                        onTermsAcceptedChanged = authMenuViewModel::googleTermsAcceptedChanged,
                        onOpenLegalDocument = authMenuViewModel::openLegalDocument,
                        onConfirm = authMenuViewModel::confirmGoogleSignUp,
                        onDismiss = authMenuViewModel::dismissGoogleSignUp,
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

        composable(Destinations.CHOOSE_WORKSPACE.id) {
            val workspacesViewModel = authInjection.provideChooseWorkspaceViewModel()

            val canGoBack =
                navController.previousBackStackEntry?.destination?.route == Destinations.MAIN_APP.id

            LaunchedEffect(Unit) {
                workspacesViewModel.loadWorkspaces()
            }

            if (useV4) {
                val colorTheme by colorThemeOption.collectAsState()
                val scope = rememberCoroutineScope()
                var signOutFailed by remember { mutableStateOf(false) }
                ChooseWorkspaceV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
                    workspacesState = workspacesViewModel.workspacesState,
                    createWorkspaceState = workspacesViewModel.createWorkspaceState,
                    onWorkspaceSelected = { workspace ->
                        workspacesViewModel.chooseWorkspace(
                            workspace.copy(selected = true),
                            sideEffect = navController::navigateToWorkspaceSync
                        )
                    },
                    onCreateWorkspace = { name -> workspacesViewModel.createWorkspace(name) },
                    onResetCreateWorkspaceState = workspacesViewModel::resetCreateWorkspaceState,
                    retry = workspacesViewModel::loadWorkspaces,
                    onBackClick = { navController.navigateUp() },
                    canGoBack = canGoBack,
                    onSignOut = {
                        signOutFailed = false
                        scope.launch {
                            authInjection.signOut(onFailed = { signOutFailed = true }) {
                                navController.navigateAndResetStack(Destinations.WORKSPACE_TYPE_CHOICE.id)
                            }
                        }
                    },
                    signOutFailed = signOutFailed,
                )
                return@composable
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(WriteopiaTheme.colorScheme.globalBackground)
            ) {
                ChooseWorkspace(
                    workspacesState = workspacesViewModel.workspacesState,
                    createWorkspaceState = workspacesViewModel.createWorkspaceState,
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
                    canGoBack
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

            if (useV4) {
                val colorTheme by colorThemeOption.collectAsState()
                WorkspaceSyncV4Screen(darkTheme = colorTheme.isDarkTheme(), state = state, onContinue = leave)
                return@composable
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(WriteopiaTheme.colorScheme.globalBackground)
            ) {
                WorkspaceSyncScreen(state = state, onContinue = leave)
            }
        }

        // Sign-up verifies the email first (email, then code) and only then asks for the
        // account details. One view model, scoped to this graph, carries the email and code.
        composable(Destinations.AUTH_REGISTER_EMAIL.id) { backStackEntry ->
            val emailViewModel = registrationEmailViewModel(navController, backStackEntry, authInjection)
            val colorTheme by colorThemeOption.collectAsState()

            if (useV4) {
                EmailStepV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
                    title = WrStrings.createYourAccount(),
                    subtitle = WrStrings.v4RegisterEmailSubtitle(),
                    emailState = emailViewModel.email,
                    sendCodeState = emailViewModel.sendCodeState,
                    canSendState = emailViewModel.canSendCode,
                    errorMessage = WrStrings.verificationCodeFailed(),
                    emailChanged = emailViewModel::emailChanged,
                    onSendCode = {
                        emailViewModel.onSendCode {
                            navController.navigate(Destinations.AUTH_REGISTER_CODE.id)
                        }
                    },
                    navigateBack = navController::navigateUp
                )
                return@composable
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                RegisterEmailScreen(
                    modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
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

            if (useV4) {
                CodeStepV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
                    title = WrStrings.v4VerifyEmail(),
                    subtitle = { email -> WrStrings.v4RegisterCodeSubtitle(email) },
                    fieldLabel = WrStrings.v4Code(),
                    actionLabel = WrStrings.v4VerifyCode(),
                    emailState = emailViewModel.email,
                    codeState = emailViewModel.code,
                    verifyState = emailViewModel.confirmState,
                    resendState = emailViewModel.resendState,
                    resendCooldownSeconds = emailViewModel.resendCooldownSeconds,
                    codeChanged = emailViewModel::codeChanged,
                    onVerify = {
                        emailViewModel.onConfirm {
                            navController.navigate(Destinations.AUTH_REGISTER.id)
                        }
                    },
                    onResend = emailViewModel::onResend,
                    navigateBack = navController::navigateUp
                )
                return@composable
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                EmailConfirmationScreen(
                    modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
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
                    title = { WrStrings.verifyYourEmail() },
                    subtitle = { email -> WrStrings.weSentVerificationCodeTo(email) },
                    confirmLabel = { WrStrings.verify() },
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

            if (useV4) {
                RegisterDetailsV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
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
                    onRegisterSuccess = navController::navigateToPaywall,
                    navigateBack = navController::navigateUp
                )
                return@composable
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                RegisterScreen(
                    modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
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

            if (useV4) {
                EmailStepV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
                    title = WrStrings.resetPassword(),
                    subtitle = WrStrings.v4ForgotSubtitle(),
                    emailState = forgotPasswordViewModel.email,
                    sendCodeState = forgotPasswordViewModel.sendCodeState,
                    canSendState = null,
                    errorMessage = WrStrings.verificationCodeFailed(),
                    emailChanged = forgotPasswordViewModel::emailChanged,
                    onSendCode = {
                        forgotPasswordViewModel.onSendCode {
                            navController.navigateToForgotPasswordCode()
                        }
                    },
                    navigateBack = navController::navigateUp
                )
                return@composable
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                ForgotPasswordEmailScreen(
                    modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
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

            if (useV4) {
                CodeStepV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
                    title = WrStrings.v4CheckInbox(),
                    subtitle = { email -> WrStrings.v4ForgotCodeSubtitle(email) },
                    fieldLabel = WrStrings.v4Code(),
                    actionLabel = WrStrings.v4VerifyCode(),
                    emailState = forgotPasswordViewModel.email,
                    codeState = forgotPasswordViewModel.code,
                    verifyState = forgotPasswordViewModel.verifyCodeState,
                    resendState = forgotPasswordViewModel.sendCodeState,
                    resendCooldownSeconds = forgotPasswordViewModel.resendCooldownSeconds,
                    codeChanged = forgotPasswordViewModel::codeChanged,
                    onVerify = {
                        forgotPasswordViewModel.onVerifyCode {
                            navController.navigateToForgotPasswordNewPassword()
                        }
                    },
                    onResend = forgotPasswordViewModel::onResendCode,
                    navigateBack = navController::navigateUp
                )
                return@composable
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                ForgotPasswordCodeScreen(
                    modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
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

            if (useV4) {
                NewPasswordV4Screen(
                    darkTheme = colorTheme.isDarkTheme(),
                    passwordState = forgotPasswordViewModel.password,
                    repeatPasswordState = forgotPasswordViewModel.repeatPassword,
                    resetPasswordState = forgotPasswordViewModel.resetPasswordState,
                    passwordChanged = forgotPasswordViewModel::passwordChanged,
                    repeatPasswordChanged = forgotPasswordViewModel::repeatPasswordChanged,
                    onResetPassword = {
                        forgotPasswordViewModel.onResetPassword {
                            navController.navigate(Destinations.AUTH_MENU.id) {
                                popUpTo(Destinations.AUTH_MENU_INNER_NAVIGATION.id) { inclusive = false }
                            }
                        }
                    },
                    navigateBack = navController::navigateUp
                )
                return@composable
            }

            WriteopiaTheme(darkTheme = colorTheme.isDarkTheme()) {
                ForgotPasswordNewPasswordScreen(
                    modifier = Modifier.background(WriteopiaTheme.colorScheme.globalBackground),
                    passwordState = forgotPasswordViewModel.password,
                    repeatPasswordState = forgotPasswordViewModel.repeatPassword,
                    resetPasswordState = forgotPasswordViewModel.resetPasswordState,
                    passwordChanged = forgotPasswordViewModel::passwordChanged,
                    repeatPasswordChanged = forgotPasswordViewModel::repeatPasswordChanged,
                    onResetPassword = {
                        forgotPasswordViewModel.onResetPassword {
                            // Navigate back to auth menu after successful password reset
                            navController.navigate(Destinations.AUTH_MENU.id) {
                                popUpTo(Destinations.AUTH_MENU_INNER_NAVIGATION.id) { inclusive = false }
                            }
                        }
                    },
                    navigateBack = navController::navigateUp
                )
            }
        }
    }
}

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
