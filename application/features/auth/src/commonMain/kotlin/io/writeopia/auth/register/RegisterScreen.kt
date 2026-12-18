package io.writeopia.auth.register

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withLink
import io.writeopia.auth.ui.AuthStepScreen
import io.writeopia.auth.ui.FieldHint
import io.writeopia.auth.ui.backUnlessWeb
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.feedback.WrSpinner
import io.writeopia.designsystem.forms.WrCheckbox
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.auth.utils.PasswordValidationResult
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing

/**
 * Sign up, step 3: the account details for the email verified before. The account comes with
 * a team workspace.
 */
@Composable
fun RegisterScreen(
    modifier: Modifier = Modifier,
    nameState: StateFlow<String>,
    usernameState: StateFlow<String>,
    emailState: StateFlow<String>,
    companyState: StateFlow<String>,
    passwordState: StateFlow<String>,
    registerState: StateFlow<ResultData<Boolean>>,
    usernameAvailabilityState: StateFlow<UsernameAvailability>,
    passwordValidationState: StateFlow<PasswordValidationResult>,
    canRegisterState: StateFlow<Boolean>,
    termsAcceptedState: StateFlow<Boolean>,
    legalDocumentState: StateFlow<LegalDocumentState>,
    nameChanged: (String) -> Unit,
    usernameChanged: (String) -> Unit,
    companyChanged: (String) -> Unit,
    passwordChanged: (String) -> Unit,
    termsAcceptedChanged: (Boolean) -> Unit,
    onOpenLegalDocument: (type: String) -> Unit,
    onCloseLegalDocument: () -> Unit,
    onRegisterRequest: () -> Unit,
    onRegisterSuccess: () -> Unit,
    navigateBack: () -> Unit,
) {
    val name by nameState.collectAsState()
    val username by usernameState.collectAsState()
    val usernameAvailability by usernameAvailabilityState.collectAsState()
    val company by companyState.collectAsState()
    val email by emailState.collectAsState()
    val password by passwordState.collectAsState()
    val passwordValidation by passwordValidationState.collectAsState()
    val canRegister by canRegisterState.collectAsState()
    val termsAccepted by termsAcceptedState.collectAsState()
    val register by registerState.collectAsState()
    val legalDocument by legalDocumentState.collectAsState()
    val isLoading = register is ResultData.Loading || register is ResultData.InProgress

    val registerNow = register
    if (registerNow is ResultData.Complete && registerNow.data) {
        LaunchedEffect("navigation") { onRegisterSuccess() }
    }

    LegalDocumentDialog(state = legalDocument, onRetry = onOpenLegalDocument, onDismiss = onCloseLegalDocument)

    val usernameHint = when {
        usernameAvailability == UsernameAvailability.TAKEN -> WrStrings.obUsernameTaken()
        username.isNotEmpty() && !RegisterViewModel.isValidUsername(username) -> WrStrings.obUsernameRules()
        else -> null
    }
    val workspaceHint = if (company.isNotEmpty() && !RegisterViewModel.isValidWorkspaceName(company)) {
        WrStrings.obWorkspaceNameRules()
    } else {
        null
    }

    AuthStepScreen(
        modifier = modifier,
        title = WrStrings.createYourAccount(),
        subtitle = WrStrings.obRegisterDetailsSubtitle(email),
        back = backUnlessWeb(WrStrings.obBack(), navigateBack),
        footer = {
            WrButton(
                text = WrStrings.createAccount(),
                onClick = onRegisterRequest,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canRegister || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("Register.submit")
            )
        }
    ) {
        WrField(label = WrStrings.name()) {
            WrTextField(
                value = name,
                onValueChange = nameChanged,
                placeholder = WrStrings.name(),
                leadingIcon = WrIcons.person,
                modifier = Modifier.testTag("Register.name")
            )
        }

        WrField(label = WrStrings.username()) {
            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s50)) {
                WrTextField(
                    value = username,
                    onValueChange = usernameChanged,
                    placeholder = WrStrings.username(),
                    leadingIcon = WrIcons.atSign,
                    keyboardType = KeyboardType.Email,
                    isError = usernameAvailability == UsernameAvailability.TAKEN,
                    trailing = if (usernameAvailability == UsernameAvailability.CHECKING) {
                        { WrSpinner(modifier = Modifier.padding(end = WrSpacing.s150)) }
                    } else {
                        null
                    },
                    modifier = Modifier.testTag("Register.username")
                )
                FieldHint(usernameHint)
            }
        }

        WrField(label = WrStrings.obTeamWorkspaceName()) {
            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s50)) {
                WrTextField(
                    value = company,
                    onValueChange = companyChanged,
                    placeholder = WrStrings.obTeamWorkspaceName(),
                    leadingIcon = WrIcons.group,
                    modifier = Modifier.testTag("Register.workspace")
                )
                FieldHint(workspaceHint)
            }
        }

        WrField(label = WrStrings.password()) {
            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
                WrTextField(
                    value = password,
                    onValueChange = passwordChanged,
                    placeholder = WrStrings.password(),
                    leadingIcon = WrIcons.lock,
                    isPassword = true,
                    imeAction = ImeAction.Done,
                    onImeAction = { if (canRegister && !isLoading) onRegisterRequest() },
                    modifier = Modifier.testTag("Register.password")
                )
                PasswordStrengthIndicator(validationResult = passwordValidation)
            }
        }

        TermsAgreement(
            accepted = termsAccepted,
            enabled = !isLoading,
            onAcceptedChanged = termsAcceptedChanged,
            onOpenLegalDocument = onOpenLegalDocument
        )

        WrErrorText(if (register is ResultData.Error) WrStrings.registrationFailed() else null)
    }
}

/**
 * "I agree to the Terms of Service and the Privacy Policy", both names opening the document.
 */
@Composable
internal fun TermsAgreement(
    accepted: Boolean,
    onAcceptedChanged: (Boolean) -> Unit,
    onOpenLegalDocument: (type: String) -> Unit,
    enabled: Boolean = true,
) {
    val linkStyle = TextLinkStyles(SpanStyle(color = WriteopiaTheme.palette.textLink))
    val prefix = WrStrings.termsAgreePrefix()
    val terms = WrStrings.termsOfService()
    val and = WrStrings.termsAgreeAnd()
    val privacy = WrStrings.privacyPolicy()

    val text = buildAnnotatedString {
        append("$prefix ")
        withLink(LinkAnnotation.Clickable("terms", linkStyle) { onOpenLegalDocument(LEGAL_TERMS) }) {
            append(terms)
        }
        // "l'" in Italian is glued to the word after it.
        append(if (and.endsWith("'")) " $and" else " $and ")
        withLink(LinkAnnotation.Clickable("privacy", linkStyle) { onOpenLegalDocument(LEGAL_PRIVACY) }) {
            append(privacy)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = WrSpacing.s50),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The 48 dp target reaches past the 18 dp box: pulled back so the box lines up.
        WrCheckbox(
            checked = accepted,
            onCheckedChange = onAcceptedChanged,
            enabled = enabled,
            modifier = Modifier.padding(end = WrSpacing.s50).testTag("Register.terms")
        )
        Text(text = text, style = WrTypography.bodySmall, color = WriteopiaTheme.palette.textSecondary)
    }
}
