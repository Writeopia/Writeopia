package io.writeopia.auth.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.writeopia.commonui.v4.WrV4BrandMark
import io.writeopia.commonui.v4.WrV4OnboardingScreen
import io.writeopia.commonui.v4.WrV4TitleBlock
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.resources.WrStrings
import io.writeopia.theme.v4.WrV4
import io.writeopia.theme.v4.WrV4Theme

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
    width: androidx.compose.ui.unit.Dp = WrV4.size.formWidth,
    content: @Composable ColumnScope.() -> Unit,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    WrV4Theme(darkTheme = darkTheme) {
        WrV4OnboardingScreen(
            modifier = modifier,
            // The web has the browser's back, and the sign in is where it starts.
            back = back.takeUnless { LocalPlatform.current == PlatformType.WEB },
            backDescription = WrStrings.back(),
            width = width,
            content = {
                WrV4BrandMark()
                Spacer(Modifier.height(WrV4.space.s200 + WrV4.space.s50))
                WrV4TitleBlock(
                    eyebrow = eyebrow,
                    title = title,
                    subtitle = subtitle,
                    eyebrowColor = WrV4.colors.accent,
                )
                Spacer(Modifier.height(WrV4.space.s300))
                Column(verticalArrangement = Arrangement.spacedBy(WrV4.space.s200)) {
                    content()
                }
            },
            footer = footer,
        )
    }
}
