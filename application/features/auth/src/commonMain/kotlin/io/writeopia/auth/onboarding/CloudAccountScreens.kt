package io.writeopia.auth.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.writeopia.auth.paywall.PaywallState
import io.writeopia.auth.workspace.CreateWorkspaceDialog
import io.writeopia.auth.workspace.WorkspaceSyncState
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.components.WrBrandMark
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrErrorText
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrDivider
import io.writeopia.designsystem.components.WrProgressBar
import io.writeopia.designsystem.components.WrStatusBanner
import io.writeopia.designsystem.components.WrTitleBlock
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.designsystem.WrTheme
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

/**
 * "Choose a workspace": the workspaces of the account, each a row, then "New workspace". The bar
 * offers to sign out, behind a confirmation like Settings; when the documents are under this
 * screen ([canGoBack]) the arrow goes back to them instead.
 */
@Composable
fun ChooseWorkspaceScreen(
    darkTheme: Boolean,
    workspacesState: StateFlow<ResultData<List<Workspace>>>,
    createWorkspaceState: StateFlow<ResultData<Unit>>,
    onWorkspaceSelected: (Workspace) -> Unit,
    onCreateWorkspace: (String) -> Unit,
    onResetCreateWorkspaceState: () -> Unit,
    retry: () -> Unit,
    onBackClick: () -> Unit,
    canGoBack: Boolean,
    onSignOut: (() -> Unit)?,
    modifier: Modifier = Modifier,
    signOutFailed: Boolean = false,
) {
    val workspaces by workspacesState.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }

    WrTheme(darkTheme = darkTheme) {
        OnboardingFrame(
            modifier = modifier,
            back = if (canGoBack && LocalPlatform.current != PlatformType.WEB) onBackClick else null,
            backDescription = WrStrings.back(),
            width = 520.dp,
            actions = if (!canGoBack && onSignOut != null) {
                {
                    TextButton(onClick = { confirmSignOut = true }, modifier = Modifier.testTag("onboarding.workspace.signOut")) {
                        Text(WrStrings.onboardingSignOut(), style = WrTheme.type.labelLarge, color = WrTheme.colors.textPrimary)
                    }
                }
            } else {
                null
            },
            content = {
                WrTitleBlock(
                    eyebrow = WrStrings.onboardingOpenSpace(),
                    title = WrStrings.onboardingChooseWorkspace(),
                    subtitle = WrStrings.onboardingChooseWorkspaceSubtitle(),
                    eyebrowColor = WrTheme.colors.accent,
                )
                if (signOutFailed) {
                    Spacer(Modifier.height(WrTheme.space.s200))
                    WrErrorText(WrStrings.unknownError())
                }
                Spacer(Modifier.height(WrTheme.space.s300))

                when (val result = workspaces) {
                    is ResultData.Complete -> WorkspaceList(result.data, onWorkspaceSelected)
                    is ResultData.Error -> {
                        Text(WrStrings.errorLoadingWorkspaces(), style = WrTheme.type.bodyMedium, color = WrTheme.colors.danger)
                        Spacer(Modifier.height(WrTheme.space.s150))
                        WrButton(text = WrStrings.onboardingTryAgain(), onClick = retry, fillsWidth = true)
                    }
                    else -> WrStatusBanner(WrStrings.onboardingLoadingWorkspaces())
                }

                Spacer(Modifier.height(WrTheme.space.s200))
                WrButton(
                    text = WrStrings.onboardingNewWorkspace(),
                    onClick = { showCreate = true },
                    kind = WrButtonKind.SECONDARY,
                    fillsWidth = true,
                    leading = { Icon(WrIcons.add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("onboarding.workspace.new")
                )
            },
        )

        if (showCreate) {
            CreateWorkspaceDialog(
                createWorkspaceState = createWorkspaceState,
                onCreateWorkspace = onCreateWorkspace,
                onDismiss = {
                    showCreate = false
                    onResetCreateWorkspaceState()
                }
            )
        }

        if (confirmSignOut && onSignOut != null) {
            AlertDialog(
                onDismissRequest = { confirmSignOut = false },
                title = { Text(WrStrings.onboardingSignOutQuestion()) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmSignOut = false
                        onSignOut()
                    }) {
                        Text(WrStrings.onboardingSignOut(), color = WrTheme.colors.danger)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmSignOut = false }) {
                        Text(WrStrings.cancel(), color = WrTheme.colors.textPrimary)
                    }
                },
                containerColor = WrTheme.colors.bgRaised,
                titleContentColor = WrTheme.colors.textPrimary,
            )
        }
    }
}

