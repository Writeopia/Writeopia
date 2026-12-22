package io.writeopia.designsystem.cards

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
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii

/** The card the onboarding steps sit in on a large screen: raised, bordered, 32 dp inside. */
@Composable
fun WrCard(
    modifier: Modifier = Modifier,
    padding: Dp = WrSpacing.s400,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(WrRadii.xl)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrElevation(shape, raised = true)
            .background(WriteopiaTheme.palette.bgRaised, shape)
            .border(1.dp, WriteopiaTheme.palette.borderSubtle, shape)
            .padding(padding),
        content = content
    )
}

/**
 * `elevation/raised` or `elevation/dialog`: two soft shadows, as one Compose shadow, in the
 * shadow colors of the current `WriteopiaTheme.palette` (light or dark).
 */
@Composable
fun Modifier.wrElevation(shape: androidx.compose.ui.graphics.Shape, raised: Boolean): Modifier =
    shadow(
        elevation = if (raised) 1.dp else 12.dp,
        shape = shape,
        clip = false,
        ambientColor = WriteopiaTheme.palette.shadowAmbient,
        spotColor = WriteopiaTheme.palette.shadowKey,
    )
