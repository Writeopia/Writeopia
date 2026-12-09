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
import io.writeopia.designsystem.WrTheme

/** `Divider`. */
@Composable
fun WrDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(WrTheme.colors.borderSubtle))
}

/** A divider with a word in the middle ("or"). */
@Composable
fun WrLabeledDivider(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        WrDivider(Modifier.weight(1f))
        Text(
            text = text,
            style = WrTheme.type.bodySmall,
            color = WrTheme.colors.textTertiary,
            modifier = Modifier.padding(horizontal = WrTheme.space.s200)
        )
        WrDivider(Modifier.weight(1f))
    }
}
