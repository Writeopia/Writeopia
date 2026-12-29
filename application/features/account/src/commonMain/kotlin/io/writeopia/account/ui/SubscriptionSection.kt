package io.writeopia.account.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.writeopia.account.di.AccountMenuKmpInjector
import io.writeopia.account.viewmodel.PaymentsUiState
import io.writeopia.account.viewmodel.StripePageState
import io.writeopia.account.viewmodel.SubscriptionUiState
import io.writeopia.account.viewmodel.SubscriptionViewModel
import io.writeopia.resources.WrStrings

/** Google Play's page of the subscriptions of the signed-in Google account, this one first. */
internal const val GOOGLE_PLAY_SUBSCRIPTIONS =
    "https://play.google.com/store/account/subscriptions?sku=writeopia_premium&package=io.writeopia"

/** Apple's page of the subscriptions of the signed-in Apple ID. */
internal const val APP_STORE_SUBSCRIPTIONS = "https://apps.apple.com/account/subscriptions"

/** The page of the store that charges the subscription; null when Stripe does. */
internal fun SubscriptionUiState.Shown.storePage(): String? = when {
    paidWithGooglePlay -> GOOGLE_PLAY_SUBSCRIPTIONS
    paidWithAppStore -> APP_STORE_SUBSCRIPTIONS
    else -> null
}

/**
 * The subscription in the account page of the desktop settings dialog (the phones have
 * [SubscriptionScreen]), shown only while one pays: its status, and "Manage
 * subscription", which opens [ManageSubscriptionDialog]. [actionButton] draws a button the way the
 * screen draws its other buttons.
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
    var managing by remember { mutableStateOf(false) }
    val textColor = MaterialTheme.colorScheme.onBackground

    if (state == SubscriptionUiState.Hidden) return

    Column(modifier) {
        Text(WrStrings.subscriptionTitle(), style = titleStyle, color = textColor)
        Spacer(Modifier.height(6.dp))

        when (val current = state) {
            SubscriptionUiState.Hidden -> Unit

            SubscriptionUiState.Loading -> SmallSpinner()

            SubscriptionUiState.LoadFailed -> {
                Text(WrStrings.subscriptionLoadFailed(), style = MaterialTheme.typography.bodySmall, color = textColor)
                Spacer(Modifier.height(6.dp))
                actionButton(WrStrings.retry(), false) { viewModel.load(signedIn) }
            }

            is SubscriptionUiState.Shown -> {
                SubscriptionStatus(current, textColor)
                Spacer(Modifier.height(6.dp))
                actionButton(WrStrings.subscriptionManage(), false) { managing = true }

                if (managing) {
                    ManageSubscriptionDialog(current, viewModel, onDismiss = { managing = false })
                }
            }
        }
    }
}

/** Active or cancelled, when it renews or ends, and whether Google Play charges it. */
@Composable
internal fun SubscriptionStatus(state: SubscriptionUiState.Shown, color: Color) {
    val subscription = state.subscription
    val endDay = subscription.periodEndText

    val lines = buildList {
        when {
            subscription.renews -> {
                add(WrStrings.subscriptionActive())
                endDay?.let { add(WrStrings.subscriptionRenewsOn(it)) }
            }

            endDay != null -> add(WrStrings.subscriptionEndsOn(endDay))
        }
        if (state.paidWithGooglePlay) add(WrStrings.subscriptionGooglePlay())
        if (state.paidWithAppStore) add(WrStrings.subscriptionAppStore())
    }
    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = color) }
}

/**
 * The status, the payments made, and the ways to change the subscription: "Manage payment" opens
 * the page of whoever charges it (Google Play, the App Store or Stripe), and a Stripe one is cancelled here too.
 */
@Composable
private fun ManageSubscriptionDialog(
    state: SubscriptionUiState.Shown,
    viewModel: SubscriptionViewModel,
    onDismiss: () -> Unit,
) {
    val payments by viewModel.payments.payments.collectAsState()
    val stripePage by viewModel.payments.stripePage.collectAsState()
    val uriHandler = LocalUriHandler.current
    var confirmCancel by remember { mutableStateOf(false) }
    var leftToManage by remember { mutableStateOf(false) }

    DisposableEffect(viewModel) {
        viewModel.payments.load()
        onDispose { viewModel.payments.close() }
    }

    // Back from the page of Stripe or Google Play, where the subscription may have changed.
    LifecycleResumeEffect(viewModel) {
        if (leftToManage) {
            leftToManage = false
            viewModel.refresh()
        }
        onPauseOrDispose { }
    }

    val opening = stripePage == StripePageState.OPENING
    val openPage = { url: String ->
        leftToManage = true
        uriHandler.openUri(url)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(WrStrings.subscriptionManage()) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                SubscriptionStatus(state, LocalContentColor.current)

                Spacer(Modifier.height(16.dp))
                Text(WrStrings.subscriptionPaymentHistory(), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                PaymentHistory(payments, state.paidWithGooglePlay, state.paidWithAppStore, onRetry = viewModel.payments::load)

                if (stripePage == StripePageState.FAILED) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        WrStrings.subscriptionManagePaymentFailed(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                if (state.canCancel || state.cancelling) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { confirmCancel = true }) {
                        Text(WrStrings.subscriptionCancel(), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !opening,
                onClick = {
                    val store = state.storePage()
                    if (store != null) {
                        openPage(store)
                    } else {
                        viewModel.payments.openStripePage(openPage)
                    }
                },
            ) {
                if (opening) SmallSpinner() else Text(WrStrings.subscriptionManagePayment())
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(WrStrings.close()) }
        },
    )

    // Cancelled: the confirmation has done its job.
    LaunchedEffect(state.canCancel, state.cancelling) {
        if (!state.canCancel && !state.cancelling) confirmCancel = false
    }

    if (confirmCancel) {
        CancelSubscriptionDialog(
            endDay = state.subscription.periodEndText,
            cancelling = state.cancelling,
            failed = state.cancelFailed,
            onConfirm = viewModel::cancelSubscription,
            onDismiss = {
                confirmCancel = false
                viewModel.dismissCancelFailure()
            },
        )
    }
}

@Composable
internal fun PaymentHistory(
    state: PaymentsUiState,
    paidWithGooglePlay: Boolean,
    paidWithAppStore: Boolean,
    onRetry: () -> Unit,
) {
    val style = MaterialTheme.typography.bodySmall

    when (state) {
        PaymentsUiState.Loading -> SmallSpinner()

        PaymentsUiState.LoadFailed -> {
            Text(WrStrings.subscriptionPaymentsFailed(), style = style)
            TextButton(onClick = onRetry) { Text(WrStrings.retry()) }
        }

        is PaymentsUiState.Loaded -> {
            state.payments.forEach { payment ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(payment.paidAtText, style = style, modifier = Modifier.weight(1f))
                    Text(payment.amountText, style = style)
                }
            }
            // Google and Apple give the backend no list of payments: they are seen there.
            if (paidWithGooglePlay) {
                Text(WrStrings.subscriptionGooglePlayPayments(), style = style)
            } else if (paidWithAppStore) {
                Text(WrStrings.subscriptionAppStorePayments(), style = style)
            } else if (state.payments.isEmpty()) {
                Text(WrStrings.subscriptionNoPayments(), style = style)
            }
        }
    }
}

@Composable
internal fun SmallSpinner() {
    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
}

@Composable
internal fun CancelSubscriptionDialog(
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
                    SmallSpinner()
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
