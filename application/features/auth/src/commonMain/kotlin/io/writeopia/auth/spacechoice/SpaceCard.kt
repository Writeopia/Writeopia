package io.writeopia.auth.spacechoice

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.cards.wrElevation
import io.writeopia.designsystem.feedback.WrCheckItem
import io.writeopia.designsystem.feedback.WrChip
import io.writeopia.designsystem.icons.WrIconTile
import io.writeopia.designsystem.layout.WrDivider
import io.writeopia.designsystem.typography.WrTitleBlock
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How much of a [SpaceCard] is drawn, so both spaces fit on one screen whatever its size. */
internal enum class SpaceCardDensity {
    /** Everything: the models, the benefits, the action and its footnote (desktop, tablet). */
    REGULAR,

    /** The title block and the action, without the models and the benefits. */
    COMPACT,

    /** One row: the icon, the eyebrow, the title, the description, the status and a chevron (phone). */
    ROW
}

/** Longer than this, a press is a hold (the preview), not a tap. */
private const val HOLD_MILLIS = 400L

/**
 * `SpaceCard`: one of the two spaces of "Choose your space". The whole card is the action. With
 * a pointer, hovering highlights it (its action turns primary) and [onHoverChange] lets the
 * screen dim the other card; on a touch screen holding it down does the same for as long as
 * the finger stays, and lifting it after a hold only ends the preview.
 */
@Composable
internal fun SpaceCard(
    eyebrow: String,
    title: String,
    description: String,
    icon: ImageVector,
    accent: Boolean,
    status: @Composable () -> Unit,
    actionTitle: String,
    footnote: String,
    highlighted: Boolean,
    dimmed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    models: List<String> = emptyList(),
    modelsTitle: String = "",
    benefits: List<String> = emptyList(),
    density: SpaceCardDensity = SpaceCardDensity.REGULAR,
    onHoverChange: (Boolean) -> Unit = {},
) {
    val colors = WrTheme.colors
    val shape = RoundedCornerShape(WrTheme.radius.xl)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val currentOnHover by rememberUpdatedState(onHoverChange)
    val currentOnClick by rememberUpdatedState(onClick)
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(hovered) { currentOnHover(hovered) }

    val border by animateColorAsState(if (highlighted) colors.accent else colors.borderDefault, tween(200))
    val alpha by animateFloatAsState(if (dimmed) 0.6f else 1f, tween(200))
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, tween(150))

    Column(
        modifier = modifier
            .scale(scale)
            .alpha(alpha)
            .wrElevation(shape, raised = !highlighted)
            .background(colors.bgRaised, shape)
            .border(if (highlighted) 2.dp else 1.dp, border, shape)
            .hoverable(interaction)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        var previewing = false
                        val hold: Job = scope.launch {
                            delay(HOLD_MILLIS)
                            previewing = true
                            currentOnHover(true)
                        }
                        val released = tryAwaitRelease()
                        hold.cancel()
                        pressed = false
                        if (previewing) {
                            currentOnHover(false)
                        } else if (released) {
                            currentOnClick()
                        }
                    }
                )
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = actionTitle
                onClick {
                    currentOnClick()
                    true
                }
            }
            .padding(
                when (density) {
                    SpaceCardDensity.REGULAR -> WrTheme.space.s400
                    else -> WrTheme.space.s300
                }
            )
    ) {
        if (density == SpaceCardDensity.ROW) {
            RowContent(eyebrow, title, description, icon, accent, status, footnote, highlighted)
        } else {
            StackedContent(
                eyebrow = eyebrow,
                title = title,
                description = description,
                icon = icon,
                accent = accent,
                status = status,
                actionTitle = actionTitle,
                footnote = footnote,
                highlighted = highlighted,
                models = models,
                modelsTitle = modelsTitle,
                benefits = benefits,
                compact = density == SpaceCardDensity.COMPACT,
            )
        }
    }
}

@Composable
private fun eyebrowColor(accent: Boolean) = if (accent) WrTheme.colors.accent else WrTheme.colors.textTertiary

/** The phone's card: one row, read at a glance, both spaces on the first screen. */
@Composable
private fun RowContent(
    eyebrow: String,
    title: String,
    description: String,
    icon: ImageVector,
    accent: Boolean,
    status: @Composable () -> Unit,
    footnote: String,
    highlighted: Boolean,
) {
    val colors = WrTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s200)) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s200)) {
                WrIconTile(icon = icon, accent = accent)
                Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)) {
                    Text(eyebrow.uppercase(), style = WrTheme.type.overline, color = eyebrowColor(accent))
                    Text(title, style = WrTheme.type.headingSmall, color = colors.textPrimary)
                }
            }
            Text(
                description,
                style = WrTheme.type.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = WrTheme.space.s200)
            )
            FlowRow(
                modifier = Modifier.padding(top = WrTheme.space.s200),
                horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100),
                verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                status()
                Text(footnote, style = WrTheme.type.bodySmall, color = colors.textTertiary)
            }
        }

        Icon(
            imageVector = WrIcons.smallArrowRight,
            contentDescription = null,
            tint = if (highlighted) colors.accent else colors.iconSecondary,
            modifier = Modifier.size(WrTheme.size.iconMd)
        )
    }
}

@Composable
private fun ColumnScope.StackedContent(
    eyebrow: String,
    title: String,
    description: String,
    icon: ImageVector,
    accent: Boolean,
    status: @Composable () -> Unit,
    actionTitle: String,
    footnote: String,
    highlighted: Boolean,
    models: List<String>,
    modelsTitle: String,
    benefits: List<String>,
    compact: Boolean,
) {
    val colors = WrTheme.colors

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WrIconTile(icon = icon, accent = accent)
        Spacer(Modifier.weight(1f))
        status()
    }

    WrTitleBlock(
        title = title,
        eyebrow = eyebrow,
        subtitle = description,
        eyebrowColor = eyebrowColor(accent),
        titleStyle = if (compact) WrTheme.type.headingMedium else WrTheme.type.headingLarge,
        modifier = Modifier.padding(top = if (compact) WrTheme.space.s200 else WrTheme.space.s300)
    )

    if (!compact && models.isNotEmpty()) {
        Text(
            modelsTitle.uppercase(),
            style = WrTheme.type.overline,
            color = colors.textTertiary,
            modifier = Modifier.padding(top = WrTheme.space.s300)
        )
        FlowRow(
            modifier = Modifier.padding(top = WrTheme.space.s100),
            horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100),
            verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
        ) {
            models.forEach { WrChip(it) }
        }
    }

    if (!compact && benefits.isNotEmpty()) {
        WrDivider(Modifier.padding(vertical = WrTheme.space.s300))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            benefits.forEach { WrCheckItem(it) }
        }
    }

    // Cards side by side share a height: the actions line up at the bottom.
    Spacer(Modifier.weight(1f))
    Spacer(Modifier.height(if (compact) WrTheme.space.s300 else WrTheme.space.s400))

    // Only drawn: the whole card is the action.
    WrButton(
        text = actionTitle,
        onClick = null,
        kind = if (highlighted) WrButtonKind.PRIMARY else WrButtonKind.SECONDARY,
        fillsWidth = true,
    )

    Text(
        footnote,
        style = WrTheme.type.bodySmall,
        color = colors.textTertiary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = WrTheme.space.s100)
    )
}
