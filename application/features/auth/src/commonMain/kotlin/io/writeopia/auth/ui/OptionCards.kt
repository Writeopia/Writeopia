package io.writeopia.auth.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.forms.WrRadio

internal enum class OptionIconStyle { NEUTRAL, AI }

/**
 * `OptionCard`: one choice among a few (which AI answers): a radio, an icon, a title, a
 * description, an optional status and meta line, and an optional action of its own at the end.
 */
@Composable
internal fun OptionCard(
    title: String,
    description: String,
    icon: ImageVector,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    iconStyle: OptionIconStyle = OptionIconStyle.NEUTRAL,
    status: (@Composable () -> Unit)? = null,
    meta: String? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = WrTheme.colors
    val shape = RoundedCornerShape(WrTheme.radius.lg)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val border by animateColorAsState(
        when {
            selected -> colors.accent
            hovered -> colors.borderStrong
            else -> colors.borderDefault
        },
        tween(150)
    )
    val background by animateColorAsState(if (selected) colors.accentSubtle else colors.bgRaised, tween(150))

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background, shape)
            .border(if (selected) 1.5.dp else 1.dp, border, shape)
            .hoverable(interaction)
            .padding(WrTheme.space.s200),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s150)
    ) {
        // The choice itself is the control, so the trailing action stays its own.
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(WrTheme.radius.md))
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s150)
        ) {
            WrRadio(selected = selected, modifier = Modifier.padding(top = 2.dp))

            Box(
                modifier = Modifier
                    .size(WrTheme.size.controlMd)
                    .background(
                        if (iconStyle == OptionIconStyle.AI) colors.aiSubtle else colors.bgHover,
                        RoundedCornerShape(WrTheme.radius.md)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (iconStyle == OptionIconStyle.AI) colors.ai else colors.iconSecondary,
                    modifier = Modifier.size(WrTheme.size.iconSm)
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)) {
                Text(title, style = WrTheme.type.headingSmall, color = colors.textPrimary)
                Text(description, style = WrTheme.type.bodySmall, color = colors.textSecondary)

                if (status != null || meta != null) {
                    Row(
                        modifier = Modifier.padding(top = WrTheme.space.s50),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
                    ) {
                        status?.invoke()
                        if (meta != null) {
                            Text(
                                meta,
                                style = WrTheme.type.code,
                                color = colors.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        action?.invoke(this)
    }
}

/** `WorkspaceRow`: one workspace of a list, its initial in an accent tile; [badge] marks one. */
@Composable
internal fun WorkspaceRow(
    name: String,
    meta: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null,
) {
    val colors = WrTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .hoverable(interaction)
            .background(if (hovered) colors.bgHover else Color.Transparent)
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = WrTheme.space.s200, vertical = WrTheme.space.s150),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s150)
    ) {
        Box(
            modifier = Modifier
                .size(WrTheme.size.controlMd)
                .background(colors.accent, RoundedCornerShape(WrTheme.radius.md)),
            contentAlignment = Alignment.Center
        ) {
            Text(name.take(1).uppercase(), style = WrTheme.type.labelMedium, color = colors.textOnAccent)
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name,
                style = WrTheme.type.labelMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(meta, style = WrTheme.type.bodySmall, color = colors.textTertiary, maxLines = 1)
        }

        badge?.invoke()

        Icon(
            imageVector = WrIcons.smallArrowRight,
            contentDescription = null,
            tint = colors.iconTertiary,
            modifier = Modifier.size(WrTheme.size.iconSm)
        )
    }
}
