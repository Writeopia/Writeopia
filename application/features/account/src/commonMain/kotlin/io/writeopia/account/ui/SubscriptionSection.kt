package io.writeopia.account.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.writeopia.account.di.AccountMenuKmpInjector
import io.writeopia.account.viewmodel.SubscriptionUiState
import io.writeopia.account.viewmodel.SubscriptionViewModel
import io.writeopia.resources.WrStrings

/** Google Play's page of the subscriptions of the signed-in Google account, this one first. */
private const val GOOGLE_PLAY_SUBSCRIPTIONS =
    "https://play.google.com/store/account/subscriptions?sku=writeopia_premium&package=io.writeopia"

/**
 * The subscription in the account settings, shown only while one pays: when it renews, or until
 * when premium stays once cancelled. A Stripe subscription is cancelled here (it stops renewing),
 * a Google Play one is managed in Google Play. [actionButton] draws a button the way the screen
 * draws its other buttons.
 */
@Composable
fun SubscriptionSection(
    signedIn: Boolean,
    titleStyle: TextStyle,
    actionButton: @Composable (text: String, destructive: Boolean, onClick: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SubscriptionViewModel = AccountMenuKmpInjector.singleton().provideSubscriptionViewModel(),
) {
    LaunchedEffect(signedIn) { viewModel.load(signedIn) }

    val state by viewModel.state.collectAsState()
    var confirmCancel by remember { mutableStateOf(false) }
    val textColor = MaterialTheme.colorScheme.onBackground

    when (val current = state) {
        SubscriptionUiState.Hidden, SubscriptionUiState.Loading -> Unit

        SubscriptionUiState.LoadFailed -> Column(modifier) {
            Text(WrStrings.subscriptionTitle(), style = titleStyle, color = textColor)
            Spacer(Modifier.height(6.dp))
            Text(WrStrings.subscriptionLoadFailed(), style = MaterialTheme.typography.bodySmall, color = textColor)
            Spacer(Modifier.height(6.dp))
            actionButton(WrStrings.retry(), false) { viewModel.load(signedIn) }
        }

        is SubscriptionUiState.Shown -> Column(modifier) {
            val subscription = current.subscription
            val endDay = subscription.periodEndText

            Text(WrStrings.subscriptionTitle(), style = titleStyle, color = textColor)
            Spacer(Modifier.height(6.dp))

            val status = when {
                current.paidWithGooglePlay -> WrStrings.subscriptionGooglePlay()
                endDay == null -> null
                subscription.renews -> WrStrings.subscriptionRenewsOn(endDay)
                else -> WrStrings.subscriptionEndsOn(endDay)
            }
            status?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = textColor)
                Spacer(Modifier.height(6.dp))
            }

            if (current.paidWithGooglePlay) {
                val uriHandler = LocalUriHandler.current
                actionButton(WrStrings.subscriptionManageGooglePlay(), false) {
                    uriHandler.openUri(GOOGLE_PLAY_SUBSCRIPTIONS)
                }
            } else if (current.canCancel || current.cancelling) {
                actionButton(WrStrings.subscriptionCancel(), true) { confirmCancel = true }
            }

            // Cancelled: the dialog has done its job.
            LaunchedEffect(current.canCancel, current.cancelling) {
                if (!current.canCancel && !current.cancelling) confirmCancel = false
            }

            if (confirmCancel) {
                CancelSubscriptionDialog(
                    endDay = endDay,
                    cancelling = current.cancelling,
                    failed = current.cancelFailed,
                    onConfirm = viewModel::cancelSubscription,
                    onDismiss = {
                        confirmCancel = false
                        viewModel.dismissCancelFailure()
                    },
                )
            }
        }
    }
}

@Composable
private fun CancelSubscriptionDialog(
    endDay: String?,
    cancelling: Boolean,
    failed: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!cancelling) onDismiss() },
        title = { Text(WrStrings.subscriptionCancelTitle()) },
        text = {
            Column {
                Text(
                    if (endDay != null) {
                        WrStrings.subscriptionCancelMessage(endDay)
                    } else {
                        WrStrings.subscriptionCancelMessageNoDate()
                    }
                )
                if (failed && !cancelling) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        WrStrings.subscriptionCancelFailed(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !cancelling) {
                if (cancelling) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(WrStrings.subscriptionCancel(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !cancelling) {
                Text(WrStrings.subscriptionKeep())
            }
        },
    )
}
