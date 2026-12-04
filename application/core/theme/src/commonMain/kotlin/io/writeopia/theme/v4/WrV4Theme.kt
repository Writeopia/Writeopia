package io.writeopia.theme.v4

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.writeopia.designsystem.WrColorScheme
import io.writeopia.designsystem.WrColors
import io.writeopia.designsystem.WrTextStyle
import io.writeopia.designsystem.WrTextStyles

/**
 * The v4 redesign in Compose, drawn from the design system's tokens ([WrColors], [WrTextStyles],
 * the space and radius scales). The same names as the Swift `WrTheme`: `bg/raised` is
 * `WrV4.colors.bgRaised`, `space/300` is `WrV4.space.s300`.
 *
 * Screens on v4 wrap themselves in [WrV4Theme]; the others keep `WriteopiaTheme`.
 */
@Immutable
class WrV4Colors(scheme: WrColorScheme, val isDark: Boolean) {
    val bgApp = Color(scheme.bgApp)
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
    val textOnAccent = Color(scheme.textOnAccent)
    val textLink = Color(scheme.textLink)
    val textInverse = Color(scheme.textInverse)
    val iconPrimary = Color(scheme.iconPrimary)
    val iconSecondary = Color(scheme.iconSecondary)
    val iconTertiary = Color(scheme.iconTertiary)
    val borderSubtle = Color(scheme.borderSubtle)
    val borderDefault = Color(scheme.borderDefault)
    val borderStrong = Color(scheme.borderStrong)
    val borderFocus = Color(scheme.borderFocus)
    val accent = Color(scheme.accent)
    val accentHover = Color(scheme.accentHover)
    val accentPressed = Color(scheme.accentPressed)
    val accentSubtle = Color(scheme.accentSubtle)
    val accentSubtleHover = Color(scheme.accentSubtleHover)
    val accentOnSubtle = Color(scheme.accentOnSubtle)
    val accentBorder = Color(scheme.accentBorder)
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

    companion object {
        val light = WrV4Colors(WrColors.light, isDark = false)
        val dark = WrV4Colors(WrColors.dark, isDark = true)
    }
}

/** The v4 type scale. The system font, like the Apple apps (Roboto on Android). */
@Immutable
object WrV4Type {
    val displayLarge = WrTextStyles.displayLarge.toTextStyle()
    val displayMedium = WrTextStyles.displayMedium.toTextStyle()
    val headingXl = WrTextStyles.headingXl.toTextStyle()
    val headingLarge = WrTextStyles.headingLarge.toTextStyle()
    val headingMedium = WrTextStyles.headingMedium.toTextStyle()
    val headingSmall = WrTextStyles.headingSmall.toTextStyle()
    val bodyLarge = WrTextStyles.bodyLarge.toTextStyle()
    val bodyMedium = WrTextStyles.bodyMedium.toTextStyle()
    val bodySmall = WrTextStyles.bodySmall.toTextStyle()
    val bodyXsmall = WrTextStyles.bodyXsmall.toTextStyle()
    val labelLarge = WrTextStyles.labelLarge.toTextStyle()
    val labelMedium = WrTextStyles.labelMedium.toTextStyle()
    val labelSmall = WrTextStyles.labelSmall.toTextStyle()
    val overline = WrTextStyles.overline.toTextStyle()
    val code = WrTextStyles.code.toTextStyle()
}

private fun WrTextStyle.toTextStyle() = TextStyle(
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = FontWeight(weight),
    letterSpacing = tracking.sp,
    fontFamily = if (monospaced) FontFamily.Monospace else FontFamily.Default,
)

/** the `space` scale, in dp. */
object WrV4Space {
    val s50: Dp = io.writeopia.designsystem.WrSpace.s50.dp
    val s100: Dp = io.writeopia.designsystem.WrSpace.s100.dp
    val s150: Dp = io.writeopia.designsystem.WrSpace.s150.dp
    val s200: Dp = io.writeopia.designsystem.WrSpace.s200.dp
    val s300: Dp = io.writeopia.designsystem.WrSpace.s300.dp
    val s400: Dp = io.writeopia.designsystem.WrSpace.s400.dp
    val s500: Dp = io.writeopia.designsystem.WrSpace.s500.dp
    val s600: Dp = io.writeopia.designsystem.WrSpace.s600.dp
    val s800: Dp = io.writeopia.designsystem.WrSpace.s800.dp
}

/** the `radius` scale, in dp. */
object WrV4Radius {
    val sm: Dp = io.writeopia.designsystem.WrRadius.sm.dp
    val md: Dp = io.writeopia.designsystem.WrRadius.md.dp
    val lg: Dp = io.writeopia.designsystem.WrRadius.lg.dp
    val xl: Dp = io.writeopia.designsystem.WrRadius.xl.dp
    val xxl: Dp = io.writeopia.designsystem.WrRadius.xxl.dp
}

/** the `size` scale, in dp. Touch screens get [touchTarget] for every control they tap. */
object WrV4Size {
    val controlMd: Dp = io.writeopia.designsystem.WrSize.controlMd.dp
    val controlLg: Dp = io.writeopia.designsystem.WrSize.controlLg.dp
    val controlXl: Dp = io.writeopia.designsystem.WrSize.controlXl.dp

    /** The width of a form step's card on a large screen (sign in, sign up). */
    val formWidth: Dp = 440.dp

    /** Material's minimum touch target (the design system's touch density says 44, iOS's). */
    val touchTarget: Dp = 48.dp
}

private val LocalWrV4Colors = staticCompositionLocalOf { WrV4Colors.light }

object WrV4 {
    val colors: WrV4Colors
        @Composable
        @ReadOnlyComposable
        get() = LocalWrV4Colors.current

    val type = WrV4Type
    val space = WrV4Space
    val radius = WrV4Radius
    val size = WrV4Size
}

/** Draws [content] with the v4 colors of [darkTheme]. */
@Composable
fun WrV4Theme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val colors = if (darkTheme) WrV4Colors.dark else WrV4Colors.light
    CompositionLocalProvider(
        LocalWrV4Colors provides colors,
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = colors.accent,
            backgroundColor = colors.accent.copy(alpha = 0.3f)
        ),
        content = content
    )
}
