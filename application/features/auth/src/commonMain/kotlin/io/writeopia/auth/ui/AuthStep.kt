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
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.buttons.WrTextLink
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.layout.WrBack
import io.writeopia.designsystem.layout.WrOnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.model.ColorThemeOption
import io.writeopia.model.isDarkTheme
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme

/** The width of a form step's card on a large screen (sign in, sign up). */
internal val FormWidth = WrTheme.size.formWidth

/**
 * The themes of an onboarding screen: the design system's [WrTheme] for what it draws, and
 * the app's theme around it for the Material dialogs it opens.
 */
@Composable
internal fun OnboardingTheme(colorTheme: ColorThemeOption?, content: @Composable () -> Unit) {
    val dark = colorTheme.isDarkTheme()
    WriteopiaTheme(darkTheme = dark) {
        WrTheme(darkTheme = dark, content = content)
    }
}

/**
 * A way back, except on the web: the browser's own back button is the way there, as before.
 */
@Composable
internal fun backUnlessWeb(title: String, onClick: () -> Unit): WrBack? =
    if (LocalPlatform.current == PlatformType.WEB) null else WrBack(title, onClick)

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
    back: WrBack? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    WrOnboardingScreen(modifier = modifier, width = FormWidth, back = back, footer = footer) {
        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)) {
            WrBrandMark(modifier = Modifier.padding(bottom = WrTheme.space.s50))

            Column(
                modifier = Modifier.padding(bottom = WrTheme.space.s100),
                verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
            ) {
                WrTitleBlock(title = title, eyebrow = eyebrow, eyebrowColor = WrTheme.colors.accent)
                if (subtitle != null) {
                    Text(subtitle, style = WrTheme.type.bodyMedium, color = WrTheme.colors.textSecondary)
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
            style = WrTheme.type.labelSmall,
            color = WrTheme.colors.textSecondary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
    } else {
        WrTextLink(WrStrings.obResendCode(), onClick = onResend, style = WrTheme.type.labelSmall, enabled = enabled)
    }
}

/** A short note under a field (a taken username, a name too short), in the warning color. */
@Composable
internal fun FieldHint(text: String?) {
    if (text != null) {
        Text(text, style = WrTheme.type.bodySmall, color = WrTheme.colors.warning)
    }
}

/** A quiet note under a form (a new code was sent). */
@Composable
internal fun InfoText(text: String?) {
    if (text != null) {
        Text(text, style = WrTheme.type.bodySmall, color = WrTheme.colors.textTertiary)
    }
}
