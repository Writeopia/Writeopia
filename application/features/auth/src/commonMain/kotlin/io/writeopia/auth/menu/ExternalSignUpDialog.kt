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
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.cards.wrElevation
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/** The first sign in with Google or Apple: the username and the Terms, like the native apps' sheet. */
@Composable
internal fun ExternalSignUpDialog(
    state: ExternalSignUpState,
    onUsernameChanged: (String) -> Unit,
    onTermsAcceptedChanged: (Boolean) -> Unit,
    onOpenLegalDocument: (type: String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!state.inProgress) onDismiss() }) {
        val shape = RoundedCornerShape(WrRadii.xl)

        Column(
            modifier = Modifier
                .widthIn(max = WrSizes.dialogMd)
                .fillMaxWidth()
                .wrElevation(shape, raised = false)
                .background(WriteopiaTheme.palette.bgRaised, shape)
                .verticalScroll(rememberScrollState())
                .padding(WrSpacing.s300),
            verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)
        ) {
            WrBrandMark(modifier = Modifier.padding(bottom = WrSpacing.s50))

            Column(
                modifier = Modifier.padding(bottom = WrSpacing.s100),
                verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
            ) {
                WrTitleBlock(
                    title = WrStrings.googleSignUpTitle(),
                    eyebrow = WrStrings.obOpenSpace(),
                    eyebrowColor = WriteopiaTheme.palette.accent
                )
                Text(
                    WrStrings.googleSignUpMessage(state.email),
                    style = WrTypography.bodyMedium,
                    color = WriteopiaTheme.palette.textSecondary
                )
            }

            WrField(label = WrStrings.username()) {
                Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s50)) {
                    WrTextField(
                        value = state.username,
                        onValueChange = onUsernameChanged,
                        placeholder = WrStrings.username(),
                        leadingIcon = WrIcons.atSign,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                        isError = state.error == ExternalSignUpError.USERNAME_TAKEN,
                        modifier = Modifier.testTag("ExternalSignUp.username"),
                    )
                    FieldHint(if (state.error == ExternalSignUpError.USERNAME_TAKEN) WrStrings.obUsernameTaken() else null)
                }
            }

            TermsAgreement(
                accepted = state.termsAccepted,
                enabled = !state.inProgress,
                onAcceptedChanged = onTermsAcceptedChanged,
                onOpenLegalDocument = onOpenLegalDocument,
            )

            WrErrorText(if (state.error == ExternalSignUpError.FAILED) WrStrings.registrationFailed() else null)

            Column(
                modifier = Modifier.padding(top = WrSpacing.s100),
                verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
            ) {
                WrButton(
                    text = WrStrings.createAccount(),
                    onClick = onConfirm,
                    kind = WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    enabled = state.canCreate || state.inProgress,
                    isLoading = state.inProgress,
                    modifier = Modifier.testTag("ExternalSignUp.create"),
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
