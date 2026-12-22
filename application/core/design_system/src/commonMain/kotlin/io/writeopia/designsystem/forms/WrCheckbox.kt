package io.writeopia.designsystem.forms

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/** `Checkbox`: an 18 dp box in a touch-sized target, the accent when on. */
@Composable
fun WrCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = WriteopiaTheme.palette
    val shape = RoundedCornerShape(WrRadii.sm)
    val fill by animateColorAsState(if (checked) colors.accent else colors.bgRaised, tween(120))
    val border by animateColorAsState(if (checked) colors.accent else colors.borderStrong, tween(120))

    Box(
        modifier = modifier
            .size(WrSizes.touchTarget)
            .clip(CircleShape)
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(fill, shape)
                .border(1.dp, border, shape),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(WrIcons.check, contentDescription = null, tint = colors.textOnAccent, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** `Radio`: a 16 dp ring, thick in the accent when on. Only drawn: the row around it is the control. */
@Composable
fun WrRadio(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = WriteopiaTheme.palette
    Box(
        modifier = modifier
            .size(16.dp)
            .background(colors.bgRaised, CircleShape)
            .border(if (selected) 5.dp else 1.5.dp, if (selected) colors.accent else colors.borderStrong, CircleShape)
            .background(Color.Transparent)
    )
}
