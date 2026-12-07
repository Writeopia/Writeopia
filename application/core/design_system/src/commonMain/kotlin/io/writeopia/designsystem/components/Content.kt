package io.writeopia.designsystem.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme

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

/** `Divider`. */
@Composable
fun WrDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(WrTheme.colors.borderSubtle))
}

/** A divider with a word in the middle ("or"). */
@Composable
fun WrLabeledDivider(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WrDivider(Modifier.weight(1f))
        Text(
            text = text,
            style = WrTheme.type.bodySmall,
            color = WrTheme.colors.textTertiary,
            modifier = Modifier.padding(horizontal = WrTheme.space.s200)
        )
        WrDivider(Modifier.weight(1f))
    }
}

/**
 * `Brand/Mark`: the four dots of the Writeopia logo, from the Figma vector (86.8 box). The two
 * top dots are `brand/ink`, so the mark follows the theme it's drawn in.
 */
@Composable
fun WrBrandMark(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val ink = WrTheme.colors.brandInk

    Canvas(modifier = modifier.size(size).semantics { contentDescription = "Writeopia" }) {
        val factor = this.size.width / BRAND_BOX
        scale(factor, pivot = Offset.Zero) {
            val radius = 17.364f
            drawCircle(ink, radius, Offset(17.364f, 17.364f))
            drawCircle(ink, radius, Offset(69.456f, 17.364f))
            drawCircle(BRAND_VIOLET, radius, Offset(17.364f, 69.456f))
            drawCircle(BRAND_MAGENTA, radius, Offset(69.456f, 69.456f))
            drawPath(
                brandVerticalLink(),
                Brush.linearGradient(
                    colors = listOf(BRAND_VIOLET, BRAND_INK),
                    start = Offset(17.364f, 58.604f),
                    end = Offset(17.364f, 28.22f)
                )
            )
            drawPath(
                brandHorizontalLink(),
                Brush.linearGradient(
                    colors = listOf(BRAND_VIOLET, BRAND_MAGENTA),
                    start = Offset(28.2161f, 69.456f),
                    end = Offset(58.6001f, 69.456f)
                )
            )
        }
    }
}

private const val BRAND_BOX = 86.8f
private val BRAND_VIOLET = Color(0xFF662D91)
private val BRAND_MAGENTA = Color(0xFFFF55F3)
private val BRAND_INK = Color(0xFF383838)

private fun brandVerticalLink() = Path().apply {
    moveTo(6.50781f, 30.904f)
    cubicTo(10.4758f, 33.688f, 13.0198f, 38.612f, 13.0198f, 43.408f)
    cubicTo(13.0198f, 48.204f, 10.4758f, 53.116f, 6.50781f, 55.9f)
    cubicTo(9.48381f, 57.988f, 13.2558f, 58.604f, 17.3638f, 58.604f)
    cubicTo(21.4678f, 58.604f, 25.2398f, 58.004f, 28.2158f, 55.92f)
    cubicTo(24.2478f, 53.136f, 21.7038f, 48.204f, 21.7038f, 43.408f)
    cubicTo(21.7038f, 38.612f, 24.2478f, 33.704f, 28.2158f, 30.92f)
    cubicTo(25.2398f, 28.832f, 21.4678f, 28.216f, 17.3638f, 28.216f)
    cubicTo(13.2558f, 28.216f, 9.48381f, 28.82f, 6.50781f, 30.904f)
    close()
}

private fun brandHorizontalLink() = Path().apply {
    moveTo(43.4081f, 65.116f)
    cubicTo(38.6121f, 65.116f, 33.7041f, 62.572f, 30.9201f, 58.604f)
    cubicTo(28.8321f, 61.576f, 28.2161f, 65.348f, 28.2161f, 69.456f)
    cubicTo(28.2161f, 73.564f, 28.8121f, 77.336f, 30.9001f, 80.308f)
    cubicTo(33.6841f, 76.34f, 38.6121f, 73.796f, 43.4081f, 73.796f)
    cubicTo(48.2041f, 73.796f, 53.1161f, 76.34f, 55.9001f, 80.308f)
    cubicTo(57.9841f, 77.336f, 58.6041f, 73.564f, 58.6041f, 69.456f)
    cubicTo(58.6041f, 65.348f, 58.0001f, 61.576f, 55.9121f, 58.604f)
    cubicTo(53.1281f, 62.572f, 48.2041f, 65.116f, 43.4081f, 65.116f)
    close()
}

/** An eyebrow, a title and a subtitle on top of a screen or card, in the type scale. */
@Composable
fun WrTitleBlock(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    eyebrowColor: Color = WrTheme.colors.textTertiary,
    titleStyle: TextStyle = WrTheme.type.headingLarge,
    centered: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val align = if (centered) TextAlign.Center else TextAlign.Start
        if (eyebrow != null) {
            Text(text = eyebrow.uppercase(), style = WrTheme.type.overline, color = eyebrowColor, textAlign = align)
        }
        Text(text = title, style = titleStyle, color = WrTheme.colors.textPrimary, textAlign = align)
        if (subtitle != null) {
            Text(text = subtitle, style = WrTheme.type.bodyMedium, color = WrTheme.colors.textSecondary, textAlign = align)
        }
    }
}
