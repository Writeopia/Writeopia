package io.writeopia.auth.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.writeopia.designsystem.components.WrBrandMark
import io.writeopia.designsystem.components.WrTitleBlock
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.resources.WrStrings
import io.writeopia.designsystem.WrTheme

/**
 * One step of the open space (sign in, sign up, password recovery, email confirmation), in the
 * look of "Welcome back": the mark, an eyebrow, a title and a subtitle, then the fields. The main
 * action goes in [footer]. [back] null: no way back from the bar (a step that is over); the
 * system back still pops the screen.
 */
@Composable
internal fun AuthStep(
    darkTheme: Boolean,
    title: String,
    back: (() -> Unit)?,
    modifier: Modifier = Modifier,
    eyebrow: String = WrStrings.onboardingOpenSpace(),
    subtitle: String? = null,
    width: androidx.compose.ui.unit.Dp = WrTheme.size.formWidth,
    content: @Composable ColumnScope.() -> Unit,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    WrTheme(darkTheme = darkTheme) {
        OnboardingFrame(
            modifier = modifier,
            // The web has the browser's back, and the sign in is where it starts.
            back = back.takeUnless { LocalPlatform.current == PlatformType.WEB },
            backDescription = WrStrings.back(),
            width = width,
            content = {
                WrBrandMark()
                Spacer(Modifier.height(WrTheme.space.s200 + WrTheme.space.s50))
                WrTitleBlock(
                    eyebrow = eyebrow,
                    title = title,
                    subtitle = subtitle,
                    eyebrowColor = WrTheme.colors.accent,
                )
                Spacer(Modifier.height(WrTheme.space.s300))
                Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)) {
                    content()
                }
            },
            footer = footer,
        )
    }
}
