package io.writeopia.auth.forgotpassword

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import io.writeopia.auth.register.PasswordStrengthIndicator
import io.writeopia.auth.ui.AuthStepScreen
import io.writeopia.auth.ui.backUnlessWeb
import io.writeopia.auth.utils.PasswordStrength
import io.writeopia.auth.utils.PasswordValidator
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrSizes

/**
 * Password recovery, step 3: the new password. Once changed, the screen says so in its own
 * title and the only way on is signing in ([onSignIn]).
 */
@Composable
fun ForgotPasswordNewPasswordScreen(
    modifier: Modifier = Modifier,
    emailState: StateFlow<String>,
    passwordState: StateFlow<String>,
    repeatPasswordState: StateFlow<String>,
    resetPasswordState: StateFlow<ResultData<Boolean>>,
    passwordChanged: (String) -> Unit,
    repeatPasswordChanged: (String) -> Unit,
    onResetPassword: () -> Unit,
    onSignIn: () -> Unit,
    navigateBack: () -> Unit,
) {
    val email by emailState.collectAsState()
    val password by passwordState.collectAsState()
    val repeatPassword by repeatPasswordState.collectAsState()
    val reset by resetPasswordState.collectAsState()
    val isLoading = reset is ResultData.Loading
    val done = reset is ResultData.Complete
    val validation = PasswordValidator.validate(password)
    val passwordsMatch = password == repeatPassword
    val canReset = validation.strength == PasswordStrength.STRONG && passwordsMatch && !isLoading

    AuthStepScreen(
        modifier = modifier,
        title = if (done) WrStrings.obPasswordChanged() else WrStrings.obChooseNewPassword(),
        subtitle = if (done) WrStrings.obPasswordChangedSubtitle() else WrStrings.obForEmail(email),
        back = if (done) null else backUnlessWeb(WrStrings.obBack(), navigateBack),
        footer = {
            if (done) {
                WrButton(
                    text = WrStrings.singIn(),
                    onClick = onSignIn,
                    kind = WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    modifier = Modifier.testTag("Forgot.signIn")
                )
            } else {
                WrButton(
                    text = WrStrings.obResetPassword(),
                    onClick = onResetPassword,
                    kind = WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    enabled = canReset || isLoading,
                    isLoading = isLoading,
                    modifier = Modifier.testTag("Forgot.reset")
                )
            }
        }
    ) {
        if (done) {
            Icon(
                imageVector = WrIcons.circleCheck,
                contentDescription = WrStrings.obPasswordChanged(),
                tint = WriteopiaTheme.palette.success,
                modifier = Modifier.size(WrSizes.controlLg).testTag("Forgot.done")
            )
        } else {
            WrField(label = WrStrings.newPassword()) {
                WrTextField(
                    value = password,
                    onValueChange = passwordChanged,
                    placeholder = WrStrings.newPassword(),
                    leadingIcon = WrIcons.lock,
                    isPassword = true,
                    modifier = Modifier.testTag("Forgot.password")
                )
            }

            PasswordStrengthIndicator(validationResult = validation)

            WrField(label = WrStrings.repeatPassword()) {
                WrTextField(
                    value = repeatPassword,
                    onValueChange = repeatPasswordChanged,
                    placeholder = WrStrings.repeatPassword(),
                    leadingIcon = WrIcons.lock,
                    isPassword = true,
                    imeAction = ImeAction.Done,
                    onImeAction = { if (canReset) onResetPassword() },
                    modifier = Modifier.testTag("Forgot.repeatPassword")
                )
            }

            if (repeatPassword.isNotEmpty() && !passwordsMatch) {
                WrErrorText(WrStrings.obPasswordsDontMatch())
            }

            WrErrorText(
                (reset as? ResultData.Error)?.let { error -> error.exception?.message ?: WrStrings.unknownError() }
            )
        }
    }
}
