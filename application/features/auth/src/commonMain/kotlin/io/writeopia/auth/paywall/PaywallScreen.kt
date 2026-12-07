package io.writeopia.auth.paywall

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.writeopia.auth.onboarding.CenteredStep
import io.writeopia.auth.onboarding.OnboardingFrame
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.components.WrBrandMark
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrDivider
import io.writeopia.designsystem.components.WrStatusBanner
import io.writeopia.designsystem.components.WrTitleBlock
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.flow.StateFlow

/**
 * Asks a signed in user who isn't premium to subscribe, after the native apps' paywall: what the
 * subscription brings, the price, "check again" and "Sign out" (back to the space choice).
 */
@Composable
fun PaywallScreen(
    darkTheme: Boolean,
    stateFlow: StateFlow<PaywallState>,
    onPremium: () -> Unit,
    onCheckAgain: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    isWeb: Boolean = false,
) {
    val state by stateFlow.collectAsState()

    LaunchedEffect(state.premium) {
        if (state.premium) onPremium()
    }

    WrTheme(darkTheme = darkTheme) {
        if (state.premium || (state.checking && !state.answered && !state.failed)) {
            // Nothing to offer until the first answer: a premium user only sees this.
            CenteredStep(modifier) {
                WrBrandMark()
                WrStatusBanner(WrStrings.paywallChecking())
            }
            return@WrTheme
        }

        OnboardingFrame(
            modifier = modifier,
            width = 480.dp,
            content = {
                WrBrandMark()
                Spacer(Modifier.height(WrTheme.space.s200 + WrTheme.space.s50))
                WrTitleBlock(
                    eyebrow = WrStrings.onboardingOpenSpace(),
                    title = WrStrings.onboardingPaywallTitle(),
                    subtitle = WrStrings.paywallMessage(),
                    eyebrowColor = WrTheme.colors.accent,
                )
                state.monthlyPrice?.let { price ->
                    Text(
                        WrStrings.paywallPrice(price),
                        style = WrTheme.type.headingMedium,
                        color = WrTheme.colors.accent,
                        modifier = Modifier.padding(top = WrTheme.space.s150).testTag("onboarding.paywall.price")
                    )
                }
                WrDivider(Modifier.padding(vertical = WrTheme.space.s300))
                Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)) {
                    Benefit(WrIcons.sync, WrStrings.paywallBenefitSync(), WrStrings.paywallBenefitSyncDesc())
                    Benefit(WrIcons.ai, WrStrings.paywallBenefitAi(), WrStrings.paywallBenefitAiDesc())
                    Benefit(WrIcons.group, WrStrings.paywallBenefitTeam(), WrStrings.paywallBenefitTeamDesc())
                    Benefit(WrIcons.cloudSync, WrStrings.paywallBenefitBackup(), WrStrings.paywallBenefitBackupDesc())
                }
                Messages(state)
                if (isWeb) NativeAppsAlternative()
            },
            footer = {
                WrButton(
                    text = if (state.failed) WrStrings.onboardingTryAgain() else WrStrings.paywallCheckAgain(),
                    onClick = onCheckAgain,
                    kind = WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    isLoading = state.checking,
                    modifier = Modifier.testTag("onboarding.paywall.checkAgain")
                )
                WrButton(
                    text = WrStrings.onboardingSignOut(),
                    onClick = onSignOut,
                    kind = WrButtonKind.GHOST,
                    fillsWidth = true,
                    modifier = Modifier.testTag("onboarding.paywall.signOut")
                )
            }
        )
    }
}

@Composable
private fun Benefit(icon: ImageVector, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s150)) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(WrTheme.colors.accentSubtle, RoundedCornerShape(WrTheme.radius.md)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = WrTheme.colors.accent, modifier = Modifier.size(16.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)) {
            Text(title, style = WrTheme.type.labelLarge, color = WrTheme.colors.textPrimary)
            Text(detail, style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
        }
    }
}

/** The web has no free offline space: it points to the native apps, which have one. */
@Composable
private fun NativeAppsAlternative() {
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .padding(top = WrTheme.space.s300)
            .fillMaxWidth()
            .border(1.dp, WrTheme.colors.borderDefault, RoundedCornerShape(WrTheme.radius.lg))
            .padding(WrTheme.space.s200),
        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
    ) {
        Text(WrStrings.paywallFreeTitle(), style = WrTheme.type.labelLarge, color = WrTheme.colors.textPrimary)
        Text(WrStrings.paywallFreeWeb(), style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
        WrButton(
            text = WrStrings.paywallDownloadApps(),
            onClick = { uriHandler.openUri(APPS_DOWNLOAD_URL) },
            kind = WrButtonKind.SECONDARY,
            fillsWidth = true,
        )
    }
}

const val APPS_DOWNLOAD_URL = "https://writeopia.io/download"

/** The error of the last check, or that the account still isn't premium. */
@Composable
private fun Messages(state: PaywallState) {
    val (text, color, background) = when {
        state.signOutFailed -> Triple(WrStrings.unknownError(), WrTheme.colors.danger, WrTheme.colors.dangerSubtle)
        state.failed && !state.checking -> Triple(WrStrings.paywallError(), WrTheme.colors.danger, WrTheme.colors.dangerSubtle)
        state.stillNotPremium && !state.checking ->
            Triple(WrStrings.paywallStillNotPremium(), WrTheme.colors.textSecondary, WrTheme.colors.infoSubtle)
        else -> return
    }

    Text(
        text = text,
        style = WrTheme.type.bodySmall,
        color = color,
        modifier = Modifier
            .padding(top = WrTheme.space.s300)
            .fillMaxWidth()
            .background(background, RoundedCornerShape(WrTheme.radius.lg))
            .padding(WrTheme.space.s200)
            .testTag("onboarding.paywall.message")
    )
}
