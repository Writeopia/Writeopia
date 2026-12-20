package io.writeopia.designsystem.forms

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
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
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/** A label above a field, with an optional link at its end. */
@Composable
fun WrField(
    label: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
    field: @Composable () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
        FieldLabelRow(label = label, trailing = trailing)
        CompositionLocalProvider(LocalWrFieldLabel provides label, content = field)
    }
}

/**
 * The label of a field and what sits at its end (a link such as "Forgot password?"). Each gets
 * its own width, so a long label wraps instead of running under the link; when the label would
 * get less than half the row, the link goes under it. The label alone sets the height: the
 * link's 48 dp touch target spills over the space around the row instead of making it taller.
 */
@Composable
private fun FieldLabelRow(label: String, trailing: @Composable RowScope.() -> Unit) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            // The field carries the label itself (it stays once the placeholder is gone), so
            // the visible one is not read twice.
            Text(
                text = label,
                style = WrTypography.labelLarge,
                color = WriteopiaTheme.palette.textSecondary,
                modifier = Modifier.clearAndSetSemantics {}
            )
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val labelMeasurable = measurables[0]
        val trailingPlaceable = measurables[1].measure(Constraints(maxWidth = width))
        val gap = if (trailingPlaceable.width > 0) WrSpacing.s100.roundToPx() else 0
        val besideWidth = (width - trailingPlaceable.width - gap).coerceAtLeast(0)
        val fitsBeside = trailingPlaceable.width == 0 ||
            labelMeasurable.maxIntrinsicWidth(Constraints.Infinity) <= besideWidth ||
            besideWidth >= width / 2

        if (fitsBeside) {
            val labelPlaceable = labelMeasurable.measure(Constraints(maxWidth = besideWidth))
            val height = labelPlaceable.height
            layout(width, height) {
                labelPlaceable.place(0, 0)
                trailingPlaceable.place(width - trailingPlaceable.width, (height - trailingPlaceable.height) / 2)
            }
        } else {
            val labelPlaceable = labelMeasurable.measure(Constraints(maxWidth = width))
            val height = labelPlaceable.height + trailingPlaceable.height
            layout(width, height) {
                labelPlaceable.place(0, 0)
                trailingPlaceable.place(0, labelPlaceable.height)
            }
        }
    }
}

/** The label of the [WrField] around a [WrTextField], for screen readers. */
private val LocalWrFieldLabel = compositionLocalOf<String?> { null }

/**
 * The text field: 48 dp, 8 dp corners, the accent border while focused. A password field
 * gets the eye to show what was typed.
 */
@Composable
fun WrTextField(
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
    textStyle: TextStyle = WrTypography.bodyLarge,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = WriteopiaTheme.palette
    val fieldLabel = LocalWrFieldLabel.current
    val interaction = remember { MutableInteractionSource() }
    val isFocused by interaction.collectIsFocusedAsState()
    var revealed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(WrRadii.md)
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
                    .heightIn(min = WrSizes.touchTarget)
                    .background(colors.bgRaised, shape)
                    .border(if (isFocused || isError) 1.5.dp else 1.dp, borderColor, shape)
                    .padding(start = WrSpacing.s150, end = if (isPassword || trailing != null) 0.dp else WrSpacing.s150),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = colors.iconTertiary,
                        modifier = Modifier.padding(end = WrSpacing.s100).size(WrSizes.iconSm)
                    )
                }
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
                            .size(WrSizes.touchTarget)
                            .clip(CircleShape)
                            .clickable(enabled = enabled, role = Role.Button) { revealed = !revealed },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (revealed) WrIcons.visibilityOff else WrIcons.visibilityOn,
                            contentDescription = if (revealed) WrStrings.hidePassword() else WrStrings.showPassword(),
                            tint = colors.iconSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    )
}
