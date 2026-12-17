package io.writeopia.auth.paywall

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.writeopia.billing.store.StoreBilling
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.flow.StateFlow

/** The download page of the desktop and mobile apps. */
const val APPS_DOWNLOAD_URL = "https://writeopia.io/download"

/**
 * Asks a user who signed in but is not premium to subscribe. Signing out leads back to the space
 * choice, where the free offline space is; on the web, which has none, the native apps are
 * recommended instead.
 */
@Composable
fun PaywallScreen(
    stateFlow: StateFlow<PaywallState>,
    isWeb: Boolean,
    onPremium: () -> Unit,
    onCheckAgain: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    onStoreAvailable: (StoreBilling) -> Unit = {},
    onSubscribe: () -> Unit = {},
    onSubscribeWithStripe: (openUrl: (String) -> Unit) -> Unit = {},
) {
    val state by stateFlow.collectAsState()
    val uriHandler = LocalUriHandler.current

    // Google Play on Android: the subscription is bought there, never with Stripe.
    val store = rememberStoreBilling()
    LaunchedEffect(store) {
        if (store != null) onStoreAvailable(store)
    }

    LaunchedEffect(state.premium) {
        if (state.premium) onPremium()
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (state.premium || (state.checking && !state.answered && !state.failed)) {
            // Nothing to offer until the first answer: a premium user only sees this.
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        } else {
            PaywallContent(
                state = state,
                isWeb = isWeb,
                onCheckAgain = onCheckAgain,
                onSubscribe = if (state.canSubscribe) {
                    onSubscribe
                } else {
                    { onSubscribeWithStripe(uriHandler::openUri) }
                },
                onSignOut = onSignOut,
            )
        }
    }
}

