package io.writeopia.auth.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import io.writeopia.auth.register.TermsAgreement
import io.writeopia.auth.ui.FieldHint
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.cards.wrElevation
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings

/** The first sign in of a Google account: the username and the Terms, like the native apps' sheet. */
@Composable
internal fun GoogleSignUpDialog(
    state: GoogleSignUpState,
    onUsernameChanged: (String) -> Unit,
    onTermsAcceptedChanged: (Boolean) -> Unit,
    onOpenLegalDocument: (type: String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!state.inProgress) onDismiss() }) {
        val shape = RoundedCornerShape(WrTheme.radius.xl)

        Column(
            modifier = Modifier
                .widthIn(max = WrTheme.size.dialogMd)
                .fillMaxWidth()
                .wrElevation(shape, raised = false)
                .background(WrTheme.colors.bgRaised, shape)
                .verticalScroll(rememberScrollState())
                .padding(WrTheme.space.s300),
            verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)
        ) {
            WrBrandMark(modifier = Modifier.padding(bottom = WrTheme.space.s50))

            Column(
                modifier = Modifier.padding(bottom = WrTheme.space.s100),
                verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
            ) {
                WrTitleBlock(
                    title = WrStrings.googleSignUpTitle(),
                    eyebrow = WrStrings.obOpenSpace(),
                    eyebrowColor = WrTheme.colors.accent
                )
                Text(
                    WrStrings.googleSignUpMessage(state.email),
                    style = WrTheme.type.bodyMedium,
                    color = WrTheme.colors.textSecondary
                )
            }

            WrField(label = WrStrings.username()) {
                Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)) {
                    WrTextField(
                        value = state.username,
                        onValueChange = onUsernameChanged,
                        placeholder = WrStrings.username(),
                        leadingIcon = WrIcons.atSign,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                        isError = state.error == GoogleSignUpError.USERNAME_TAKEN,
                        modifier = Modifier.testTag("GoogleSignUp.username"),
                    )
                    FieldHint(if (state.error == GoogleSignUpError.USERNAME_TAKEN) WrStrings.obUsernameTaken() else null)
                }
            }

            TermsAgreement(
                accepted = state.termsAccepted,
                enabled = !state.inProgress,
                onAcceptedChanged = onTermsAcceptedChanged,
                onOpenLegalDocument = onOpenLegalDocument,
            )

            WrErrorText(if (state.error == GoogleSignUpError.FAILED) WrStrings.registrationFailed() else null)

            Column(
                modifier = Modifier.padding(top = WrTheme.space.s100),
                verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
            ) {
                WrButton(
                    text = WrStrings.createAccount(),
                    onClick = onConfirm,
                    kind = WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    enabled = state.canCreate || state.inProgress,
                    isLoading = state.inProgress,
                    modifier = Modifier.testTag("GoogleSignUp.create"),
                )
                WrButton(
                    text = WrStrings.cancel(),
                    onClick = onDismiss,
                    kind = WrButtonKind.GHOST,
                    fillsWidth = true,
                    enabled = !state.inProgress,
                )
            }
        }
    }
}
