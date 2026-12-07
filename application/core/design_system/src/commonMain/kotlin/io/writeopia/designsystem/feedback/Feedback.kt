package io.writeopia.designsystem.feedback

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme

enum class WrPillKind { SUCCESS, WARNING, INFO, DANGER, ACCENT, AI, NEUTRAL }

/** `Pill`: a status with a dot. */
@Composable
fun WrPill(text: String, kind: WrPillKind, modifier: Modifier = Modifier, showsDot: Boolean = true) {
    val colors = WrTheme.colors
    val (foreground, background) = when (kind) {
        WrPillKind.SUCCESS -> colors.success to colors.successSubtle
        WrPillKind.WARNING -> colors.warning to colors.warningSubtle
        WrPillKind.INFO -> colors.info to colors.infoSubtle
        WrPillKind.DANGER -> colors.danger to colors.dangerSubtle
        WrPillKind.ACCENT -> colors.accentOnSubtle to colors.accentSubtle
        WrPillKind.AI -> colors.aiOnSubtle to colors.aiSubtle
        WrPillKind.NEUTRAL -> colors.textSecondary to colors.bgHover
    }

    Row(
        modifier = modifier
            .background(background, CircleShape)
            .padding(horizontal = WrTheme.space.s100, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s50)
    ) {
        if (showsDot) {
            Box(Modifier.size(6.dp).background(foreground, CircleShape))
        }
        Text(text = text, style = WrTheme.type.labelSmall, color = foreground, maxLines = 1)
    }
}

/** `Spinner`. */
@Composable
fun WrSpinner(modifier: Modifier = Modifier, size: Dp = 16.dp, color: Color = WrTheme.colors.accent) {
    CircularProgressIndicator(
        modifier = modifier.size(size),
        color = color,
        strokeWidth = 2.dp,
        trackColor = Color.Transparent,
    )
}

/**
 * `ProgressBar`. [value] is 0..1; [indeterminate] while the total isn't known, a bar that
 * keeps moving.
 */
@Composable
fun WrProgressBar(value: Float?, modifier: Modifier = Modifier, indeterminate: Boolean = false) {
    val colors = WrTheme.colors
    val barModifier = modifier.fillMaxWidth().height(6.dp).clip(CircleShape)

    if (indeterminate || value == null) {
        LinearProgressIndicator(
            modifier = barModifier,
            color = colors.accent,
            trackColor = colors.bgSunken,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
    } else {
        val progress by animateFloatAsState(value.coerceIn(0f, 1f), animationSpec = tween(250))
        LinearProgressIndicator(
            progress = { progress },
            modifier = barModifier,
            color = colors.accent,
            trackColor = colors.bgSunken,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

/** `StatusBanner`: something is happening elsewhere, wait here. */
@Composable
fun WrStatusBanner(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(WrTheme.colors.bgSubtle, RoundedCornerShape(WrTheme.radius.lg))
            .padding(horizontal = WrTheme.space.s200, vertical = WrTheme.space.s150),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
    ) {
        WrSpinner()
        Text(text = text, style = WrTheme.type.labelMedium, color = WrTheme.colors.textSecondary)
    }
}

/** An inline message under a form: what went wrong, in the danger color. */
@Composable
fun WrErrorText(text: String?, modifier: Modifier = Modifier) {
    if (text != null) {
        Text(
            text = text,
            style = WrTheme.type.bodySmall,
            color = WrTheme.colors.danger,
            modifier = modifier.fillMaxWidth()
        )
    }
}

/** `CheckItem`. */
@Composable
fun WrCheckItem(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
    ) {
        Icon(WrIcons.check, contentDescription = null, tint = WrTheme.colors.accent, modifier = Modifier.size(14.dp))
        Text(text = text, style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
    }
}

/** `Chip`: an identifier, like a model name. */
@Composable
fun WrChip(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = WrTheme.type.code,
        color = WrTheme.colors.textSecondary,
        maxLines = 1,
        modifier = modifier
            .background(WrTheme.colors.bgHover, CircleShape)
            .padding(horizontal = 10.dp, vertical = WrTheme.space.s50)
    )
}
