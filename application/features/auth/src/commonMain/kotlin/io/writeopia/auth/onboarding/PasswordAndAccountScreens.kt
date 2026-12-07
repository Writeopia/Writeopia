package io.writeopia.auth.onboarding

import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import io.writeopia.auth.register.LEGAL_PRIVACY
import io.writeopia.auth.register.LEGAL_TERMS
import io.writeopia.auth.register.LegalDocumentDialog
import io.writeopia.auth.register.LegalDocumentState
import io.writeopia.auth.register.UsernameAvailability
import io.writeopia.auth.utils.PasswordValidationResult
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrErrorText
import io.writeopia.designsystem.components.WrField
import io.writeopia.designsystem.components.WrSpinner
import io.writeopia.designsystem.components.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.designsystem.WrTheme
import kotlinx.coroutines.flow.StateFlow

/**
 * The last step of signing up, once the email is verified: name, username, team workspace,
 * password and the Terms. The Terms are a checkbox, Material's control for agreeing (the iPhone
 * uses a switch, which iOS has instead).
 */
@Composable
fun RegisterDetailsScreen(
    darkTheme: Boolean,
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
    modifier: Modifier = Modifier,
) {
    val name by nameState.collectAsState()
    val username by usernameState.collectAsState()
    val email by emailState.collectAsState()
    val company by companyState.collectAsState()
    val password by passwordState.collectAsState()
    val register by registerState.collectAsState()
    val availability by usernameAvailabilityState.collectAsState()
    val validation by passwordValidationState.collectAsState()
    val canRegister by canRegisterState.collectAsState()
    val termsAccepted by termsAcceptedState.collectAsState()
    val legalDocument by legalDocumentState.collectAsState()
    val focusManager = LocalFocusManager.current
    val (usernameFocus, companyFocus, passwordFocus) = remember { FocusRequester.createRefs() }
    val isLoading = register is ResultData.Loading || register is ResultData.InProgress

    LaunchedEffect(register) {
        if ((register as? ResultData.Complete)?.data == true) onRegisterSuccess()
    }

    val submit = {
        if (canRegister && !isLoading) {
            focusManager.clearFocus()
            onRegisterRequest()
        }
    }

    AuthStep(
        darkTheme = darkTheme,
        modifier = modifier,
        title = WrStrings.createYourAccount(),
        subtitle = WrStrings.onboardingRegisterDetailsSubtitle(email),
        back = navigateBack,
        content = {
            WrField(label = WrStrings.name()) {
                WrTextField(
                    value = name,
                    onValueChange = nameChanged,
                    placeholder = WrStrings.name(),
                    onImeAction = { usernameFocus.requestFocus() },
                    modifier = Modifier.testTag("onboarding.register.name")
                )
            }
            WrField(label = WrStrings.username()) {
                WrTextField(
                    value = username,
                    onValueChange = usernameChanged,
                    placeholder = WrStrings.username(),
                    isError = availability == UsernameAvailability.TAKEN,
                    onImeAction = { companyFocus.requestFocus() },
                    trailing = if (availability == UsernameAvailability.CHECKING) {
                        { WrSpinner(modifier = Modifier.padding(end = WrTheme.space.s150)) }
                    } else {
                        null
                    },
                    modifier = Modifier.focusRequester(usernameFocus).testTag("onboarding.register.username")
                )
                if (availability == UsernameAvailability.TAKEN) {
                    WrErrorText(WrStrings.usernameTaken())
                }
            }
            WrField(label = WrStrings.onboardingTeamWorkspaceName()) {
                WrTextField(
                    value = company,
                    onValueChange = companyChanged,
                    placeholder = WrStrings.onboardingTeamWorkspaceName(),
                    onImeAction = { passwordFocus.requestFocus() },
                    modifier = Modifier.focusRequester(companyFocus).testTag("onboarding.register.workspace")
                )
            }
            WrField(label = WrStrings.password()) {
                WrTextField(
                    value = password,
                    onValueChange = passwordChanged,
                    placeholder = WrStrings.password(),
                    isPassword = true,
                    imeAction = ImeAction.Done,
                    onImeAction = submit,
                    modifier = Modifier.focusRequester(passwordFocus).testTag("onboarding.register.password")
                )
                if (password.isNotEmpty()) {
                    PasswordRequirements(validation)
                }
            }

            TermsCheckbox(
                accepted = termsAccepted,
                onAcceptedChanged = termsAcceptedChanged,
                onOpenLegalDocument = onOpenLegalDocument,
            )

            if (register is ResultData.Error) {
                WrErrorText(WrStrings.registrationFailed())
            }
        },
        footer = {
            WrButton(
                text = WrStrings.createAccount(),
                onClick = submit,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canRegister || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("onboarding.register.create")
            )
        }
    )

    LegalDocumentDialog(
        state = legalDocument,
        onRetry = onOpenLegalDocument,
        onDismiss = onCloseLegalDocument,
    )
}

