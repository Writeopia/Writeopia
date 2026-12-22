package io.writeopia.auth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.designsystem.buttons.WrTextLink
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrSizes

/** The width of a form step's card on a large screen (sign in, sign up). */
internal val FormWidth = WrSizes.formWidth

/**
 * A way back, except on the web: the browser's own back button is the way there, as before.
 */
@Composable
internal fun backUnlessWeb(title: String, onClick: () -> Unit): OnboardingBack? =
    if (LocalPlatform.current == PlatformType.WEB) null else OnboardingBack(title, onClick)

/**
 * One step of the open space (sign in, sign up, password recovery, email confirmation), like
 * the native apps' `AuthStepScreen`: the mark, an eyebrow, a title and a subtitle, then the
 * fields. The main action goes in [footer].
 */
@Composable
internal fun AuthStepScreen(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String = WrStrings.obOpenSpace(),
    subtitle: String? = null,
    back: OnboardingBack? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    OnboardingScreen(modifier = modifier, width = FormWidth, back = back, footer = footer) {
        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)) {
            WrBrandMark(modifier = Modifier.padding(bottom = WrSpacing.s50))

            Column(
                modifier = Modifier.padding(bottom = WrSpacing.s100),
                verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
            ) {
                WrTitleBlock(title = title, eyebrow = eyebrow, eyebrowColor = WriteopiaTheme.palette.accent)
                if (subtitle != null) {
                    Text(subtitle, style = WrTypography.bodyMedium, color = WriteopiaTheme.palette.textSecondary)
                }
            }

            content()
        }
    }
}

/** "Resend code", counting down after each send. While counting it is plain text. */
@Composable
internal fun ResendCode(cooldownSeconds: Int, onResend: () -> Unit, enabled: Boolean = true) {
    if (cooldownSeconds > 0) {
        Text(
            WrStrings.obResendCodeIn(cooldownSeconds),
            style = WrTypography.labelSmall,
            color = WriteopiaTheme.palette.textSecondary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    } else {
        WrTextLink(WrStrings.obResendCode(), onClick = onResend, style = WrTypography.labelSmall, enabled = enabled)
    }
}

/** A short note under a field (a taken username, a name too short), in the warning color. */
@Composable
internal fun FieldHint(text: String?) {
    if (text != null) {
        Text(text, style = WrTypography.bodySmall, color = WriteopiaTheme.palette.warning)
    }
}

/** A quiet note under a form (a new code was sent). */
@Composable
internal fun InfoText(text: String?) {
    if (text != null) {
        Text(text, style = WrTypography.bodySmall, color = WriteopiaTheme.palette.textTertiary)
    }
}
