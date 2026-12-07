package io.writeopia.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.designsystem.WrTheme

/** The card the onboarding steps sit in on a large screen: raised, bordered, 32 dp inside. */
@Composable
fun WrCard(
    modifier: Modifier = Modifier,
    padding: Dp = WrTheme.space.s400,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(WrTheme.radius.xl)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrElevation(shape, raised = true)
            .background(WrTheme.colors.bgRaised, shape)
            .border(1.dp, WrTheme.colors.borderSubtle, shape)
            .padding(padding),
        content = content
    )
}

/**
 * `elevation/raised` or `elevation/dialog`: two soft shadows, as one Compose shadow, in the
 * shadow colors of the current [WrTheme] (light or dark).
 */
@Composable
fun Modifier.wrElevation(shape: androidx.compose.ui.graphics.Shape, raised: Boolean): Modifier =
    shadow(
        elevation = if (raised) 1.dp else 12.dp,
        shape = shape,
        clip = false,
        ambientColor = WrTheme.colors.shadowAmbient,
        spotColor = WrTheme.colors.shadowKey,
    )
