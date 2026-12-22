package io.writeopia.designsystem.buttons

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrSizes
import io.writeopia.designsystem.feedback.WrSpinner
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii

enum class WrButtonKind { PRIMARY, SECONDARY, GHOST, DANGER }

enum class WrButtonSize {
    /** 40 dp, for rows and dialogs. */
    MEDIUM,

    /** 48 dp, the touch target, for the main action of a screen. */
    LARGE
}

/** `Button`. With no [onClick] it is only drawn, for a card that is the button itself. */
@Composable
fun WrButton(
    text: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    kind: WrButtonKind = WrButtonKind.SECONDARY,
    size: WrButtonSize = WrButtonSize.LARGE,
    fillsWidth: Boolean = false,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = WriteopiaTheme.palette
    val shape = RoundedCornerShape(WrRadii.md)
    val foreground = when (kind) {
        WrButtonKind.PRIMARY -> colors.textOnAccent
        WrButtonKind.SECONDARY, WrButtonKind.GHOST -> colors.textPrimary
        WrButtonKind.DANGER -> colors.danger
    }
    val background = when (kind) {
        WrButtonKind.PRIMARY -> colors.accent
        WrButtonKind.SECONDARY -> colors.bgHover
        WrButtonKind.GHOST, WrButtonKind.DANGER -> Color.Transparent
    }
    val border = when (kind) {
        WrButtonKind.SECONDARY -> colors.borderSubtle
        WrButtonKind.DANGER -> colors.danger
        else -> null
    }
    val isActive = enabled && !isLoading

    Box(
        modifier = modifier
            .then(if (fillsWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = if (size == WrButtonSize.LARGE) WrSizes.touchTarget else WrSizes.controlLg)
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
            .padding(horizontal = if (size == WrButtonSize.LARGE) WrSpacing.s200 else WrSpacing.s150),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.alpha(if (isLoading) 0f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100)
        ) {
            CompositionLocalProvider(LocalContentColor provides foreground) {
                leading?.invoke()
            }
            Text(
                text = text,
                style = if (size == WrButtonSize.LARGE) WrTypography.labelLarge else WrTypography.labelMedium,
                color = foreground,
                maxLines = 1,
            )
        }

        if (isLoading) {
            WrSpinner(size = 18.dp, color = foreground)
        }
    }
}

/** A text link in the accent (Forgot password?, Create an account), with a touch-sized target. */
@Composable
fun WrTextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = WrTypography.labelMedium,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .heightIn(min = WrSizes.touchTarget)
            .clip(RoundedCornerShape(WrRadii.sm))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = WrSpacing.s50),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = style,
            color = if (enabled) WriteopiaTheme.palette.textLink else WriteopiaTheme.palette.textDisabled,
        )
    }
}

/**
 * The way back at the top of an onboarding step: an arrow alone, in a touch-sized round target.
 * [text] says where it goes, read by screen readers.
 */
@Composable
fun WrBackButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(WrSizes.touchTarget)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = text },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = WrIcons.arrowLeft,
            contentDescription = null,
            tint = WriteopiaTheme.palette.iconPrimary,
            modifier = Modifier.size(WrSizes.iconMd)
        )
    }
}

/**
 * The way back written out, like the Apple apps: a quiet ghost button with an arrow and where
 * it goes ("Back", "Choose space"). For pointer screens; touch screens use [WrBackButton].
 */
@Composable
fun WrBackLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    WrButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        kind = WrButtonKind.GHOST,
        size = WrButtonSize.MEDIUM,
        leading = {
            Icon(
                imageVector = WrIcons.arrowLeft,
                contentDescription = null,
                modifier = Modifier.size(WrSizes.iconSm)
            )
        }
    )
}

/** How far the arrow of [WrBackButton] sits inside its target, to line it up with the content. */
val WrBackButtonInset = (WrSizes.touchTarget - WrSizes.iconMd) / 2
