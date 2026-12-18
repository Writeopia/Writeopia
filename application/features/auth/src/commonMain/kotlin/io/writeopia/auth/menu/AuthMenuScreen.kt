package io.writeopia.auth.menu

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.writeopia.auth.google.GoogleCredential
import io.writeopia.auth.google.GoogleSignInResult
import io.writeopia.auth.google.GoogleSignInUnavailableException
import io.writeopia.auth.google.rememberGoogleSignInLauncher
import io.writeopia.auth.ui.FormWidth
import io.writeopia.auth.ui.backUnlessWeb
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.buttons.WrTextLink
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.feedback.WrSpinner
import io.writeopia.designsystem.feedback.WrStatusBanner
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.layout.WrLabeledDivider
import io.writeopia.auth.ui.OnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrSizes

/**
 * "Welcome back": the sign in of the open space, like the native apps' `LoginView`. While the
 * desktop has Google open in the browser, the form gives way to "Continue in your browser".
 */
@Composable
fun AuthMenuScreen(
    modifier: Modifier = Modifier,
    emailState: StateFlow<String>,
    passwordState: StateFlow<String>,
    loginState: StateFlow<ResultData<Boolean>>,
    accountDeletionPending: StateFlow<Boolean>,
    emailChanged: (String) -> Unit,
    passwordChanged: (String) -> Unit,
    onLoginRequest: () -> Unit,
    onGoogleLoginRequest: (GoogleCredential) -> Unit = {},
    onGoogleSignInFailed: (Throwable) -> Unit = {},
    navigateToRegister: () -> Unit,
    navigateToForgotPassword: () -> Unit,
    navigateUp: () -> Unit,
    navigateNext: () -> Unit,
    navigateToAccountDeletionPending: () -> Unit,
) {
    val email by emailState.collectAsState()
    val password by passwordState.collectAsState()
    val loginStateValue by loginState.collectAsState()
    val accountDeletionPendingValue by accountDeletionPending.collectAsState()

    val googleSignInLauncher = rememberGoogleSignInLauncher()
    val scope = rememberCoroutineScope()
    // The Google page is open (the desktop browser, the Android account picker, the web popup).
    var googleJob by remember { mutableStateOf<Job?>(null) }
    val googleOpen = googleJob?.isActive == true
    // Which way the last sign in went, so the right button spins while it is checked.
    var lastWasGoogle by remember { mutableStateOf(false) }

    val busy = loginStateValue is ResultData.Loading || loginStateValue is ResultData.InProgress
    val canLogIn = email.isNotBlank() && password.isNotBlank() && !busy && !googleOpen

    LaunchedEffect(accountDeletionPendingValue) {
        if (accountDeletionPendingValue) navigateToAccountDeletionPending()
    }

    val loginStateNow = loginStateValue
    if (loginStateNow is ResultData.Complete && loginStateNow.data) {
        LaunchedEffect("navigateNext") { navigateNext() }
    }

    val error = (loginStateValue as? ResultData.Error)
        ?.takeIf { !accountDeletionPendingValue }
        ?.let { result ->
            if (result.exception is GoogleSignInUnavailableException) {
                WrStrings.googleSignInUnavailable()
            } else {
                WrStrings.loginFailed()
            }
        }

    fun logIn() {
        if (!canLogIn) return
        lastWasGoogle = false
        onLoginRequest()
    }

    fun startGoogle(after: Job? = null) {
        val launcher = googleSignInLauncher ?: return
        lastWasGoogle = true
        // UNDISPATCHED keeps the platform call inside the click event, which the web popup
        // needs to not be blocked by the browser.
        googleJob = scope.launch(start = if (after == null) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT) {
            after?.join()
            when (val result = launcher.signIn()) {
                is GoogleSignInResult.Success -> onGoogleLoginRequest(result.credential)
                is GoogleSignInResult.Failure -> onGoogleSignInFailed(result.error)
                GoogleSignInResult.Cancelled -> Unit
            }
        }.also { job ->
            job.invokeOnCompletion { if (googleJob === job) googleJob = null }
        }
    }

    // The desktop opens Google in the browser, so the window says to go there. Elsewhere
    // Google's page is over the app and the button spins.
    val showsGoogleWaiting = googleOpen && LocalPlatform.current == PlatformType.DESKTOP

    OnboardingScreen(
        modifier = modifier,
        width = FormWidth,
        back = backUnlessWeb(WrStrings.obChooseSpace(), navigateUp),
    ) {
        if (showsGoogleWaiting) {
            GoogleWaiting(
                onOpenAgain = {
                    val running = googleJob
                    running?.cancel()
                    startGoogle(after = running)
                },
                onCancel = { googleJob?.cancel() }
            )
        } else {
            LoginForm(
                email = email,
                password = password,
                error = error,
                canLogIn = canLogIn,
                signingIn = busy && !lastWasGoogle,
                googleAvailable = googleSignInLauncher != null,
                googleBusy = googleOpen || (busy && lastWasGoogle),
                googleEnabled = !busy && !googleOpen,
                emailChanged = emailChanged,
                passwordChanged = passwordChanged,
                onLogIn = ::logIn,
                onGoogle = { startGoogle() },
                navigateToRegister = navigateToRegister,
                navigateToForgotPassword = navigateToForgotPassword,
            )
        }
    }
}

