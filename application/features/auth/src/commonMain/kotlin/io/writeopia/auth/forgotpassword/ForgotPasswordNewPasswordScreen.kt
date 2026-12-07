package io.writeopia.auth.forgotpassword

import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import io.writeopia.auth.onboarding.AuthStep
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrErrorText
import io.writeopia.designsystem.components.WrField
import io.writeopia.designsystem.components.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.StateFlow

/** The new password of a recovered account, typed twice. */
@Composable
fun NewPasswordScreen(
    darkTheme: Boolean,
    passwordState: StateFlow<String>,
    repeatPasswordState: StateFlow<String>,
    resetPasswordState: StateFlow<ResultData<Boolean>>,
    passwordChanged: (String) -> Unit,
    repeatPasswordChanged: (String) -> Unit,
    onResetPassword: () -> Unit,
    navigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val password by passwordState.collectAsState()
    val repeat by repeatPasswordState.collectAsState()
    val reset by resetPasswordState.collectAsState()
    val focusManager = LocalFocusManager.current
    val repeatFocus = remember { FocusRequester() }
    val isLoading = reset is ResultData.Loading || reset is ResultData.InProgress
    val canReset = password.isNotEmpty() && password == repeat && !isLoading
    val submit = {
        if (canReset) {
            focusManager.clearFocus()
            onResetPassword()
        }
    }

    AuthStep(
        darkTheme = darkTheme,
        modifier = modifier,
        title = WrStrings.resetPassword(),
        back = navigateBack,
        content = {
            WrField(label = WrStrings.newPassword()) {
                WrTextField(
                    value = password,
                    onValueChange = passwordChanged,
                    placeholder = WrStrings.newPassword(),
                    isPassword = true,
                    onImeAction = { repeatFocus.requestFocus() },
                    modifier = Modifier.testTag("onboarding.newPassword")
                )
            }
            WrField(label = WrStrings.repeatPassword()) {
                WrTextField(
                    value = repeat,
                    onValueChange = repeatPasswordChanged,
                    placeholder = WrStrings.repeatPassword(),
                    isPassword = true,
                    isError = repeat.isNotEmpty() && repeat != password,
                    imeAction = ImeAction.Done,
                    onImeAction = submit,
                    modifier = Modifier.focusRequester(repeatFocus).testTag("onboarding.repeatPassword")
                )
            }
            (reset as? ResultData.Error)?.let { error ->
                WrErrorText(error.exception?.message ?: WrStrings.unknownError())
            }
        },
        footer = {
            WrButton(
                text = WrStrings.onboardingResetPasswordAction(),
                onClick = submit,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canReset || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("onboarding.resetPassword")
            )
        }
    )
}
