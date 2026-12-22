package io.writeopia.designsystem.icons

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrRadii

/** A tile with an icon, like the space cards' (40 dp, 12 dp corners). */
@Composable
fun WrIconTile(icon: ImageVector, accent: Boolean, modifier: Modifier = Modifier) {
    val colors = WriteopiaTheme.palette
    Box(
        modifier = modifier
            .size(40.dp)
            .background(if (accent) colors.accentSubtle else colors.bgHover, RoundedCornerShape(WrRadii.lg)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (accent) colors.accent else colors.iconPrimary, modifier = Modifier.size(20.dp))
    }
}
