package io.writeopia.auth.email

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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

    val error = when {
        confirm is ResultData.Error -> WrStrings.invalidCode()
        resend is ResultData.Error -> WrStrings.verificationCodeFailed()
        else -> null
    }

    AuthStepScreen(
        modifier = modifier,
        title = title(),
        subtitle = subtitle(email),
        back = backUnlessWeb(backLabel(), navigateBack),
        footer = {
            WrButton(
                text = confirmLabel(),
                onClick = onConfirm,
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
                ResendCode(cooldownSeconds = cooldown, onResend = onResend, enabled = resend !is ResultData.Loading)
            }
        ) {
            WrTextField(
                value = code,
                onValueChange = codeChanged,
                placeholder = codeLabel(),
                leadingIcon = WrIcons.hash,
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
                onImeAction = { if (canConfirm) onConfirm() },
                modifier = Modifier.testTag("EmailCode.code")
            )
        }

        WrErrorText(error)

        InfoText(if (resend is ResultData.Complete && error == null) WrStrings.obNewCodeSent(email) else null)
    }
}
