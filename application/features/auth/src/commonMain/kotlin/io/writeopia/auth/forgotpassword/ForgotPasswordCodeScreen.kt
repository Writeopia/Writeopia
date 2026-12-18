package io.writeopia.auth.forgotpassword

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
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

    // What the person did last speaks: a new code asked for after a wrong one replaces its error
    // with the outcome of the resend, and checking a code again replaces the resend's.
    var resentLast by remember { mutableStateOf(false) }
    val error = if (resentLast) {
        WrStrings.verificationCodeFailed().takeIf { sendCode is ResultData.Error }
    } else {
        WrStrings.invalidCode().takeIf { verify is ResultData.Error }
    }
    val verifyCode = {
        resentLast = false
        onVerifyCode()
    }

    AuthStepScreen(
        modifier = modifier,
        title = WrStrings.obCheckYourInbox(),
        subtitle = WrStrings.obResetCodeSubtitle(email),
        back = backUnlessWeb(WrStrings.obBack(), navigateBack),
        footer = {
            WrButton(
                text = WrStrings.obVerifyCode(),
                onClick = verifyCode,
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
                ResendCode(
                    cooldownSeconds = cooldown,
                    onResend = {
                        resentLast = true
                        onResendCode()
                    },
                    enabled = sendCode !is ResultData.Loading
                )
            }
        ) {
            WrTextField(
                value = code,
                onValueChange = codeChanged,
                placeholder = WrStrings.obCode(),
                leadingIcon = WrIcons.hash,
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
                onImeAction = { if (canVerify) verifyCode() },
                modifier = Modifier.testTag("Forgot.code")
            )
        }

        WrErrorText(error)
    }
}