@Composable
private fun ColumnScope.LoginForm(
    email: String,
    password: String,
    error: String?,
    canLogIn: Boolean,
    signingIn: Boolean,
    googleAvailable: Boolean,
    googleBusy: Boolean,
    googleEnabled: Boolean,
    emailChanged: (String) -> Unit,
    passwordChanged: (String) -> Unit,
    onLogIn: () -> Unit,
    onGoogle: () -> Unit,
    navigateToRegister: () -> Unit,
    navigateToForgotPassword: () -> Unit,
) {
    // Tab follows the form, not the layout: "Forgot password?" sits in the password's label
    // row, above the field, so it would otherwise come between the email and the password.
    val emailFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val forgotFocus = remember { FocusRequester() }
    val signInFocus = remember { FocusRequester() }
    val registerFocus = remember { FocusRequester() }
    // A disabled button can't take the focus: the link to sign up is always there.
    val signInFocusable = canLogIn || signingIn

    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)) {
        WrBrandMark(modifier = Modifier.padding(bottom = WrSpacing.s50))

        WrTitleBlock(
            title = WrStrings.obWelcomeBack(),
            eyebrow = WrStrings.obOpenSpace(),
            subtitle = WrStrings.obSignInSubtitle(),
            eyebrowColor = WriteopiaTheme.palette.accent,
            modifier = Modifier.padding(bottom = WrSpacing.s100)
        )

        WrField(label = WrStrings.emailOrUsername()) {
            WrTextField(
                value = email,
                onValueChange = emailChanged,
                placeholder = WrStrings.emailOrUsername(),
                leadingIcon = WrIcons.mail,
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next,
                modifier = Modifier
                    .focusRequester(emailFocus)
                    .focusProperties { next = passwordFocus }
                    .testTag("AuthMenu.email")
            )
        }

        WrField(
            label = WrStrings.password(),
            trailing = {
                WrTextLink(
                    WrStrings.forgotPassword(),
                    onClick = navigateToForgotPassword,
                    style = WrTypography.labelSmall,
                    modifier = Modifier
                        .focusRequester(forgotFocus)
                        .focusProperties {
                            previous = passwordFocus
                            next = if (signInFocusable) signInFocus else registerFocus
                        }
                        .testTag("AuthMenu.forgotPassword")
                )
            }
        ) {
            WrTextField(
                value = password,
                onValueChange = passwordChanged,
                placeholder = WrStrings.password(),
                leadingIcon = WrIcons.lock,
                isPassword = true,
                imeAction = ImeAction.Go,
                onImeAction = onLogIn,
                modifier = Modifier
                    .focusRequester(passwordFocus)
                    .focusProperties {
                        previous = emailFocus
                        next = forgotFocus
                    }
                    .testTag("AuthMenu.password")
            )
        }

        WrErrorText(error)

        WrButton(
            text = WrStrings.singIn(),
            onClick = onLogIn,
            kind = WrButtonKind.PRIMARY,
            fillsWidth = true,
            enabled = canLogIn || signingIn,
            isLoading = signingIn,
            modifier = Modifier
                .focusRequester(signInFocus)
                .focusProperties { previous = forgotFocus }
                .testTag("AuthMenu.signIn")
        )

        if (googleAvailable) {
            WrLabeledDivider(WrStrings.obOr(), modifier = Modifier.padding(vertical = WrSpacing.s50))

            GoogleSignInButton(inProgress = googleBusy, enabled = googleEnabled, onClick = onGoogle)
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = WrSpacing.s100),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(WrStrings.newToWriteopia(), style = WrTypography.bodySmall, color = WriteopiaTheme.palette.textTertiary)
            WrTextLink(
                WrStrings.createAnAccount(),
                onClick = navigateToRegister,
                style = WrTypography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.focusRequester(registerFocus).testTag("AuthMenu.register")
            )
        }
    }
}

/** "Continue in your browser": shown on the desktop while Google's page is open, in place of the form. */
@Composable
private fun GoogleWaiting(onOpenAgain: () -> Unit, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s300)) {
        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s200 + WrSpacing.s50)) {
            WrBrandMark()
            WrTitleBlock(
                title = WrStrings.obContinueInBrowser(),
                eyebrow = WrStrings.obOpenSpace(),
                subtitle = WrStrings.obContinueInBrowserDesc(),
                eyebrowColor = WriteopiaTheme.palette.accent
            )
        }

        WrStatusBanner(WrStrings.obWaitingForGoogle(), modifier = Modifier.testTag("AuthMenu.googleWaiting"))

        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
            WrButton(WrStrings.obOpenBrowserAgain(), onClick = onOpenAgain, fillsWidth = true)
            WrButton(WrStrings.cancel(), onClick = onCancel, kind = WrButtonKind.GHOST, fillsWidth = true)
        }
    }
}

/**
 * "Continue with Google", bordered so it stays second to the email sign in, with Google's own
 * four-color "G" ([GoogleLogo]).
 */
@Composable
private fun GoogleSignInButton(inProgress: Boolean, enabled: Boolean, onClick: () -> Unit) {
    WrButton(
        text = WrStrings.continueWithGoogle(),
        onClick = onClick,
        fillsWidth = true,
        // Disabled while signing in, spinner included: a second click would start a second sign-in.
        enabled = enabled,
        modifier = Modifier.testTag("AuthMenu.google"),
        leading = {
            if (inProgress) {
                WrSpinner()
            } else {
                Image(imageVector = GoogleLogo, contentDescription = null, modifier = Modifier.size(WrSizes.iconSm))
            }
        }
    )
}