/** What the password still needs, as check items that turn green once met. */
@Composable
private fun PasswordRequirements(validation: PasswordValidationResult) {
    Column(
        modifier = Modifier.padding(top = WrTheme.space.s50),
        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)
    ) {
        Requirement(WrStrings.passwordReqMinLength(), validation.hasMinLength)
        Requirement(WrStrings.passwordReqSpecialChar(), validation.hasSpecialChar)
    }
}

@Composable
private fun Requirement(text: String, isMet: Boolean) {
    val color = if (isMet) WrTheme.colors.success else WrTheme.colors.textTertiary
    val state = if (isMet) WrStrings.onboardingRequirementMet() else WrStrings.onboardingRequirementNotMet()
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
    ) {
        Icon(
            imageVector = if (isMet) WrIcons.check else WrIcons.close,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(14.dp)
        )
        Text(text, style = WrTheme.type.bodySmall, color = color)
    }
}

/** "I agree to the Terms of Service and the Privacy Policy", both names opening the document. */
@Composable
internal fun TermsCheckbox(
    accepted: Boolean,
    onAcceptedChanged: (Boolean) -> Unit,
    onOpenLegalDocument: (type: String) -> Unit,
) {
    val linkStyle = TextLinkStyles(SpanStyle(color = WrTheme.colors.textLink, fontWeight = FontWeight.Medium))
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
        modifier = Modifier.fillMaxWidth().testTag("onboarding.register.terms"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = accepted,
            onCheckedChange = onAcceptedChanged,
            // The box lines up with the fields; its touch target spills into the margin.
            modifier = Modifier
                // The agreement is its label; the two links in the text stay their own targets.
                .semantics { contentDescription = text.text }
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val inset = ((placeable.width - 18.dp.roundToPx()) / 2).coerceAtLeast(0)
                    layout(placeable.width - inset, placeable.height) { placeable.place(-inset, 0) }
                },
            colors = CheckboxDefaults.colors(
                checkedColor = WrTheme.colors.accent,
                uncheckedColor = WrTheme.colors.borderStrong,
                checkmarkColor = WrTheme.colors.textOnAccent,
            )
        )
        Text(text = text, style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
    }
}

/** The new password of a recovered account, typed twice. */
@Composable
fun NewPasswordScreen(
    darkTheme: Boolean,
    passwordState: StateFlow<String>,
    repeatPasswordState: StateFlow<String>,
    resetPasswordState: StateFlow<ResultData<Boolean>>,
    passwordChanged: (String) -> Unit,
    repeatPasswordChanged: (String) -> Unit,
    onResetPassword: () -> Unit,
    navigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val password by passwordState.collectAsState()
    val repeat by repeatPasswordState.collectAsState()
    val reset by resetPasswordState.collectAsState()
    val focusManager = LocalFocusManager.current
    val repeatFocus = remember { FocusRequester() }
    val isLoading = reset is ResultData.Loading || reset is ResultData.InProgress
    val canReset = password.isNotEmpty() && password == repeat && !isLoading
    val submit = {
        if (canReset) {
            focusManager.clearFocus()
            onResetPassword()
        }
    }

    AuthStep(
        darkTheme = darkTheme,
        modifier = modifier,
        title = WrStrings.resetPassword(),
        back = navigateBack,
        content = {
            WrField(label = WrStrings.newPassword()) {
                WrTextField(
                    value = password,
                    onValueChange = passwordChanged,
                    placeholder = WrStrings.newPassword(),
                    isPassword = true,
                    onImeAction = { repeatFocus.requestFocus() },
                    modifier = Modifier.testTag("onboarding.newPassword")
                )
            }
            WrField(label = WrStrings.repeatPassword()) {
                WrTextField(
                    value = repeat,
                    onValueChange = repeatPasswordChanged,
                    placeholder = WrStrings.repeatPassword(),
                    isPassword = true,
                    isError = repeat.isNotEmpty() && repeat != password,
                    imeAction = ImeAction.Done,
                    onImeAction = submit,
                    modifier = Modifier.focusRequester(repeatFocus).testTag("onboarding.repeatPassword")
                )
            }
            (reset as? ResultData.Error)?.let { error ->
                WrErrorText(error.exception?.message ?: WrStrings.unknownError())
            }
        },
        footer = {
            WrButton(
                text = WrStrings.onboardingResetPasswordAction(),
                onClick = submit,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = canReset || isLoading,
                isLoading = isLoading,
                modifier = Modifier.testTag("onboarding.resetPassword")
            )
        }
    )
}
