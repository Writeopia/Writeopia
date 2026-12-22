package io.writeopia.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.writeopia.theme.tokens.WrRadius
import io.writeopia.theme.tokens.WrSize
import io.writeopia.theme.tokens.WrSpace
import io.writeopia.theme.tokens.WrTextStyle
import io.writeopia.theme.tokens.WrTextStyles

/*
 * The design system's scales, drawn from its tokens (`io.writeopia.theme.tokens`): plain
 * constants, the same in light and dark. The colors are not here: they are part of the app's
 * one theme, `WriteopiaTheme.palette`. The names follow the Figma library and the Swift
 * design system: `space/300` is `WrSpacing.s300`, `bg/raised` is `WriteopiaTheme.palette.bgRaised`.
 * Touch first: every control is at least Material's 48 dp target and gets the ripple.
 */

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
