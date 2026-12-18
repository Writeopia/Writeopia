package io.writeopia.auth.paywall

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.writeopia.billing.store.StoreBilling
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.buttons.WrTextLink
import io.writeopia.designsystem.feedback.WrStatusBanner
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.layout.WrDivider
import io.writeopia.designsystem.layout.WrOnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.flow.StateFlow

/** The download page of the desktop and mobile apps. */
const val APPS_DOWNLOAD_URL = "https://writeopia.io/download"

private val PaywallWidth = 480.dp

/**
 * Asks a user who signed in but is not premium to subscribe, like the native apps' paywall.
 * Signing out leads back to the space choice, where the free offline space is; on the web,
 * which has none, the native apps are recommended instead.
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

    if (state.premium || (state.checking && !state.answered && !state.failed)) {
        // Nothing to offer until the first answer: a premium user only sees this.
        PaywallChecking(modifier)
    } else {
        PaywallContent(
            modifier = modifier,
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

@Composable
private fun PaywallChecking(modifier: Modifier) {
    Box(
        modifier = modifier.fillMaxSize().background(WrTheme.colors.bgApp).testTag("Paywall.checking"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)
        ) {
            WrBrandMark()
            Box(Modifier.width(WrTheme.size.dialogSm)) {
                WrStatusBanner(WrStrings.obCheckingSubscription())
            }
        }
    }
}

@Composable
private fun PaywallContent(
    modifier: Modifier,
    state: PaywallState,
    isWeb: Boolean,
    onCheckAgain: () -> Unit,
    onSubscribe: () -> Unit,
    onSignOut: () -> Unit,
) {
    val sells = state.canSubscribe || state.canCheckout
    val subscribing = if (state.canSubscribe) state.purchasing else state.openingCheckout
    val busy = subscribing || state.checking

    WrOnboardingScreen(
        modifier = modifier,
        width = PaywallWidth,
        footerSpacing = WrTheme.space.s300,
        footer = {
            if (sells) {
                WrButton(
                    text = WrStrings.paywallSubscribe(),
                    onClick = onSubscribe,
                    kind = WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    enabled = !busy || subscribing,
                    isLoading = subscribing,
                    modifier = Modifier.testTag("Paywall.subscribe")
                )
                // The price, the period and how to cancel must be clear before buying (Play asks it).
                Text(
                    if (state.canSubscribe) WrStrings.paywallStoreTerms() else WrStrings.paywallStripeTerms(),
                    style = WrTheme.type.bodyXsmall,
                    color = WrTheme.colors.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            WrButton(
                text = WrStrings.obCheckAgain(),
                onClick = onCheckAgain,
                kind = if (sells) WrButtonKind.SECONDARY else WrButtonKind.PRIMARY,
                fillsWidth = true,
                enabled = !busy || state.checking,
                isLoading = state.checking,
                modifier = Modifier.testTag("Paywall.checkAgain")
            )

            WrButton(
                text = WrStrings.obSignOut(),
                onClick = onSignOut,
                kind = WrButtonKind.GHOST,
                fillsWidth = true,
                modifier = Modifier.testTag("Paywall.signOut")
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s300)) {
            Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)) {
                WrBrandMark(modifier = Modifier.padding(bottom = WrTheme.space.s50))
                PaywallHeader(state.monthlyPrice)
            }

            WrDivider()

            Benefits()

            PaywallMessages(state, onCheckAgain)

            if (isWeb) NativeAppsAlternative()
        }
    }
}

@Composable
private fun PaywallHeader(monthlyPrice: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s150)) {
        WrTitleBlock(
            title = WrStrings.obPaywallTitle(),
            eyebrow = WrStrings.obOpenSpace(),
            subtitle = WrStrings.obPaywallSubtitle(),
            eyebrowColor = WrTheme.colors.accent
        )
        if (monthlyPrice != null) {
            Text(
                WrStrings.obPerMonth(monthlyPrice),
                style = WrTheme.type.headingMedium,
                color = WrTheme.colors.accent,
                modifier = Modifier.testTag("Paywall.price")
            )
        }
    }
}

/** What the subscription brings: the reasons to subscribe. */
@Composable
private fun Benefits() {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("Paywall.benefits"),
        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)
    ) {
        Benefit(WrIcons.sync, WrStrings.paywallBenefitSync(), WrStrings.paywallBenefitSyncDesc())
        Benefit(WrIcons.ai, WrStrings.paywallBenefitAi(), WrStrings.paywallBenefitAiDesc())
        Benefit(WrIcons.group, WrStrings.paywallBenefitTeam(), WrStrings.paywallBenefitTeamDesc())
        Benefit(WrIcons.cloudSync, WrStrings.paywallBenefitBackup(), WrStrings.paywallBenefitBackupDesc())
    }
}

