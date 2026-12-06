package io.writeopia.commonui.v4

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.resources.WrStrings
import io.writeopia.theme.v4.WrV4

// Components of the v4 redesign, in Compose. Each one matches a component of the Figma library
// and of the Swift `WrDesign` with the same name: `WrV4Pill` is `v4/Pill` and `WrPill`. They
// draw with `WrV4` tokens only, so light and dark come from `WrV4Theme`. Touch first: every
// control is at least Material's 48 dp target and gets the ripple.

// region Button

enum class WrV4ButtonKind { PRIMARY, SECONDARY, GHOST, DANGER }

enum class WrV4ButtonSize {
    /** 40 dp, for rows and dialogs. */
    MEDIUM,

    /** 48 dp, the touch target, for the main action of a screen. */
    LARGE
}

/** `v4/Button`. With no [onClick] it is only drawn, for a card that is the button itself. */
@Composable
fun WrV4Button(
    text: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    kind: WrV4ButtonKind = WrV4ButtonKind.SECONDARY,
    size: WrV4ButtonSize = WrV4ButtonSize.LARGE,
    fillsWidth: Boolean = false,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = WrV4.colors
    val shape = RoundedCornerShape(WrV4.radius.md)
    val foreground = when (kind) {
        WrV4ButtonKind.PRIMARY -> colors.textOnAccent
        WrV4ButtonKind.SECONDARY, WrV4ButtonKind.GHOST -> colors.textPrimary
        WrV4ButtonKind.DANGER -> colors.danger
    }
    val background = when (kind) {
        WrV4ButtonKind.PRIMARY -> colors.accent
        WrV4ButtonKind.SECONDARY -> colors.bgHover
        WrV4ButtonKind.GHOST, WrV4ButtonKind.DANGER -> Color.Transparent
    }
    val border = when (kind) {
        WrV4ButtonKind.SECONDARY -> colors.borderSubtle
        WrV4ButtonKind.DANGER -> colors.danger
        else -> null
    }
    val isActive = enabled && !isLoading

    Box(
        modifier = modifier
            .then(if (fillsWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = if (size == WrV4ButtonSize.LARGE) WrV4.size.touchTarget else WrV4.size.controlLg)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(background, shape)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        enabled = isActive,
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = foreground),
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = if (size == WrV4ButtonSize.LARGE) WrV4.space.s200 else WrV4.space.s150),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.alpha(if (isLoading) 0f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
        ) {
            CompositionLocalProvider(LocalContentColor provides foreground) {
                leading?.invoke()
            }
            Text(
                text = text,
                style = if (size == WrV4ButtonSize.LARGE) WrV4.type.labelLarge else WrV4.type.labelMedium,
                color = foreground,
                maxLines = 1,
            )
        }

        if (isLoading) {
            WrV4Spinner(size = 18.dp, color = foreground)
        }
    }
}

/** A text link in the accent (Forgot password?, Create an account), with a touch-sized target. */
@Composable
fun WrV4TextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = WrV4.type.labelMedium,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .heightIn(min = WrV4.size.touchTarget)
            .clip(RoundedCornerShape(WrV4.radius.sm))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = WrV4.space.s50),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = style,
            color = if (enabled) WrV4.colors.textLink else WrV4.colors.textDisabled,
        )
    }
}

// endregion

// region Feedback

enum class WrV4PillKind { SUCCESS, WARNING, INFO, DANGER, ACCENT, AI, NEUTRAL }

/** `v4/Pill`: a status with a dot. */
@Composable
fun WrV4Pill(text: String, kind: WrV4PillKind, modifier: Modifier = Modifier, showsDot: Boolean = true) {
    val colors = WrV4.colors
    val (foreground, background) = when (kind) {
        WrV4PillKind.SUCCESS -> colors.success to colors.successSubtle
        WrV4PillKind.WARNING -> colors.warning to colors.warningSubtle
        WrV4PillKind.INFO -> colors.info to colors.infoSubtle
        WrV4PillKind.DANGER -> colors.danger to colors.dangerSubtle
        WrV4PillKind.ACCENT -> colors.accentOnSubtle to colors.accentSubtle
        WrV4PillKind.AI -> colors.aiOnSubtle to colors.aiSubtle
        WrV4PillKind.NEUTRAL -> colors.textSecondary to colors.bgHover
    }

    Row(
        modifier = modifier
            .background(background, CircleShape)
            .padding(horizontal = WrV4.space.s100, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrV4.space.s50)
    ) {
        if (showsDot) {
            Box(Modifier.size(6.dp).background(foreground, CircleShape))
        }
        Text(text = text, style = WrV4.type.labelSmall, color = foreground, maxLines = 1)
    }
}

