package io.writeopia.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import io.writeopia.designsystem.tokens.WrColorScheme

/**
 * The scheme [fraction] of the way from this one to [stop], color by color: a screen that
 * changes theme while it shows (the dark room of "Choose your space") fades instead of
 * jumping, like the native apps.
 */
fun WrColorScheme.lerp(stop: WrColorScheme, fraction: Float): WrColorScheme =
    WrColorScheme(
        bgApp = lerpArgb(bgApp, stop.bgApp, fraction),
        bgCanvas = lerpArgb(bgCanvas, stop.bgCanvas, fraction),
        bgSubtle = lerpArgb(bgSubtle, stop.bgSubtle, fraction),
        bgSunken = lerpArgb(bgSunken, stop.bgSunken, fraction),
        bgRaised = lerpArgb(bgRaised, stop.bgRaised, fraction),
        bgHover = lerpArgb(bgHover, stop.bgHover, fraction),
        bgPressed = lerpArgb(bgPressed, stop.bgPressed, fraction),
        bgSelected = lerpArgb(bgSelected, stop.bgSelected, fraction),
        bgInverse = lerpArgb(bgInverse, stop.bgInverse, fraction),
        textPrimary = lerpArgb(textPrimary, stop.textPrimary, fraction),
        textSecondary = lerpArgb(textSecondary, stop.textSecondary, fraction),
        textTertiary = lerpArgb(textTertiary, stop.textTertiary, fraction),
        textDisabled = lerpArgb(textDisabled, stop.textDisabled, fraction),
        textOnAccent = lerpArgb(textOnAccent, stop.textOnAccent, fraction),
        textLink = lerpArgb(textLink, stop.textLink, fraction),
        textInverse = lerpArgb(textInverse, stop.textInverse, fraction),
        iconPrimary = lerpArgb(iconPrimary, stop.iconPrimary, fraction),
        iconSecondary = lerpArgb(iconSecondary, stop.iconSecondary, fraction),
        iconTertiary = lerpArgb(iconTertiary, stop.iconTertiary, fraction),
        borderSubtle = lerpArgb(borderSubtle, stop.borderSubtle, fraction),
        borderDefault = lerpArgb(borderDefault, stop.borderDefault, fraction),
        borderStrong = lerpArgb(borderStrong, stop.borderStrong, fraction),
        borderFocus = lerpArgb(borderFocus, stop.borderFocus, fraction),
        accent = lerpArgb(accent, stop.accent, fraction),
        accentHover = lerpArgb(accentHover, stop.accentHover, fraction),
        accentPressed = lerpArgb(accentPressed, stop.accentPressed, fraction),
        accentSubtle = lerpArgb(accentSubtle, stop.accentSubtle, fraction),
        accentSubtleHover = lerpArgb(accentSubtleHover, stop.accentSubtleHover, fraction),
        accentOnSubtle = lerpArgb(accentOnSubtle, stop.accentOnSubtle, fraction),
        accentBorder = lerpArgb(accentBorder, stop.accentBorder, fraction),
        ai = lerpArgb(ai, stop.ai, fraction),
        aiSubtle = lerpArgb(aiSubtle, stop.aiSubtle, fraction),
        aiOnSubtle = lerpArgb(aiOnSubtle, stop.aiOnSubtle, fraction),
        brandViolet = lerpArgb(brandViolet, stop.brandViolet, fraction),
        brandMagenta = lerpArgb(brandMagenta, stop.brandMagenta, fraction),
        brandInk = lerpArgb(brandInk, stop.brandInk, fraction),
        danger = lerpArgb(danger, stop.danger, fraction),
        dangerSubtle = lerpArgb(dangerSubtle, stop.dangerSubtle, fraction),
        dangerBorder = lerpArgb(dangerBorder, stop.dangerBorder, fraction),
        success = lerpArgb(success, stop.success, fraction),
        successSubtle = lerpArgb(successSubtle, stop.successSubtle, fraction),
        warning = lerpArgb(warning, stop.warning, fraction),
        warningSubtle = lerpArgb(warningSubtle, stop.warningSubtle, fraction),
        info = lerpArgb(info, stop.info, fraction),
        infoSubtle = lerpArgb(infoSubtle, stop.infoSubtle, fraction),
        scrim = lerpArgb(scrim, stop.scrim, fraction),
        shadowKey = lerpArgb(shadowKey, stop.shadowKey, fraction),
        shadowAmbient = lerpArgb(shadowAmbient, stop.shadowAmbient, fraction),
    )

private fun lerpArgb(start: Long, stop: Long, fraction: Float): Long =
    lerp(Color(start), Color(stop), fraction.coerceIn(0f, 1f)).toArgb().toLong() and 0xFFFFFFFFL
