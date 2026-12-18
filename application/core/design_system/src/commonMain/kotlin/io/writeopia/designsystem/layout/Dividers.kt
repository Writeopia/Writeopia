package io.writeopia.designsystem.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing

/** `Divider`. */
@Composable
fun WrDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(WriteopiaTheme.palette.borderSubtle))
}

/** A divider with a word in the middle ("or"). */
@Composable
fun WrLabeledDivider(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WrDivider(Modifier.weight(1f))
        Text(
            text = text,
            style = WrTypography.bodySmall,
            color = WriteopiaTheme.palette.textTertiary,
            modifier = Modifier.padding(horizontal = WrSpacing.s200)
        )
        WrDivider(Modifier.weight(1f))
    }
}
