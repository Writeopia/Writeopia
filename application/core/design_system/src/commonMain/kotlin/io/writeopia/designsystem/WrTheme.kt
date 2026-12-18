package io.writeopia.designsystem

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
import io.writeopia.designsystem.tokens.WrColorScheme
import io.writeopia.designsystem.tokens.WrColors
import io.writeopia.designsystem.tokens.WrRadius
import io.writeopia.designsystem.tokens.WrSize
import io.writeopia.designsystem.tokens.WrSpace
import io.writeopia.designsystem.tokens.WrTextStyle
import io.writeopia.designsystem.tokens.WrTextStyles

/**
 * The Writeopia design system in Compose, drawn from its tokens ([WrColors], [WrTextStyles], the
 * space and radius scales in `tokens/`). The names follow the Figma library and the Swift
 * `WrTheme`: `bg/raised` is `WrTheme.colors.bgRaised`, `space/300` is `WrTheme.space.s300`.
 *
 * A screen drawn with the design system wraps itself in [WrTheme]; the rest of the app keeps
 * `WriteopiaTheme` until it moves over. The components in `components/` draw with these values
 * only, so light and dark come from [WrTheme]. Touch first: every control is at least
 * Material's 48 dp target and gets the ripple.
 */
@Immutable
class WrThemeColors(scheme: WrColorScheme, val isDark: Boolean) {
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
        val light = WrThemeColors(WrColors.light, isDark = false)
        val dark = WrThemeColors(WrColors.dark, isDark = true)
    }
}

/** The type scale. The system font, like the Apple apps (Roboto on Android). */
@Immutable
object WrTypography {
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

/** The `space` scale, in dp. */
object WrSpacing {
    val s50: Dp = WrSpace.s50.dp
    val s100: Dp = WrSpace.s100.dp
    val s150: Dp = WrSpace.s150.dp
    val s200: Dp = WrSpace.s200.dp
    val s300: Dp = WrSpace.s300.dp
    val s400: Dp = WrSpace.s400.dp
    val s500: Dp = WrSpace.s500.dp
    val s600: Dp = WrSpace.s600.dp
    val s800: Dp = WrSpace.s800.dp
    val s1000: Dp = WrSpace.s1000.dp
}

/** The `radius` scale, in dp. */
object WrRadii {
    val sm: Dp = WrRadius.sm.dp
    val md: Dp = WrRadius.md.dp
    val lg: Dp = WrRadius.lg.dp
    val xl: Dp = WrRadius.xl.dp
    val xxl: Dp = WrRadius.xxl.dp
}

/** The `size` scale, in dp. Touch screens get [touchTarget] for every control they tap. */
object WrSizes {
    val controlMd: Dp = WrSize.controlMd.dp
    val controlLg: Dp = WrSize.controlLg.dp
    val controlXl: Dp = WrSize.controlXl.dp
    val iconSm: Dp = WrSize.iconSm.dp
    val iconMd: Dp = WrSize.iconMd.dp
    val dialogSm: Dp = WrSize.dialogSm.dp
    val dialogMd: Dp = WrSize.dialogMd.dp

    /** The width of a form step's card on a large screen (sign in, sign up). */
    val formWidth: Dp = 440.dp

    /** Material's minimum touch target (the design system's touch density says 44, iOS's). */
    val touchTarget: Dp = 48.dp
}

private val LocalWrThemeColors = staticCompositionLocalOf { WrThemeColors.light }

object WrTheme {
    val colors: WrThemeColors
        @Composable
        @ReadOnlyComposable
        get() = LocalWrThemeColors.current

    val type = WrTypography
    val space = WrSpacing
    val radius = WrRadii
    val size = WrSizes
}

/** Draws [content] with the colors of [darkTheme]. */
@Composable
fun WrTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    WrTheme(colors = if (darkTheme) WrThemeColors.dark else WrThemeColors.light, content = content)
}

/**
 * Draws [content] with colors [darkFraction] of the way from light (0) to dark (1), for a theme
 * that changes while the screen shows: animate the fraction and the screen fades between them.
 */
@Composable
fun WrTheme(darkFraction: Float, content: @Composable () -> Unit) {
    val colors = when {
        darkFraction <= 0f -> WrThemeColors.light
        darkFraction >= 1f -> WrThemeColors.dark
        else -> WrThemeColors(WrColors.light.lerp(WrColors.dark, darkFraction), isDark = darkFraction >= 0.5f)
    }
    WrTheme(colors = colors, content = content)
}

@Composable
private fun WrTheme(colors: WrThemeColors, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalWrThemeColors provides colors,
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = colors.accent,
            backgroundColor = colors.accent.copy(alpha = 0.3f)
        ),
        content = content
    )
}
