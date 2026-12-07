package io.writeopia.auth.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrErrorText
import io.writeopia.designsystem.components.WrField
import io.writeopia.designsystem.components.WrTextField
import io.writeopia.designsystem.components.WrTextLink
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.designsystem.WrTheme
import kotlinx.coroutines.flow.StateFlow

private const val CODE_LENGTH = 6

/**
 * Asks for an email and sends a code to it: the first step of signing up and of recovering a
 * password. [canSend] says whether the email can be sent (valid and not already sending).
 */
@Composable
fun EmailStepScreen(
    darkTheme: Boolean,
    title: String,
    subtitle: String,
    emailState: StateFlow<String>,
    sendCodeState: StateFlow<ResultData<Boolean>>,
    canSendState: StateFlow<Boolean>?,
    errorMessage: String,
    emailChanged: (String) -> Unit,
    onSendCode: () -> Unit,
    navigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val email by emailState.collectAsState()
    val sendCode by sendCodeState.collectAsState()
    val canSendFlow = canSendState?.collectAsState()
    val focusManager = LocalFocusManager.current
    val isLoading = sendCode is ResultData.Loading || sendCode is ResultData.InProgress
    val canSend = (canSendFlow?.value ?: email.isNotBlank()) && !isLoading
    val send = {
        if (canSend) {
            focusManager.clearFocus()
            onSendCode()
        }
    }

    AuthStep(
        darkTheme = darkTheme,
        modifier = modifier,
        title = title,
        subtitle = subtitle,
        back = navigateBack,
        content = {
            WrField(label = WrStrings.email()) {
                WrTextField(
                    value = email,
                    onValueChange = emailChanged,
                    placeholder = WrStrings.email(),
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Send,
                    onImeAction = send,
                    modifier = Modifier.testTag("onboarding.email")
                )
            }
            if (sendCode is ResultData.Error) {
                WrErrorText(errorMessage)
            }
        },
        footer = {
            WrButton(
                text = WrStrings.onboardingSendCode(),
                onClick = send,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canSend || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("onboarding.email.send")
            )
        }
    )
}

/**
 * Asks for the 6-digit code sent by email: confirming the email of an account, verifying it
 * before signing up, or recovering a password. "Resend code" waits for [resendCooldownSeconds].
 */
@Composable
fun CodeStepScreen(
    darkTheme: Boolean,
    title: String,
    subtitle: @Composable (email: String) -> String,
    fieldLabel: String,
    actionLabel: String,
    emailState: StateFlow<String>,
    codeState: StateFlow<String>,
    verifyState: StateFlow<ResultData<Boolean>>,
    resendState: StateFlow<ResultData<Boolean>>,
    resendCooldownSeconds: StateFlow<Int>,
    codeChanged: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    navigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val email by emailState.collectAsState()
    val code by codeState.collectAsState()
    val verify by verifyState.collectAsState()
    val resend by resendState.collectAsState()
    val cooldown by resendCooldownSeconds.collectAsState()
    val focusManager = LocalFocusManager.current
    val isLoading = verify is ResultData.Loading || verify is ResultData.InProgress
    val canVerify = code.length == CODE_LENGTH && !isLoading
    val submit = {
        if (canVerify) {
            focusManager.clearFocus()
            onVerify()
        }
    }

    AuthStep(
        darkTheme = darkTheme,
        modifier = modifier,
        title = title,
        subtitle = subtitle(email),
        back = navigateBack,
        content = {
            WrField(label = fieldLabel) {
                WrTextField(
                    value = code,
                    onValueChange = { typed -> codeChanged(typed.filter(Char::isDigit).take(CODE_LENGTH)) },
                    placeholder = "000000",
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                    onImeAction = submit,
                    textStyle = WrTheme.type.code.copy(fontSize = 20.sp, lineHeight = 28.sp, letterSpacing = 6.sp),
                    modifier = Modifier.testTag("onboarding.code")
                )
            }
            // Both can show: a failed resend after a wrong code must not hide behind it.
            if (verify is ResultData.Error) WrErrorText(WrStrings.invalidCode())
            if (resend is ResultData.Error) WrErrorText(WrStrings.verificationCodeFailed())
        },
        footer = {
            WrButton(
                text = actionLabel,
                onClick = submit,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canVerify || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("onboarding.code.verify")
            )
            WrTextLink(
                text = if (cooldown > 0) WrStrings.onboardingResendCodeIn(cooldown) else WrStrings.resendCode(),
                onClick = onResend,
                enabled = cooldown == 0 && resend !is ResultData.Loading,
                modifier = Modifier.align(Alignment.CenterHorizontally).testTag("onboarding.code.resend")
            )
        }
    )
}
