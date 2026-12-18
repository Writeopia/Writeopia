package io.writeopia.designsystem.feedback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/** `EmptyState`: an icon in a tile, a title, a description and optional actions, centered. */
@Composable
fun WrEmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = WriteopiaTheme.palette
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = WrSpacing.s600),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = WrSpacing.s100)
                .size(WrSizes.controlXl)
                .background(colors.bgHover, RoundedCornerShape(WrRadii.lg)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = colors.iconSecondary, modifier = Modifier.size(WrSizes.iconMd))
        }
        Text(title, style = WrTypography.headingSmall, color = colors.textPrimary, textAlign = TextAlign.Center)
        if (description != null) {
            Text(description, style = WrTypography.bodySmall, color = colors.textSecondary, textAlign = TextAlign.Center)
        }
        if (actions != null) {
            Row(
                modifier = Modifier.padding(top = WrSpacing.s100),
                horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100),
                content = actions
            )
        }
    }
}
