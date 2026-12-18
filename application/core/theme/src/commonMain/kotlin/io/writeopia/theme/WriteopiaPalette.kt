package io.writeopia.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import io.writeopia.theme.tokens.WrColorScheme
import io.writeopia.theme.tokens.WrColors

/**
 * The colors of the design system (`io.writeopia.designsystem`), by role: `bg/raised` is
 * `WriteopiaTheme.palette.bgRaised`. Part of [WriteopiaTheme], so the app has one theme: the
 * neutral and status colors come from the design tokens ([WrColors]), the page background is the
 * app's, and the accent roles follow the accent the person chose.
 */
@Immutable
class WriteopiaPalette internal constructor(
    scheme: WrColorScheme,
    val isDark: Boolean,
    bgApp: Color,
    accent: Color,
    textOnAccent: Color,
) {
    val bgApp = bgApp
    val bgCanvas = Color(scheme.bgCanvas)
    val bgSubtle = Color(scheme.bgSubtle)
    val bgSunken = Color(scheme.bgSunken)
    val bgRaised = Color(scheme.bgRaised)
    val bgHover = Color(scheme.bgHover)
    val bgPressed = Color(scheme.bgPressed)
    val bgSelected = Color(scheme.bgSelected)
    val bgInverse = Color(scheme.bgInverse)
    val textPrimary = Color(scheme.textPrimary)
    val textSecondary = Color(scheme.textSecondary)
    val textTertiary = Color(scheme.textTertiary)
    val textDisabled = Color(scheme.textDisabled)
    val textInverse = Color(scheme.textInverse)
    val iconPrimary = Color(scheme.iconPrimary)
    val iconSecondary = Color(scheme.iconSecondary)
    val iconTertiary = Color(scheme.iconTertiary)
    val borderSubtle = Color(scheme.borderSubtle)
    val borderDefault = Color(scheme.borderDefault)
    val borderStrong = Color(scheme.borderStrong)

    // The accent the person chose, kept readable over the cards (it is also drawn as text).
    val accent = accentWithContrast(accent, bgRaised, minContrast = 3F)
    val textOnAccent = textOnAccent
    val accentHover = lerp(this.accent, if (isDark) Color.White else Color.Black, 0.1F)
    val accentPressed = lerp(this.accent, if (isDark) Color.White else Color.Black, 0.2F)
    val accentSubtle = this.accent.copy(alpha = 0.14F).compositeOver(bgRaised)
    val accentSubtleHover = this.accent.copy(alpha = 0.2F).compositeOver(bgRaised)
    val accentOnSubtle = accentWithContrast(this.accent, accentSubtle)
    val accentBorder = this.accent.copy(alpha = 0.4F).compositeOver(bgRaised)
    val textLink = accentWithContrast(this.accent, bgRaised)
    val borderFocus = this.accent

    val ai = Color(scheme.ai)
    val aiSubtle = Color(scheme.aiSubtle)
    val aiOnSubtle = Color(scheme.aiOnSubtle)
    val brandViolet = Color(scheme.brandViolet)
    val brandMagenta = Color(scheme.brandMagenta)
    val brandInk = Color(scheme.brandInk)
    val danger = Color(scheme.danger)
    val dangerSubtle = Color(scheme.dangerSubtle)
    val dangerBorder = Color(scheme.dangerBorder)
    val success = Color(scheme.success)
    val successSubtle = Color(scheme.successSubtle)
    val warning = Color(scheme.warning)
    val warningSubtle = Color(scheme.warningSubtle)
    val info = Color(scheme.info)
    val infoSubtle = Color(scheme.infoSubtle)
    val scrim = Color(scheme.scrim)
    val shadowKey = Color(scheme.shadowKey)
    val shadowAmbient = Color(scheme.shadowAmbient)
}

internal fun writeopiaPalette(darkTheme: Boolean, bgApp: Color, accent: Color, onAccent: Color): WriteopiaPalette {
    val scheme = if (darkTheme) WrColors.dark else WrColors.light
    // The accent drawn (made readable over the cards) is the one the text sits on: the theme's
    // own text color stays when it reads well enough on it, else black or white, whichever reads
    // better (white on a bright orange in dark mode would be about 2:1).
    val drawnAccent = accentWithContrast(accent, Color(scheme.bgRaised), minContrast = 3F)
    val textOnAccent = if (contrastRatio(onAccent, drawnAccent) >= MIN_TEXT_CONTRAST) {
        onAccent
    } else if (contrastRatio(Color.Black, drawnAccent) >= contrastRatio(Color.White, drawnAccent)) {
        Color.Black
    } else {
        Color.White
    }

    return WriteopiaPalette(scheme, darkTheme, bgApp, accent, textOnAccent)
}

/** WCAG AA for the text of a button. */
private const val MIN_TEXT_CONTRAST = 4.5F

internal val LocalWriteopiaPalette = staticCompositionLocalOf {
    writeopiaPalette(darkTheme = false, bgApp = Color(WrColors.light.bgApp), accent = Color(WrColors.light.accent), onAccent = Color.White)
}