@Composable
private fun Benefit(icon: ImageVector, title: String, description: String) {
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s150)
    ) {
        Box(
            modifier = Modifier
                .size(WrTheme.size.controlMd)
                .background(WrTheme.colors.accentSubtle, RoundedCornerShape(WrTheme.radius.md)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = WrTheme.colors.accent, modifier = Modifier.size(WrTheme.size.iconSm))
        }

        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)) {
            Text(title, style = WrTheme.type.labelLarge, color = WrTheme.colors.textPrimary)
            Text(description, style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
        }
    }
}

private enum class MessageTone { DANGER, INFO }

/**
 * What the last check, purchase or sign out said: an error with a way to try again, or a note
 * (the account still isn't premium, a payment is pending, the payment page is open).
 */
@Composable
private fun PaywallMessages(state: PaywallState, onCheckAgain: () -> Unit) {
    if (state.checking) return

    val purchaseMessage = when (state.purchaseMessage) {
        PurchaseMessage.PENDING -> WrStrings.paywallPurchasePending()
        PurchaseMessage.FAILED -> WrStrings.paywallPurchaseFailed()
        PurchaseMessage.NOT_CONFIRMED -> WrStrings.paywallPurchaseNotConfirmed()
        PurchaseMessage.NOT_ACTIVE -> WrStrings.paywallPurchaseNotActive()
        PurchaseMessage.OTHER_ACCOUNT -> WrStrings.paywallPurchaseOtherAccount()
        null -> null
    }
    val purchaseFailed = state.purchaseMessage == PurchaseMessage.FAILED ||
        state.purchaseMessage == PurchaseMessage.OTHER_ACCOUNT

    when {
        state.failed -> MessageBox(MessageTone.DANGER, testTag = "Paywall.error") {
            Text(WrStrings.obCouldntCheckSubscription(), style = WrTheme.type.labelMedium, color = WrTheme.colors.danger)
            Text(WrStrings.paywallError(), style = WrTheme.type.bodySmall, color = WrTheme.colors.danger)
            WrTextLink(WrStrings.obTryAgain(), onClick = onCheckAgain, style = WrTheme.type.labelSmall)
        }

        state.signOutFailed -> MessageBox(MessageTone.DANGER) {
            Text(WrStrings.unknownError(), style = WrTheme.type.bodySmall, color = WrTheme.colors.danger)
        }

        purchaseMessage != null -> MessageBox(if (purchaseFailed) MessageTone.DANGER else MessageTone.INFO) {
            MessageText(purchaseMessage, purchaseFailed)
        }

        state.checkoutFailed -> MessageBox(MessageTone.DANGER) {
            MessageText(WrStrings.paywallCheckoutFailed(), danger = true)
        }

        state.stillNotPremium -> MessageBox(MessageTone.INFO, testTag = "Paywall.stillFree") {
            MessageText(WrStrings.obNoSubscriptionYet(), danger = false)
        }

        state.checkoutOpened -> MessageBox(MessageTone.INFO) {
            MessageText(WrStrings.paywallCheckoutOpened(), danger = false)
        }
    }
}

@Composable
private fun MessageText(text: String, danger: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100), verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = if (danger) WrIcons.warning else WrIcons.info,
            contentDescription = null,
            tint = if (danger) WrTheme.colors.danger else WrTheme.colors.textSecondary,
            modifier = Modifier.size(WrTheme.size.iconSm)
        )
        Text(
            text,
            style = WrTheme.type.bodySmall,
            color = if (danger) WrTheme.colors.danger else WrTheme.colors.textSecondary
        )
    }
}

@Composable
private fun MessageBox(tone: MessageTone, testTag: String? = null, content: @Composable () -> Unit) {
    val background: Color = if (tone == MessageTone.DANGER) WrTheme.colors.dangerSubtle else WrTheme.colors.infoSubtle
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .background(background, RoundedCornerShape(WrTheme.radius.lg))
            .padding(WrTheme.space.s200),
        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
    ) {
        content()
    }
}

/** The web has no free space: the native apps have it. */
@Composable
private fun NativeAppsAlternative() {
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WrTheme.colors.bgSubtle, RoundedCornerShape(WrTheme.radius.lg))
            .padding(WrTheme.space.s200),
        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
    ) {
        Text(WrStrings.paywallFreeTitle(), style = WrTheme.type.labelLarge, color = WrTheme.colors.textPrimary)
        Text(WrStrings.paywallFreeWeb(), style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
        WrButton(
            text = WrStrings.paywallDownloadApps(),
            onClick = { uriHandler.openUri(APPS_DOWNLOAD_URL) },
            fillsWidth = true,
            modifier = Modifier.padding(top = WrTheme.space.s50)
        )
    }
}
