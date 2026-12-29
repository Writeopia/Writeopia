package io.writeopia.account.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.writeopia.account.di.AccountMenuKmpInjector
import io.writeopia.account.viewmodel.StripePageState
import io.writeopia.account.viewmodel.SubscriptionUiState
import io.writeopia.account.viewmodel.SubscriptionViewModel
import io.writeopia.resources.WrStrings

/**
 * The subscription screen, opened from "Subscription" in the account settings: the status, the
 * payments made, and "Manage subscription", which opens the page of whoever charges it (Google
 * Play or Stripe). A Stripe one is cancelled here too. For the phones;
 * the page around it has the title, the scroll and the way back.
 */
@Composable
fun SubscriptionScreen(
    modifier: Modifier = Modifier,
    viewModel: SubscriptionViewModel = AccountMenuKmpInjector.singleton().provideSubscriptionViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val payments by viewModel.payments.payments.collectAsState()
    // Before the first read the state is Hidden, which here would say there is no subscription.
    var started by remember { mutableStateOf(false) }
    var leftToManage by remember { mutableStateOf(false) }

    DisposableEffect(viewModel) {
        viewModel.load(signedIn = true)
        started = true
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

    val shown = state as? SubscriptionUiState.Shown

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Column(modifier.fillMaxWidth()) {
            SectionTitle(WrStrings.subscriptionStatus())
            when (val current = state) {
                SubscriptionUiState.Loading -> SmallSpinner()

                SubscriptionUiState.LoadFailed -> {
                    Text(WrStrings.subscriptionLoadFailed(), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { viewModel.load(signedIn = true) }) { Text(WrStrings.retry()) }
                }

                SubscriptionUiState.Hidden -> if (started) {
                    Text(WrStrings.obNoSubscriptionYet(), style = MaterialTheme.typography.bodySmall)
                } else {
                    SmallSpinner()
                }

                is SubscriptionUiState.Shown -> SubscriptionStatus(current, LocalContentColor.current)
            }

            Spacer(Modifier.height(24.dp))

            SectionTitle(WrStrings.subscriptionPaymentHistory())
            PaymentHistory(
                payments,
                paidWithGooglePlay = shown?.paidWithGooglePlay == true,
                paidWithAppStore = shown?.paidWithAppStore == true,
                onRetry = viewModel.payments::load,
            )

            if (shown != null) {
                Spacer(Modifier.height(24.dp))
                ManageSubscription(shown, viewModel, onLeave = { leftToManage = true })
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
}

/** "Manage subscription", and the cancellation of a Stripe one that still renews. */
@Composable
private fun ManageSubscription(
    state: SubscriptionUiState.Shown,
    viewModel: SubscriptionViewModel,
    onLeave: () -> Unit,
) {
    val stripePage by viewModel.payments.stripePage.collectAsState()
    val uriHandler = LocalUriHandler.current
    var confirmCancel by remember { mutableStateOf(false) }

    val opening = stripePage == StripePageState.OPENING
    val openPage = { url: String ->
        onLeave()
        uriHandler.openUri(url)
    }

    Button(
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
        if (opening) SmallSpinner() else Text(WrStrings.subscriptionManage())
    }

    if (stripePage == StripePageState.FAILED) {
        Text(
            WrStrings.subscriptionManagePaymentFailed(),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }

    if (state.canCancel || state.cancelling) {
        TextButton(onClick = { confirmCancel = true }) {
            Text(WrStrings.subscriptionCancel(), color = MaterialTheme.colorScheme.error)
        }
    }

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