/** `v4/Spinner`. */
@Composable
fun WrV4Spinner(modifier: Modifier = Modifier, size: Dp = 16.dp, color: Color = WrV4.colors.accent) {
    CircularProgressIndicator(
        modifier = modifier.size(size),
        color = color,
        strokeWidth = 2.dp,
        trackColor = Color.Transparent,
    )
}

/**
 * `v4/ProgressBar`. [value] is 0..1; [indeterminate] while the total isn't known, a bar that
 * keeps moving.
 */
@Composable
fun WrV4ProgressBar(value: Float?, modifier: Modifier = Modifier, indeterminate: Boolean = false) {
    val colors = WrV4.colors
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

/** `v4/StatusBanner`: something is happening elsewhere, wait here. */
@Composable
fun WrV4StatusBanner(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(WrV4.colors.bgSubtle, RoundedCornerShape(WrV4.radius.lg))
            .padding(horizontal = WrV4.space.s200, vertical = WrV4.space.s150),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
    ) {
        WrV4Spinner()
        Text(text = text, style = WrV4.type.labelMedium, color = WrV4.colors.textSecondary)
    }
}

/** An inline message under a form: what went wrong, in the danger color. */
@Composable
fun WrV4ErrorText(text: String?, modifier: Modifier = Modifier) {
    if (text != null) {
        Text(
            text = text,
            style = WrV4.type.bodySmall,
            color = WrV4.colors.danger,
            modifier = modifier.fillMaxWidth()
        )
    }
}

// endregion

// region Content

/** `v4/Chip`: an identifier, like a model name. */
@Composable
fun WrV4Chip(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = WrV4.type.code,
        color = WrV4.colors.textSecondary,
        maxLines = 1,
        modifier = modifier
            .background(WrV4.colors.bgHover, CircleShape)
            .padding(horizontal = 10.dp, vertical = WrV4.space.s50)
    )
}

/** `v4/CheckItem`. */
@Composable
fun WrV4CheckItem(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
    ) {
        Icon(WrIcons.check, contentDescription = null, tint = WrV4.colors.accent, modifier = Modifier.size(14.dp))
        Text(text = text, style = WrV4.type.bodySmall, color = WrV4.colors.textSecondary)
    }
}

/** `v4/Divider`. */
@Composable
fun WrV4Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(WrV4.colors.borderSubtle))
}

/** A divider with a word in the middle ("or"). */
@Composable
fun WrV4LabeledDivider(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WrV4Divider(Modifier.weight(1f))
        Text(
            text = text,
            style = WrV4.type.bodySmall,
            color = WrV4.colors.textTertiary,
            modifier = Modifier.padding(horizontal = WrV4.space.s200)
        )
        WrV4Divider(Modifier.weight(1f))
    }
}

/**
 * `Brand/Mark`: the four dots of the Writeopia logo, from the Figma vector (86.8 box). The two
 * top dots are `brand/ink`, so the mark follows the theme it's drawn in.
 */
@Composable
fun WrV4BrandMark(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    val ink = WrV4.colors.brandInk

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

/** An eyebrow, a title and a subtitle on top of a screen or card, in the v4 type scale. */
@Composable
fun WrV4TitleBlock(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    eyebrowColor: Color = WrV4.colors.textTertiary,
    titleStyle: TextStyle = WrV4.type.headingLarge,
    centered: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(WrV4.space.s100),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val align = if (centered) TextAlign.Center else TextAlign.Start
        if (eyebrow != null) {
            Text(text = eyebrow.uppercase(), style = WrV4.type.overline, color = eyebrowColor, textAlign = align)
        }
        Text(text = title, style = titleStyle, color = WrV4.colors.textPrimary, textAlign = align)
        if (subtitle != null) {
            Text(text = subtitle, style = WrV4.type.bodyMedium, color = WrV4.colors.textSecondary, textAlign = align)
        }
    }
}

// endregion

// region Surfaces

/** The card the onboarding steps sit in on a large screen: raised, bordered, 32 dp inside. */
@Composable
fun WrV4Card(
    modifier: Modifier = Modifier,
    padding: Dp = WrV4.space.s400,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(WrV4.radius.xl)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrV4Elevation(shape, raised = true)
            .background(WrV4.colors.bgRaised, shape)
            .border(1.dp, WrV4.colors.borderSubtle, shape)
            .padding(padding),
        content = content
    )
}

