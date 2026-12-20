package io.writeopia.account.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.writeopia.analytics.TrackingConsent
import io.writeopia.analytics.TrackingConsentController
import io.writeopia.analytics.TrackingConsentState
import io.writeopia.resources.WrStrings

/**
 * Asks the online user, once, whether usage events may be sent (LGPD/GDPR opt-in). It can't be
 * dismissed without an answer, and both answers weigh the same: nothing is sent until "Allow".
 */
@Composable
fun TrackingConsentDialog(controller: TrackingConsentController = TrackingConsent.controller) {
    val state by controller.state.collectAsState()
    if (state !is TrackingConsentState.Undecided) return

    AlertDialog(
        onDismissRequest = {},
        title = { Text(WrStrings.trackingConsentTitle()) },
        text = { Text(WrStrings.trackingConsentText()) },
        confirmButton = {
            TextButton(onClick = { controller.decide(granted = true) }) {
                Text(WrStrings.trackingConsentAllow())
            }
        },
        dismissButton = {
            TextButton(onClick = { controller.decide(granted = false) }) {
                Text(WrStrings.trackingConsentDeny())
            }
        },
    )
}

/** The switch of the settings that changes the answer later. Hidden without an online user. */
@Composable
fun TrackingConsentSection(
    modifier: Modifier = Modifier,
    controller: TrackingConsentController = TrackingConsent.controller,
) {
    val state by controller.state.collectAsState()
    if (state == TrackingConsentState.NoUser) return
    val textColor = MaterialTheme.colorScheme.onBackground

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                WrStrings.trackingConsentSetting(),
                style = MaterialTheme.typography.bodyLarge,
                color = textColor,
                modifier = Modifier.weight(1F)
            )
            Switch(
                checked = (state as? TrackingConsentState.Decided)?.granted == true,
                onCheckedChange = { granted -> controller.decide(granted) }
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            WrStrings.trackingConsentText(),
            style = MaterialTheme.typography.bodySmall,
            color = textColor
        )
    }
}
