package io.writeopia.auth.email

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.writeopia.auth.ui.AuthStepScreen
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

/** Sign up, step 1: the email, to which a code is sent before anything else is asked. */
@Composable
fun RegisterEmailScreen(
    modifier: Modifier = Modifier,
    emailState: StateFlow<String>,
    sendCodeState: StateFlow<ResultData<Boolean>>,
    canSendCodeState: StateFlow<Boolean>,
    emailChanged: (String) -> Unit,
    onSendCode: () -> Unit,
    navigateBack: () -> Unit,
) {
    val email by emailState.collectAsState()
    val sendCode by sendCodeState.collectAsState()
    val canSendCode by canSendCodeState.collectAsState()
    val isLoading = sendCode is ResultData.Loading

    AuthStepScreen(
        modifier = modifier,
        title = WrStrings.createYourAccount(),
        subtitle = WrStrings.obRegisterEmailSubtitle(),
        back = backUnlessWeb(WrStrings.obBack(), navigateBack),
        footer = {
            WrButton(
                text = WrStrings.obSendCode(),
                onClick = onSendCode,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canSendCode || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("Register.sendCode")
            )
        }
    ) {
        WrField(label = WrStrings.email()) {
            WrTextField(
                value = email,
                onValueChange = emailChanged,
                placeholder = WrStrings.email(),
                leadingIcon = WrIcons.mail,
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Send,
                onImeAction = { if (canSendCode) onSendCode() },
                modifier = Modifier.testTag("Register.email")
            )
        }

        WrErrorText(if (sendCode is ResultData.Error) WrStrings.verificationCodeFailed() else null)
    }
}