/** `elevation/raised` or `elevation/dialog`: two soft shadows, as one Compose shadow. */
fun Modifier.wrV4Elevation(shape: androidx.compose.ui.graphics.Shape, raised: Boolean): Modifier =
    shadow(
        elevation = if (raised) 1.dp else 12.dp,
        shape = shape,
        clip = false,
        ambientColor = Color(0x0F140A1F),
        spotColor = Color(0x1A140A1F),
    )

// endregion

// region Forms

/** A label above a field, with an optional link at its end, like the v4 forms. */
@Composable
fun WrV4Field(
    label: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
    field: @Composable () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WrV4.space.s100)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // The field carries the label itself (it stays once the placeholder is gone), so
            // the visible one is not read twice.
            Text(
                text = label,
                style = WrV4.type.labelSmall,
                color = WrV4.colors.textSecondary,
                modifier = Modifier.clearAndSetSemantics {}
            )
            Spacer(Modifier.weight(1f))
            // A link here keeps its 48 dp touch target, overflowing the 20 dp label row
            // instead of pushing the field down.
            Row(
                modifier = Modifier.wrapContentHeight(unbounded = true),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing
            )
        }
        CompositionLocalProvider(LocalWrV4FieldLabel provides label, content = field)
    }
}

/** The label of the [WrV4Field] around a [WrV4TextField], for screen readers. */
private val LocalWrV4FieldLabel = compositionLocalOf<String?> { null }

/**
 * The v4 text field: 48 dp, 8 dp corners, the accent border while focused. A password field
 * gets the eye to show what was typed.
 */
@Composable
fun WrV4TextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    isPassword: Boolean = false,
    isError: Boolean = false,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: (() -> Unit)? = null,
    textStyle: TextStyle = WrV4.type.bodyLarge,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = WrV4.colors
    val fieldLabel = LocalWrV4FieldLabel.current
    val interaction = remember { MutableInteractionSource() }
    val isFocused by interaction.collectIsFocusedAsState()
    var revealed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(WrV4.radius.md)
    val borderColor by animateColorAsState(
        when {
            isError -> colors.danger
            isFocused -> colors.accent
            else -> colors.borderDefault
        },
        animationSpec = tween(120)
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = textStyle.copy(color = colors.textPrimary),
        cursorBrush = SolidColor(colors.accent),
        interactionSource = interaction,
        visualTransformation = if (isPassword && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
            autoCorrectEnabled = !isPassword && keyboardType == KeyboardType.Text,
        ),
        // No callback: the default action (Next moves the focus, Done closes the keyboard).
        keyboardActions = if (onImeAction != null) KeyboardActions(onAny = { onImeAction() }) else KeyboardActions.Default,
        modifier = modifier
            .fillMaxWidth()
            .then(if (fieldLabel != null) Modifier.semantics { contentDescription = fieldLabel } else Modifier),
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = WrV4.size.touchTarget)
                    .background(colors.bgRaised, shape)
                    .border(if (isFocused || isError) 1.5.dp else 1.dp, borderColor, shape)
                    .padding(start = WrV4.space.s150, end = if (isPassword || trailing != null) 0.dp else WrV4.space.s150),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(text = placeholder, style = textStyle, color = colors.textTertiary, maxLines = 1)
                    }
                    inner()
                }
                trailing?.invoke()
                if (isPassword) {
                    Box(
                        modifier = Modifier
                            .size(WrV4.size.touchTarget)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { revealed = !revealed },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (revealed) WrIcons.visibilityOff else WrIcons.visibilityOn,
                            contentDescription = if (revealed) WrStrings.onboardingHidePassword() else WrStrings.onboardingShowPassword(),
                            tint = colors.iconSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    )
}

// endregion

/** A tile with an icon, like the space cards' (40 dp, 12 dp corners). */
@Composable
fun WrV4IconTile(icon: ImageVector, accent: Boolean, modifier: Modifier = Modifier) {
    val colors = WrV4.colors
    Box(
        modifier = modifier
            .size(40.dp)
            .background(if (accent) colors.accentSubtle else colors.bgHover, RoundedCornerShape(WrV4.radius.lg)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (accent) colors.accent else colors.iconPrimary, modifier = Modifier.size(20.dp))
    }
}
