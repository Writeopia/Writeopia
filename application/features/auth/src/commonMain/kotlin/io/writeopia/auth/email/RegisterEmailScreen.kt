package io.writeopia.auth.email

import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import io.writeopia.auth.onboarding.AuthStep
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrErrorText
import io.writeopia.designsystem.components.WrField
import io.writeopia.designsystem.components.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.StateFlow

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
