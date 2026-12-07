package io.writeopia.auth.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.writeopia.auth.google.GoogleCredential
import io.writeopia.auth.google.GoogleSignInResult
import io.writeopia.auth.google.rememberGoogleSignInLauncher
import io.writeopia.auth.menu.GoogleLogo
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrErrorText
import io.writeopia.designsystem.components.WrField
import io.writeopia.designsystem.components.WrLabeledDivider
import io.writeopia.designsystem.components.WrTextField
import io.writeopia.designsystem.components.WrTextLink
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.designsystem.WrTheme
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * "Welcome back": the sign in of the open space. The arrow of the bar (and the system
 * back) goes back to the space choice. A failed sign in shows under the button instead of a
 * snackbar, like the native apps.
 */
@Composable
fun WelcomeBackScreen(
    darkTheme: Boolean,
    emailState: StateFlow<String>,
    passwordState: StateFlow<String>,
    loginState: StateFlow<ResultData<Boolean>>,
    accountDeletionPending: StateFlow<Boolean>,
    emailChanged: (String) -> Unit,
    passwordChanged: (String) -> Unit,
    onLoginRequest: () -> Unit,
    onGoogleLoginRequest: (GoogleCredential) -> Unit,
    onGoogleSignInFailed: (Throwable) -> Unit,
    navigateToRegister: () -> Unit,
    navigateToForgotPassword: () -> Unit,
    navigateUp: () -> Unit,
    navigateNext: () -> Unit,
    navigateToAccountDeletionPending: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val email by emailState.collectAsState()
    val password by passwordState.collectAsState()
    val login by loginState.collectAsState()
    val deletionPending by accountDeletionPending.collectAsState()
    val focusManager = LocalFocusManager.current
    val passwordFocus = remember { FocusRequester() }
    val isLoading = login is ResultData.Loading || login is ResultData.InProgress
    // While Google's sheet is open the password can't be sent too: one attempt at a time.
    var googlePending by remember { mutableStateOf(false) }
    val canSignIn = email.isNotBlank() && password.isNotBlank() && !isLoading && !googlePending

    LaunchedEffect(deletionPending) {
        if (deletionPending) navigateToAccountDeletionPending()
    }

    LaunchedEffect(login) {
        if ((login as? ResultData.Complete)?.data == true) navigateNext()
    }

    val signIn = {
        if (canSignIn) {
            focusManager.clearFocus()
            onLoginRequest()
        }
    }

    AuthStep(
        darkTheme = darkTheme,
        modifier = modifier,
        title = WrStrings.onboardingWelcomeBack(),
        subtitle = WrStrings.onboardingWelcomeBackSubtitle(),
        back = navigateUp,
        content = {
            WrField(label = WrStrings.emailOrUsername()) {
                WrTextField(
                    value = email,
                    onValueChange = emailChanged,
                    placeholder = WrStrings.email(),
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next,
                    onImeAction = { passwordFocus.requestFocus() },
                    modifier = Modifier.testTag("onboarding.login.email")
                )
            }

            WrField(
                label = WrStrings.password(),
                trailing = {
                    WrTextLink(
                        text = WrStrings.forgotPassword(),
                        onClick = navigateToForgotPassword,
                        modifier = Modifier.testTag("onboarding.login.forgot")
                    )
                }
            ) {
                WrTextField(
                    value = password,
                    onValueChange = passwordChanged,
                    placeholder = WrStrings.password(),
                    isPassword = true,
                    imeAction = ImeAction.Go,
                    onImeAction = signIn,
                    modifier = Modifier.focusRequester(passwordFocus).testTag("onboarding.login.password")
                )
            }

            WrButton(
                text = WrStrings.singIn(),
                onClick = signIn,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canSignIn || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("onboarding.login.signIn")
            )

            if (login is ResultData.Error && !deletionPending) {
                WrErrorText(WrStrings.loginFailed())
            }

            GoogleSignIn(
                onGoogleLoginRequest = onGoogleLoginRequest,
                onGoogleSignInFailed = onGoogleSignInFailed,
                enabled = !isLoading,
                inProgress = googlePending,
                onInProgressChange = { googlePending = it },
            )

            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(WrStrings.newToWriteopia(), style = WrTheme.type.bodyMedium, color = WrTheme.colors.textSecondary)
                WrTextLink(
                    text = WrStrings.createAnAccount(),
                    onClick = navigateToRegister,
                    style = WrTheme.type.labelLarge,
                    modifier = Modifier.testTag("onboarding.login.register")
                )
            }
        },
    )
}

/** "or", then "Continue with Google", when Google sign in is offered on this device. */
@Composable
private fun GoogleSignIn(
    onGoogleLoginRequest: (GoogleCredential) -> Unit,
    onGoogleSignInFailed: (Throwable) -> Unit,
    enabled: Boolean,
    inProgress: Boolean,
    onInProgressChange: (Boolean) -> Unit,
) {
    val launcher = rememberGoogleSignInLauncher() ?: return
    val scope = rememberCoroutineScope()

    WrLabeledDivider(WrStrings.or())

    WrButton(
        text = WrStrings.continueWithGoogle(),
        kind = WrButtonKind.SECONDARY,
        fillsWidth = true,
        enabled = enabled,
        isLoading = inProgress,
        leading = { Image(GoogleLogo, contentDescription = null, modifier = Modifier.size(18.dp)) },
        modifier = Modifier.testTag("onboarding.login.google"),
        onClick = {
            // UNDISPATCHED keeps the platform call inside the click event.
            if (!inProgress) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    onInProgressChange(true)
                    try {
                        when (val result = launcher.signIn()) {
                            is GoogleSignInResult.Success -> onGoogleLoginRequest(result.credential)
                            is GoogleSignInResult.Failure -> onGoogleSignInFailed(result.error)
                            GoogleSignInResult.Cancelled -> Unit
                        }
                    } finally {
                        onInProgressChange(false)
                    }
                }
            }
        },
    )
}