@Composable
private fun WorkspaceList(workspaces: List<Workspace>, onWorkspaceSelected: (Workspace) -> Unit) {
    val shape = RoundedCornerShape(WrTheme.radius.lg)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, WrTheme.colors.borderSubtle, shape)
    ) {
        workspaces.forEachIndexed { index, workspace ->
            if (index > 0) WrDivider()
            WorkspaceRow(workspace) { onWorkspaceSelected(workspace) }
        }
    }
}

/** A workspace row: the initial in the accent, the name, the role and the documents. */
@Composable
private fun WorkspaceRow(workspace: Workspace, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = WrTheme.space.s200, vertical = WrTheme.space.s150)
            .testTag("onboarding.workspace.row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s150)
    ) {
        Box(
            modifier = Modifier.size(32.dp).background(WrTheme.colors.accent, RoundedCornerShape(WrTheme.radius.md)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                workspace.name.take(1).uppercase(),
                style = WrTheme.type.labelMedium,
                color = WrTheme.colors.textOnAccent
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(workspace.name, style = WrTheme.type.labelLarge, color = WrTheme.colors.textPrimary)
            Text(
                WrStrings.onboardingWorkspaceDocuments(
                    workspace.role.lowercase().replaceFirstChar { it.uppercase() },
                    workspace.documentCount
                ),
                style = WrTheme.type.bodySmall,
                color = WrTheme.colors.textTertiary
            )
        }
        Icon(WrIcons.smallArrowRight, contentDescription = null, tint = WrTheme.colors.iconTertiary, modifier = Modifier.size(18.dp))
    }
}

/** The first sync of the chosen workspace, before the documents. */
@Composable
fun WorkspaceSyncScreen(
    darkTheme: Boolean,
    state: WorkspaceSyncState,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WrTheme(darkTheme = darkTheme) {
        CenteredStep(modifier) {
            when (state) {
                WorkspaceSyncState.SYNCING, WorkspaceSyncState.DONE -> {
                    WrBrandMark()
                    WrTitleBlock(
                        title = WrStrings.workspaceSyncTitle(),
                        subtitle = WrStrings.onboardingSyncSubtitle(),
                        centered = true
                    )
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
                        WrProgressBar(value = null, indeterminate = true)
                        Text(WrStrings.onboardingBringingDocuments(), style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
                    }
                    WrButton(
                        text = WrStrings.workspaceSyncInBackground(),
                        onClick = onContinue,
                        kind = WrButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("onboarding.sync.continue")
                    )
                }

                WorkspaceSyncState.FAILED -> {
                    Box(
                        modifier = Modifier.size(48.dp).background(WrTheme.colors.warningSubtle, RoundedCornerShape(WrTheme.radius.lg)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("!", style = WrTheme.type.headingMedium, color = WrTheme.colors.warning, textAlign = TextAlign.Center)
                    }
                    WrTitleBlock(
                        title = WrStrings.onboardingSyncFailedTitle(),
                        subtitle = WrStrings.onboardingSyncFailedSubtitle(),
                        centered = true
                    )
                    WrButton(
                        text = WrStrings.workspaceSyncContinue(),
                        onClick = onContinue,
                        kind = WrButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("onboarding.sync.continue")
                    )
                }
            }
        }
    }
}
