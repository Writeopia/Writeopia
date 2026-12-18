package io.writeopia.auth.forgotpassword

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.writeopia.auth.ui.AuthStepScreen
import io.writeopia.auth.ui.ResendCode
import io.writeopia.auth.ui.backUnlessWeb
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.StateFlow

private const val CODE_LENGTH = 6

/** Password recovery, step 2: the code sent by email. */
@Composable
fun ForgotPasswordCodeScreen(
    modifier: Modifier = Modifier,
    emailState: StateFlow<String>,
    codeState: StateFlow<String>,
    verifyCodeState: StateFlow<ResultData<Boolean>>,
    sendCodeState: StateFlow<ResultData<Boolean>>,
    resendCooldownSeconds: StateFlow<Int>,
    codeChanged: (String) -> Unit,
    onVerifyCode: () -> Unit,
    onResendCode: () -> Unit,
    navigateBack: () -> Unit,
) {
    val email by emailState.collectAsState()
    val code by codeState.collectAsState()
    val verify by verifyCodeState.collectAsState()
    val sendCode by sendCodeState.collectAsState()
    val cooldown by resendCooldownSeconds.collectAsState()
    val isLoading = verify is ResultData.Loading
    val canVerify = code.length == CODE_LENGTH && !isLoading

    val error = when {
        verify is ResultData.Error -> WrStrings.invalidCode()
        sendCode is ResultData.Error -> WrStrings.verificationCodeFailed()
        else -> null
    }

    AuthStepScreen(
        modifier = modifier,
        title = WrStrings.obCheckYourInbox(),
        subtitle = WrStrings.obResetCodeSubtitle(email),
        back = backUnlessWeb(WrStrings.obBack(), navigateBack),
        footer = {
            WrButton(
                text = WrStrings.obVerifyCode(),
                onClick = onVerifyCode,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canVerify || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("Forgot.verifyCode")
            )
        }
    ) {
        WrField(
            label = WrStrings.obCode(),
            trailing = {
                ResendCode(cooldownSeconds = cooldown, onResend = onResendCode, enabled = sendCode !is ResultData.Loading)
            }
        ) {
            WrTextField(
                value = code,
                onValueChange = codeChanged,
                placeholder = WrStrings.obCode(),
                leadingIcon = WrIcons.hash,
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
                onImeAction = { if (canVerify) onVerifyCode() },
                modifier = Modifier.testTag("Forgot.code")
            )
        }

        WrErrorText(error)
    }
}
