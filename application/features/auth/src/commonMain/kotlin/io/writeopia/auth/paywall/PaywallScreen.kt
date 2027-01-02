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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.buttons.WrTextLink
import io.writeopia.designsystem.feedback.WrSpinner
import io.writeopia.designsystem.feedback.WrStatusBanner
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.layout.WrDivider
import io.writeopia.auth.ui.OnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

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
        modifier = modifier.fillMaxSize().background(WriteopiaTheme.palette.bgApp).testTag("Paywall.checking"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)
        ) {
            WrBrandMark()
            Box(Modifier.width(WrSizes.dialogSm)) {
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

    OnboardingScreen(
        modifier = modifier,
        width = PaywallWidth,
        topEnd = if (state.sellsInStore) {
            { PaywallHelp(checking = state.checking, enabled = !busy, onCheckAgain = onCheckAgain) }
        } else {
            null
        },
        footerSpacing = WrSpacing.s300,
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
                    style = WrTypography.bodyXsmall,
                    color = WriteopiaTheme.palette.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Where the store sells, it is under the "?" in the corner.
            if (!state.sellsInStore) {
                WrButton(
                    text = WrStrings.obCheckAgain(),
                    onClick = onCheckAgain,
                    kind = if (sells) WrButtonKind.SECONDARY else WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    enabled = !busy || state.checking,
                    isLoading = state.checking,
                    modifier = Modifier.testTag("Paywall.checkAgain")
                )
            }

            WrButton(
                text = WrStrings.obSignOut(),
                onClick = onSignOut,
                kind = WrButtonKind.GHOST,
                fillsWidth = true,
                modifier = Modifier.testTag("Paywall.signOut")
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s300)) {
            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)) {
                WrBrandMark(modifier = Modifier.padding(bottom = WrSpacing.s50))
                PaywallHeader(state.monthlyPrice)
            }

            WrDivider()

            Benefits()

            PaywallMessages(state, onCheckAgain)

            if (isWeb) NativeAppsAlternative()
        }
    }
}

/**
 * The "?" in the corner, where the store (Google Play) sells the subscription: its menu holds
 * "I've subscribed – check again", for who already pays, out of the way of subscribing.
 */
@Composable
private fun PaywallHelp(checking: Boolean, enabled: Boolean, onCheckAgain: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.size(WrSizes.touchTarget).testTag("Paywall.help")
        ) {
            if (checking) {
                WrSpinner(size = WrSizes.iconMd)
            } else {
                Icon(
                    WrIcons.help,
                    contentDescription = WrStrings.obHelp(),
                    tint = WriteopiaTheme.palette.iconPrimary,
                    modifier = Modifier.size(WrSizes.iconMd)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = WriteopiaTheme.palette.bgRaised
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        WrStrings.obCheckAgain(),
                        style = WrTypography.labelMedium,
                        color = WriteopiaTheme.palette.textPrimary
                    )
                },
                onClick = {
                    expanded = false
                    onCheckAgain()
                },
                modifier = Modifier.testTag("Paywall.checkAgain")
            )
        }
    }
}

@Composable
private fun PaywallHeader(monthlyPrice: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s150)) {
        WrTitleBlock(
            title = WrStrings.obPaywallTitle(),
            eyebrow = WrStrings.obOpenSpace(),
            subtitle = WrStrings.obPaywallSubtitle(),
            eyebrowColor = WriteopiaTheme.palette.accent
        )
        if (monthlyPrice != null) {
            Text(
                WrStrings.obPerMonth(monthlyPrice),
                style = WrTypography.headingMedium,
                color = WriteopiaTheme.palette.accent,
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
        verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)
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
        horizontalArrangement = Arrangement.spacedBy(WrSpacing.s150)
    ) {
        Box(
            modifier = Modifier
                .size(WrSizes.controlMd)
                .background(WriteopiaTheme.palette.accentSubtle, RoundedCornerShape(WrRadii.md)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = WriteopiaTheme.palette.accent, modifier = Modifier.size(WrSizes.iconSm))
        }

        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s50)) {
            Text(title, style = WrTypography.labelLarge, color = WriteopiaTheme.palette.textPrimary)
            Text(description, style = WrTypography.bodySmall, color = WriteopiaTheme.palette.textSecondary)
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

    // What happened last comes first: a purchase, a sign out or a checkout outcome over the
    // error of an earlier check, which the state keeps until the next check.
    when {
        state.signOutFailed -> MessageBox(MessageTone.DANGER) {
            Text(WrStrings.unknownError(), style = WrTypography.bodySmall, color = WriteopiaTheme.palette.danger)
        }

        purchaseMessage != null -> MessageBox(if (purchaseFailed) MessageTone.DANGER else MessageTone.INFO) {
            MessageText(purchaseMessage, purchaseFailed)
        }

        state.checkoutFailed -> MessageBox(MessageTone.DANGER) {
            MessageText(WrStrings.paywallCheckoutFailed(), danger = true)
        }

        state.failed -> MessageBox(MessageTone.DANGER, testTag = "Paywall.error") {
            Text(WrStrings.obCouldntCheckSubscription(), style = WrTypography.labelMedium, color = WriteopiaTheme.palette.danger)
            Text(WrStrings.paywallError(), style = WrTypography.bodySmall, color = WriteopiaTheme.palette.danger)
            WrTextLink(WrStrings.obTryAgain(), onClick = onCheckAgain, style = WrTypography.labelSmall)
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
    Row(horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100), verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = if (danger) WrIcons.warning else WrIcons.info,
            contentDescription = null,
            tint = if (danger) WriteopiaTheme.palette.danger else WriteopiaTheme.palette.textSecondary,
            modifier = Modifier.size(WrSizes.iconSm)
        )
        Text(
            text,
            style = WrTypography.bodySmall,
            color = if (danger) WriteopiaTheme.palette.danger else WriteopiaTheme.palette.textSecondary
        )
    }
}

@Composable
private fun MessageBox(tone: MessageTone, testTag: String? = null, content: @Composable () -> Unit) {
    val background: Color = if (tone == MessageTone.DANGER) WriteopiaTheme.palette.dangerSubtle else WriteopiaTheme.palette.infoSubtle
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .background(background, RoundedCornerShape(WrRadii.lg))
            .padding(WrSpacing.s200),
        verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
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
            .background(WriteopiaTheme.palette.bgSubtle, RoundedCornerShape(WrRadii.lg))
            .padding(WrSpacing.s200),
        verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
    ) {
        Text(WrStrings.paywallFreeTitle(), style = WrTypography.labelLarge, color = WriteopiaTheme.palette.textPrimary)
        Text(WrStrings.paywallFreeWeb(), style = WrTypography.bodySmall, color = WriteopiaTheme.palette.textSecondary)
        WrButton(
            text = WrStrings.paywallDownloadApps(),
            onClick = { uriHandler.openUri(APPS_DOWNLOAD_URL) },
            fillsWidth = true,
            modifier = Modifier.padding(top = WrSpacing.s50)
        )
    }
}
