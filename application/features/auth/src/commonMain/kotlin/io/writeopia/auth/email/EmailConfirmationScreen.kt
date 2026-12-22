package io.writeopia.auth.email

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
import io.writeopia.auth.ui.InfoText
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

/**
 * A code sent by email: the confirmation of an account that wasn't confirmed, or step 2 of sign
 * up ([title], [subtitle], [codeLabel], [confirmLabel] and [backLabel] say which).
 */
@Composable
fun EmailConfirmationScreen(
    modifier: Modifier = Modifier,
    emailState: StateFlow<String>,
    codeState: StateFlow<String>,
    confirmState: StateFlow<ResultData<Boolean>>,
    resendState: StateFlow<ResultData<Boolean>>,
    resendCooldownSeconds: StateFlow<Int>,
    codeChanged: (String) -> Unit,
    onConfirm: () -> Unit,
    onResend: () -> Unit,
    navigateBack: () -> Unit,
    title: @Composable () -> String = { WrStrings.obConfirmYourEmail() },
    subtitle: @Composable (email: String) -> String = { email -> WrStrings.obConfirmEmailSubtitle(email) },
    confirmLabel: @Composable () -> String = { WrStrings.confirm() },
    codeLabel: @Composable () -> String = { WrStrings.obConfirmationCode() },
    backLabel: @Composable () -> String = { WrStrings.obBackToSignIn() },
) {
    val email by emailState.collectAsState()
    val code by codeState.collectAsState()
    val confirm by confirmState.collectAsState()
    val resend by resendState.collectAsState()
    val cooldown by resendCooldownSeconds.collectAsState()
    val isLoading = confirm is ResultData.Loading || confirm is ResultData.InProgress
    val canConfirm = code.length == CODE_LENGTH && !isLoading

    // What the person did last speaks: a new code asked for after a wrong one replaces its error
    // with the outcome of the resend, and checking a code again replaces the resend's.
    var resentLast by remember { mutableStateOf(false) }
    val error = if (resentLast) {
        WrStrings.verificationCodeFailed().takeIf { resend is ResultData.Error }
    } else {
        WrStrings.invalidCode().takeIf { confirm is ResultData.Error }
    }
    val confirmCode = {
        resentLast = false
        onConfirm()
    }

    AuthStepScreen(
        modifier = modifier,
        title = title(),
        subtitle = subtitle(email),
        back = backUnlessWeb(backLabel(), navigateBack),
        footer = {
            WrButton(
                text = confirmLabel(),
                onClick = confirmCode,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canConfirm || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("EmailCode.confirm")
            )
        }
    ) {
        WrField(
            label = codeLabel(),
            trailing = {
                ResendCode(
                    cooldownSeconds = cooldown,
                    onResend = {
                        resentLast = true
                        onResend()
                    },
                    enabled = resend !is ResultData.Loading
                )
            }
        ) {
            WrTextField(
                value = code,
                onValueChange = codeChanged,
                placeholder = codeLabel(),
                leadingIcon = WrIcons.hash,
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
                onImeAction = { if (canConfirm) confirmCode() },
                modifier = Modifier.testTag("EmailCode.code")
            )
        }

        WrErrorText(error)

        InfoText(if (resentLast && resend is ResultData.Complete) WrStrings.obNewCodeSent(email) else null)
    }
}