@Composable
private fun PaywallContent(
    state: PaywallState,
    isWeb: Boolean,
    onCheckAgain: () -> Unit,
    onSubscribe: () -> Unit,
    onSignOut: () -> Unit,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 460.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = 80.dp, bottom = 40.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            WrStrings.paywallTitle(),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            WrStrings.paywallMessage(),
            color = WriteopiaTheme.colorScheme.textLighter,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(20.dp))

        Benefits()

        state.monthlyPrice?.let { price ->
            Spacer(modifier = Modifier.height(24.dp))

            Text(
                WrStrings.paywallPrice(price),
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        CheckStatus(state)

        if (state.canSubscribe) {
            Subscription(state, state.purchasing, WrStrings.paywallStoreTerms(), onSubscribe, onCheckAgain)
        } else if (state.canCheckout) {
            Subscription(state, state.openingCheckout, WrStrings.paywallStripeTerms(), onSubscribe, onCheckAgain)
        } else {
            CheckAgainButton(state, onCheckAgain)
        }

        if (isWeb) {
            Spacer(modifier = Modifier.height(32.dp))
            NativeAppsAlternative()
        }

        Spacer(modifier = Modifier.height(24.dp))

        TextButton(onClick = onSignOut) {
            Text(WrStrings.logout(), color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Asks the backend again: the only way on where the app doesn't sell the subscription. */
@Composable
private fun CheckAgainButton(state: PaywallState, onCheckAgain: () -> Unit) {
    TextButton(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.large)
            .fillMaxWidth(),
        onClick = onCheckAgain,
        enabled = !state.checking
    ) {
        if (state.checking) {
            CircularProgressIndicator(
                modifier = Modifier.padding(end = 8.dp).size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
        Text(
            text = if (state.failed) WrStrings.retry() else WrStrings.paywallCheckAgain(),
            color = MaterialTheme.colorScheme.onPrimary
        )
    }
}

/**
 * Buying through the store, or through Stripe Checkout in the browser: the purchase first, then
 * the check again for a subscription bought earlier (another device, a payment that was pending).
 * [inProgress]: the purchase sheet or the Checkout page is being opened.
 */
@Composable
private fun Subscription(
    state: PaywallState,
    inProgress: Boolean,
    terms: String,
    onSubscribe: () -> Unit,
    onCheckAgain: () -> Unit,
) {
    val busy = inProgress || state.checking

    TextButton(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary, shape = MaterialTheme.shapes.large)
            .fillMaxWidth(),
        onClick = onSubscribe,
        enabled = !busy
    ) {
        if (inProgress) {
            CircularProgressIndicator(
                modifier = Modifier.padding(end = 8.dp).size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
        Text(text = WrStrings.paywallSubscribe(), color = MaterialTheme.colorScheme.onPrimary)
    }

    Spacer(modifier = Modifier.height(8.dp))

    // The price, the period and how to cancel must be clear before buying (Play asks it).
    Text(
        terms,
        color = WriteopiaTheme.colorScheme.textLighter,
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center
    )

    Spacer(modifier = Modifier.height(12.dp))

    TextButton(onClick = onCheckAgain, enabled = !busy) {
        Text(
            text = if (state.failed) WrStrings.retry() else WrStrings.paywallCheckAgain(),
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/** What the subscription brings: the reasons to subscribe. */
@Composable
private fun Benefits() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Benefit(WrIcons.sync, WrStrings.paywallBenefitSync(), WrStrings.paywallBenefitSyncDesc())
        Benefit(WrIcons.ai, WrStrings.paywallBenefitAi(), WrStrings.paywallBenefitAiDesc())
        Benefit(WrIcons.group, WrStrings.paywallBenefitTeam(), WrStrings.paywallBenefitTeamDesc())
        Benefit(WrIcons.cloudSync, WrStrings.paywallBenefitBackup(), WrStrings.paywallBenefitBackupDesc())
    }
}

@Composable
private fun Benefit(icon: ImageVector, title: String, description: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(22.dp)
        )

        Spacer(modifier = Modifier.width(14.dp))

        Column {
            Text(
                title,
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                description,
                color = WriteopiaTheme.colorScheme.textLighter,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun CheckStatus(state: PaywallState) {
    val message = when {
        state.signOutFailed -> WrStrings.unknownError()
        state.checking -> WrStrings.paywallChecking()
        state.purchaseMessage != null -> when (state.purchaseMessage) {
            PurchaseMessage.PENDING -> WrStrings.paywallPurchasePending()
            PurchaseMessage.FAILED -> WrStrings.paywallPurchaseFailed()
            PurchaseMessage.NOT_CONFIRMED -> WrStrings.paywallPurchaseNotConfirmed()
            PurchaseMessage.NOT_ACTIVE -> WrStrings.paywallPurchaseNotActive()
            PurchaseMessage.OTHER_ACCOUNT -> WrStrings.paywallPurchaseOtherAccount()
        }
        state.checkoutFailed -> WrStrings.paywallCheckoutFailed()
        state.failed -> WrStrings.paywallError()
        state.stillNotPremium -> WrStrings.paywallStillNotPremium()
        state.checkoutOpened -> WrStrings.paywallCheckoutOpened()
        else -> null
    } ?: return

    val isError = state.signOutFailed ||
        (state.failed && !state.checking) ||
        state.checkoutFailed ||
        state.purchaseMessage == PurchaseMessage.FAILED ||
        state.purchaseMessage == PurchaseMessage.OTHER_ACCOUNT

    Text(
        message,
        color = if (isError) {
            MaterialTheme.colorScheme.error
        } else {
            WriteopiaTheme.colorScheme.textLighter
        },
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(bottom = 12.dp)
    )
}

@Composable
private fun NativeAppsAlternative() {
    val shape = MaterialTheme.shapes.large
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            WrStrings.paywallFreeTitle(),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Text(
            WrStrings.paywallFreeWeb(),
            color = WriteopiaTheme.colorScheme.textLighter,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )

        TextButton(
            modifier = Modifier
                .border(1.dp, MaterialTheme.colorScheme.primary, shape)
                .fillMaxWidth(),
            onClick = { uriHandler.openUri(APPS_DOWNLOAD_URL) }
        ) {
            Text(
                WrStrings.paywallDownloadApps(),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
