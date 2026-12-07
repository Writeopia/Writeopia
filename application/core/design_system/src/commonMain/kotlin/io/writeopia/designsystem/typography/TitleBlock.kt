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
import io.writeopia.designsystem.WrTheme

/** An eyebrow, a title and a subtitle on top of a screen or card, in the type scale. */
@Composable
fun WrTitleBlock(
    title: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    subtitle: String? = null,
    eyebrowColor: Color = WrTheme.colors.textTertiary,
    titleStyle: TextStyle = WrTheme.type.headingLarge,
    centered: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val align = if (centered) TextAlign.Center else TextAlign.Start
        if (eyebrow != null) {
            Text(text = eyebrow.uppercase(), style = WrTheme.type.overline, color = eyebrowColor, textAlign = align)
        }
        Text(text = title, style = titleStyle, color = WrTheme.colors.textPrimary, textAlign = align)
        if (subtitle != null) {
            Text(text = subtitle, style = WrTheme.type.bodyMedium, color = WrTheme.colors.textSecondary, textAlign = align)
        }
    }
}
