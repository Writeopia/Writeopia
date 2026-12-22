package io.writeopia.auth.menu

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.writeopia.auth.apple.AppleCredential
import io.writeopia.auth.apple.AppleSignInResult
import io.writeopia.auth.apple.rememberAppleSignInLauncher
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
 * desktop has Google or Apple open in the browser, the form gives way to "Continue in your browser".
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
    onAppleLoginRequest: (AppleCredential) -> Unit = {},
    onExternalSignInFailed: (Throwable) -> Unit = {},
    navigateToRegister: () -> Unit,
    navigateToForgotPassword: () -> Unit,
    /** Shows the Terms of Service, from the notice under the sign-in buttons. */
    onOpenTerms: () -> Unit = {},
    navigateUp: () -> Unit,
    navigateNext: () -> Unit,
    navigateToAccountDeletionPending: () -> Unit,
) {
    val email by emailState.collectAsState()
    val password by passwordState.collectAsState()
    val loginStateValue by loginState.collectAsState()
    val accountDeletionPendingValue by accountDeletionPending.collectAsState()

    val googleSignInLauncher = rememberGoogleSignInLauncher()
    val appleSignInLauncher = rememberAppleSignInLauncher()
    val scope = rememberCoroutineScope()
    // Google's or Apple's page is open (the desktop browser, the Android account picker or
    // browser, the web popup).
    var externalJob by remember { mutableStateOf<Job?>(null) }
    val externalOpen = externalJob?.isActive == true
    // Which way the last sign in went (null: the password), so the right button spins while it is checked.
    var lastProvider by remember { mutableStateOf<ExternalProvider?>(null) }

    val busy = loginStateValue is ResultData.Loading || loginStateValue is ResultData.InProgress
    val canLogIn = email.isNotBlank() && password.isNotBlank() && !busy && !externalOpen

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
        lastProvider = null
        onLoginRequest()
    }

    fun startExternal(provider: ExternalProvider, after: Job? = null, resume: Boolean = false) {
        val signIn: suspend () -> Unit = when (provider) {
            ExternalProvider.GOOGLE -> {
                val launcher = googleSignInLauncher ?: return
                suspend {
                    when (val result = launcher.signIn()) {
                        is GoogleSignInResult.Success -> onGoogleLoginRequest(result.credential)
                        is GoogleSignInResult.Failure -> onExternalSignInFailed(result.error)
                        GoogleSignInResult.Cancelled -> Unit
                    }
                }
            }

            ExternalProvider.APPLE -> {
                val launcher = appleSignInLauncher ?: return
                suspend {
                    when (val result = if (resume) launcher.resume() else launcher.signIn()) {
                        is AppleSignInResult.Success -> onAppleLoginRequest(result.credential)
                        is AppleSignInResult.Failure -> onExternalSignInFailed(result.error)
                        AppleSignInResult.Cancelled, null -> Unit
                    }
                }
            }
        }
        lastProvider = provider
        // UNDISPATCHED keeps the platform call inside the click event, which the web popup
        // needs to not be blocked by the browser.
        externalJob = scope.launch(start = if (after == null) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT) {
            after?.join()
            signIn()
        }.also { job ->
            job.invokeOnCompletion { if (externalJob === job) externalJob = null }
        }
    }

    // Android may recreate the activity while Apple's page is open in the browser: the attempt
    // outlives this screen, which picks it up with the answer the app came back with.
    LaunchedEffect(appleSignInLauncher) {
        if (appleSignInLauncher?.hasPendingSignIn == true) startExternal(ExternalProvider.APPLE, resume = true)
    }

    // The desktop opens Google and Apple in the browser, so the window says to go there.
    // Elsewhere the page is over the app and the button spins.
    val waitingFor = lastProvider?.takeIf { externalOpen && LocalPlatform.current == PlatformType.DESKTOP }

    OnboardingScreen(
        modifier = modifier,
        width = FormWidth,
        back = backUnlessWeb(WrStrings.obChooseSpace(), navigateUp),
    ) {
        if (waitingFor != null) {
            BrowserWaiting(
                provider = waitingFor,
                onOpenAgain = {
                    val running = externalJob
                    running?.cancel()
                    startExternal(waitingFor, after = running)
                },
                onCancel = { externalJob?.cancel() }
            )
        } else {
            LoginForm(
                email = email,
                password = password,
                error = error,
                canLogIn = canLogIn,
                signingIn = busy && lastProvider == null,
                googleAvailable = googleSignInLauncher != null,
                appleAvailable = appleSignInLauncher != null,
                busyProvider = lastProvider?.takeIf { externalOpen || busy },
                externalEnabled = !busy && !externalOpen,
                emailChanged = emailChanged,
                passwordChanged = passwordChanged,
                onLogIn = ::logIn,
                onGoogle = { startExternal(ExternalProvider.GOOGLE) },
                onApple = { startExternal(ExternalProvider.APPLE) },
                navigateToRegister = navigateToRegister,
                navigateToForgotPassword = navigateToForgotPassword,
                onOpenTerms = onOpenTerms,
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
    appleAvailable: Boolean,
    /** The provider whose sign in is under way, whose button spins. */
    busyProvider: ExternalProvider?,
    externalEnabled: Boolean,
    emailChanged: (String) -> Unit,
    passwordChanged: (String) -> Unit,
    onLogIn: () -> Unit,
    onGoogle: () -> Unit,
    onApple: () -> Unit,
    navigateToRegister: () -> Unit,
    navigateToForgotPassword: () -> Unit,
    onOpenTerms: () -> Unit,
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

        if (googleAvailable || appleAvailable) {
            WrLabeledDivider(WrStrings.obOr(), modifier = Modifier.padding(vertical = WrSpacing.s50))
        }

        if (googleAvailable) {
            GoogleSignInButton(
                inProgress = busyProvider == ExternalProvider.GOOGLE,
                enabled = externalEnabled,
                onClick = onGoogle
            )
        }

        if (appleAvailable) {
            AppleSignInButton(
                inProgress = busyProvider == ExternalProvider.APPLE,
                enabled = externalEnabled,
                onClick = onApple
            )
        }

        LoginLegalNotice(onOpenTerms = onOpenTerms)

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

/**
 * "By continuing, you acknowledge that you have read and agree to our Terms of Service and
 * Privacy Policy": the Terms open in the app's dialog, the Privacy Policy on writeopia.io.
 */
@Composable
private fun LoginLegalNotice(onOpenTerms: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val linkStyle = TextLinkStyles(SpanStyle(color = WriteopiaTheme.palette.textLink))
    val template = WrStrings.loginLegalNotice()
    val terms = WrStrings.termsOfService()
    val privacy = WrStrings.privacyPolicy()

    val text = buildAnnotatedString {
        // The translations place the two names where their grammar wants them.
        var rest = template
        while (rest.isNotEmpty()) {
            val termsAt = rest.indexOf(TERMS_PLACEHOLDER).takeIf { it >= 0 } ?: Int.MAX_VALUE
            val privacyAt = rest.indexOf(PRIVACY_PLACEHOLDER).takeIf { it >= 0 } ?: Int.MAX_VALUE
            val next = minOf(termsAt, privacyAt)
            if (next == Int.MAX_VALUE) {
                append(rest)
                break
            }
            append(rest.substring(0, next))
            if (next == termsAt) {
                withLink(LinkAnnotation.Clickable("terms", linkStyle) { onOpenTerms() }) { append(terms) }
                rest = rest.substring(next + TERMS_PLACEHOLDER.length)
            } else {
                withLink(LinkAnnotation.Url(PRIVACY_POLICY_URL, linkStyle)) { append(privacy) }
                rest = rest.substring(next + PRIVACY_PLACEHOLDER.length)
            }
        }
    }

    Text(
        text = text,
        style = WrTypography.bodySmall,
        color = WriteopiaTheme.palette.textTertiary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = WrSpacing.s100).testTag("AuthMenu.legalNotice")
    )
}

private const val TERMS_PLACEHOLDER = "%1\$s"
private const val PRIVACY_PLACEHOLDER = "%2\$s"
private const val PRIVACY_POLICY_URL = "https://writeopia.io/privacy"

/** "Continue in your browser": shown on the desktop while Google's or Apple's page is open, in place of the form. */
@Composable
private fun BrowserWaiting(provider: ExternalProvider, onOpenAgain: () -> Unit, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s300)) {
        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s200 + WrSpacing.s50)) {
            WrBrandMark()
            WrTitleBlock(
                title = WrStrings.obContinueInBrowser(),
                eyebrow = WrStrings.obOpenSpace(),
                subtitle = when (provider) {
                    ExternalProvider.GOOGLE -> WrStrings.obContinueInBrowserDesc()
                    ExternalProvider.APPLE -> WrStrings.obContinueInBrowserDescApple()
                },
                eyebrowColor = WriteopiaTheme.palette.accent
            )
        }

        when (provider) {
            ExternalProvider.GOOGLE ->
                WrStatusBanner(WrStrings.obWaitingForGoogle(), modifier = Modifier.testTag("AuthMenu.googleWaiting"))

            ExternalProvider.APPLE ->
                WrStatusBanner(WrStrings.obWaitingForApple(), modifier = Modifier.testTag("AuthMenu.appleWaiting"))
        }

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

/**
 * "Continue with Apple", bordered like the Google button (Apple's outlined style), with Apple's
 * logo ([AppleLogo]) in the text color.
 */
@Composable
private fun AppleSignInButton(inProgress: Boolean, enabled: Boolean, onClick: () -> Unit) {
    WrButton(
        text = WrStrings.continueWithApple(),
        onClick = onClick,
        fillsWidth = true,
        // Disabled while signing in, spinner included: a second click would start a second sign-in.
        enabled = enabled,
        modifier = Modifier.testTag("AuthMenu.apple"),
        leading = {
            if (inProgress) {
                WrSpinner()
            } else {
                Icon(
                    imageVector = AppleLogo,
                    contentDescription = null,
                    tint = WriteopiaTheme.palette.textPrimary,
                    modifier = Modifier.size(WrSizes.iconSm)
                )
            }
        }
    )
}
