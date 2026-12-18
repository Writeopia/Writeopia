package io.writeopia.designsystem.typography

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing

/** An eyebrow, a title and a subtitle on top of a screen or card, in the type scale. */
@Composable
fun WrTitleBlock(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    eyebrowColor: Color = WriteopiaTheme.palette.textTertiary,
    titleStyle: TextStyle = WrTypography.headingLarge,
    centered: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(WrSpacing.s100),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val align = if (centered) TextAlign.Center else TextAlign.Start
        if (eyebrow != null) {
            Text(text = eyebrow.uppercase(), style = WrTypography.overline, color = eyebrowColor, textAlign = align)
        }
        Text(text = title, style = titleStyle, color = WriteopiaTheme.palette.textPrimary, textAlign = align)
        if (subtitle != null) {
            Text(text = subtitle, style = WrTypography.bodyMedium, color = WriteopiaTheme.palette.textSecondary, textAlign = align)
        }
    }
}
