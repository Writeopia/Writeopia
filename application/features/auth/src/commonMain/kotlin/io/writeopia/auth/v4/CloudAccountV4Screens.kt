package io.writeopia.auth.v4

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.writeopia.auth.paywall.APPS_DOWNLOAD_URL
import io.writeopia.auth.paywall.PaywallState
import io.writeopia.auth.workspace.CreateWorkspaceDialog
import io.writeopia.auth.workspace.WorkspaceSyncState
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.commonui.v4.WrV4BrandMark
import io.writeopia.commonui.v4.WrV4Button
import io.writeopia.commonui.v4.WrV4ErrorText
import io.writeopia.commonui.v4.WrV4ButtonKind
import io.writeopia.commonui.v4.WrV4CenteredStep
import io.writeopia.commonui.v4.WrV4Divider
import io.writeopia.commonui.v4.WrV4OnboardingScreen
import io.writeopia.commonui.v4.WrV4ProgressBar
import io.writeopia.commonui.v4.WrV4StatusBanner
import io.writeopia.commonui.v4.WrV4TitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.theme.v4.WrV4
import io.writeopia.theme.v4.WrV4Theme
import kotlinx.coroutines.flow.StateFlow

/**
 * Asks a signed in user who isn't premium to subscribe, after the native apps' paywall: what the
 * subscription brings, the price, "check again" and "Sign out" (back to the space choice). The
 * web, which has no free offline space, points to the apps instead ([isWeb]).
 */
@Composable
fun PaywallV4Screen(
    darkTheme: Boolean,
    isWeb: Boolean = false,
    stateFlow: StateFlow<PaywallState>,
    onPremium: () -> Unit,
    onCheckAgain: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by stateFlow.collectAsState()

    LaunchedEffect(state.premium) {
        if (state.premium) onPremium()
    }

    WrV4Theme(darkTheme = darkTheme) {
        if (state.premium || (state.checking && state.monthlyPrice == null && !state.failed)) {
            // Nothing to offer until the first answer: a premium user only sees this.
            WrV4CenteredStep(modifier) {
                WrV4BrandMark()
                WrV4StatusBanner(WrStrings.v4PaywallChecking())
            }
            return@WrV4Theme
        }

        WrV4OnboardingScreen(
            modifier = modifier,
            width = 480.dp,
            content = {
                WrV4BrandMark()
                Spacer(Modifier.height(WrV4.space.s200 + WrV4.space.s50))
                WrV4TitleBlock(
                    eyebrow = WrStrings.v4OpenSpace(),
                    title = WrStrings.v4PaywallTitle(),
                    subtitle = WrStrings.paywallMessage(),
                    eyebrowColor = WrV4.colors.accent,
                )
                state.monthlyPrice?.let { price ->
                    Text(
                        WrStrings.paywallPrice(price),
                        style = WrV4.type.headingMedium,
                        color = WrV4.colors.accent,
                        modifier = Modifier.padding(top = WrV4.space.s150).testTag("v4.paywall.price")
                    )
                }
                WrV4Divider(Modifier.padding(vertical = WrV4.space.s300))
                Column(verticalArrangement = Arrangement.spacedBy(WrV4.space.s200)) {
                    Benefit(WrIcons.sync, WrStrings.paywallBenefitSync(), WrStrings.paywallBenefitSyncDesc())
                    Benefit(WrIcons.ai, WrStrings.paywallBenefitAi(), WrStrings.paywallBenefitAiDesc())
                    Benefit(WrIcons.group, WrStrings.paywallBenefitTeam(), WrStrings.paywallBenefitTeamDesc())
                    Benefit(WrIcons.cloudSync, WrStrings.paywallBenefitBackup(), WrStrings.paywallBenefitBackupDesc())
                }
                Messages(state)
                if (isWeb) NativeAppsAlternative()
            },
            footer = {
                WrV4Button(
                    text = if (state.failed) WrStrings.v4TryAgain() else WrStrings.paywallCheckAgain(),
                    onClick = onCheckAgain,
                    kind = WrV4ButtonKind.PRIMARY,
                    fillsWidth = true,
                    isLoading = state.checking,
                    modifier = Modifier.testTag("v4.paywall.checkAgain")
                )
                WrV4Button(
                    text = WrStrings.v4SignOut(),
                    onClick = onSignOut,
                    kind = WrV4ButtonKind.GHOST,
                    fillsWidth = true,
                    modifier = Modifier.testTag("v4.paywall.signOut")
                )
            }
        )
    }
}

@Composable
private fun Benefit(icon: ImageVector, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(WrV4.space.s150)) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(WrV4.colors.accentSubtle, RoundedCornerShape(WrV4.radius.md)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = WrV4.colors.accent, modifier = Modifier.size(16.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(WrV4.space.s50)) {
            Text(title, style = WrV4.type.labelLarge, color = WrV4.colors.textPrimary)
            Text(detail, style = WrV4.type.bodySmall, color = WrV4.colors.textSecondary)
        }
    }
}

/** On the web: the free private space is in the apps, with the link to download them. */
@Composable
private fun NativeAppsAlternative() {
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(WrV4.radius.lg)

    Column(
        modifier = Modifier
            .padding(top = WrV4.space.s300)
            .fillMaxWidth()
            .border(1.dp, WrV4.colors.borderDefault, shape)
            .padding(WrV4.space.s200),
        verticalArrangement = Arrangement.spacedBy(WrV4.space.s100)
    ) {
        Text(WrStrings.paywallFreeTitle(), style = WrV4.type.labelLarge, color = WrV4.colors.textPrimary)
        Text(WrStrings.paywallFreeWeb(), style = WrV4.type.bodySmall, color = WrV4.colors.textSecondary)
        WrV4Button(
            text = WrStrings.paywallDownloadApps(),
            onClick = { uriHandler.openUri(APPS_DOWNLOAD_URL) },
            kind = WrV4ButtonKind.SECONDARY,
            fillsWidth = true,
            modifier = Modifier.padding(top = WrV4.space.s50).testTag("v4.paywall.downloadApps")
        )
    }
}

/** The error of the last check, or that the account still isn't premium. */
@Composable
private fun Messages(state: PaywallState) {
    val (text, color, background) = when {
        state.signOutFailed -> Triple(WrStrings.unknownError(), WrV4.colors.danger, WrV4.colors.dangerSubtle)
        state.failed && !state.checking -> Triple(WrStrings.paywallError(), WrV4.colors.danger, WrV4.colors.dangerSubtle)
        state.stillNotPremium && !state.checking ->
            Triple(WrStrings.paywallStillNotPremium(), WrV4.colors.textSecondary, WrV4.colors.infoSubtle)
        else -> return
    }

    Text(
        text = text,
        style = WrV4.type.bodySmall,
        color = color,
        modifier = Modifier
            .padding(top = WrV4.space.s300)
            .fillMaxWidth()
            .background(background, RoundedCornerShape(WrV4.radius.lg))
            .padding(WrV4.space.s200)
            .testTag("v4.paywall.message")
    )
}

/**
 * "Choose a workspace": the workspaces of the account, each a row, then "New workspace". The bar
 * offers to sign out, behind a confirmation like Settings; when the documents are under this
 * screen ([canGoBack]) the arrow goes back to them instead.
 */
@Composable
fun ChooseWorkspaceV4Screen(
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

    WrV4Theme(darkTheme = darkTheme) {
        WrV4OnboardingScreen(
            modifier = modifier,
            back = if (canGoBack) onBackClick else null,
            backDescription = WrStrings.v4Back(),
            width = 520.dp,
            actions = if (!canGoBack && onSignOut != null) {
                {
                    TextButton(onClick = { confirmSignOut = true }, modifier = Modifier.testTag("v4.workspace.signOut")) {
                        Text(WrStrings.v4SignOut(), style = WrV4.type.labelLarge, color = WrV4.colors.textPrimary)
                    }
                }
            } else {
                null
            },
            content = {
                WrV4TitleBlock(
                    eyebrow = WrStrings.v4OpenSpace(),
                    title = WrStrings.v4ChooseWorkspace(),
                    subtitle = WrStrings.v4ChooseWorkspaceSubtitle(),
                    eyebrowColor = WrV4.colors.accent,
                )
                if (signOutFailed) {
                    Spacer(Modifier.height(WrV4.space.s200))
                    WrV4ErrorText(WrStrings.unknownError())
                }
                Spacer(Modifier.height(WrV4.space.s300))

                when (val result = workspaces) {
                    is ResultData.Complete -> WorkspaceList(result.data, onWorkspaceSelected)
                    is ResultData.Error -> {
                        Text(WrStrings.errorLoadingWorkspaces(), style = WrV4.type.bodyMedium, color = WrV4.colors.danger)
                        Spacer(Modifier.height(WrV4.space.s150))
                        WrV4Button(text = WrStrings.v4TryAgain(), onClick = retry, fillsWidth = true)
                    }
                    else -> WrV4StatusBanner(WrStrings.v4LoadingWorkspaces())
                }

                Spacer(Modifier.height(WrV4.space.s200))
                WrV4Button(
                    text = WrStrings.v4NewWorkspace(),
                    onClick = { showCreate = true },
                    kind = WrV4ButtonKind.SECONDARY,
                    fillsWidth = true,
                    leading = { Icon(WrIcons.add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("v4.workspace.new")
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
                title = { Text(WrStrings.v4SignOutQuestion()) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmSignOut = false
                        onSignOut()
                    }) {
                        Text(WrStrings.v4SignOut(), color = WrV4.colors.danger)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmSignOut = false }) {
                        Text(WrStrings.cancel(), color = WrV4.colors.textPrimary)
                    }
                },
                containerColor = WrV4.colors.bgRaised,
                titleContentColor = WrV4.colors.textPrimary,
            )
        }
    }
}

@Composable
private fun WorkspaceList(workspaces: List<Workspace>, onWorkspaceSelected: (Workspace) -> Unit) {
    val shape = RoundedCornerShape(WrV4.radius.lg)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, WrV4.colors.borderSubtle, shape)
    ) {
        workspaces.forEachIndexed { index, workspace ->
            if (index > 0) WrV4Divider()
            WorkspaceRow(workspace) { onWorkspaceSelected(workspace) }
        }
    }
}

/** `v4/WorkspaceRow`: the initial in the accent, the name, the role and the documents. */
@Composable
private fun WorkspaceRow(workspace: Workspace, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = WrV4.space.s200, vertical = WrV4.space.s150)
            .testTag("v4.workspace.row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrV4.space.s150)
    ) {
        Box(
            modifier = Modifier.size(32.dp).background(WrV4.colors.accent, RoundedCornerShape(WrV4.radius.md)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                workspace.name.take(1).uppercase(),
                style = WrV4.type.labelMedium,
                color = WrV4.colors.textOnAccent
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(workspace.name, style = WrV4.type.labelLarge, color = WrV4.colors.textPrimary)
            Text(
                WrStrings.v4WorkspaceDocuments(
                    workspace.role.lowercase().replaceFirstChar { it.uppercase() },
                    workspace.documentCount
                ),
                style = WrV4.type.bodySmall,
                color = WrV4.colors.textTertiary
            )
        }
        Icon(WrIcons.smallArrowRight, contentDescription = null, tint = WrV4.colors.iconTertiary, modifier = Modifier.size(18.dp))
    }
}

/** The first sync of the chosen workspace, before the documents. */
@Composable
fun WorkspaceSyncV4Screen(
    darkTheme: Boolean,
    state: WorkspaceSyncState,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WrV4Theme(darkTheme = darkTheme) {
        WrV4CenteredStep(modifier) {
            when (state) {
                WorkspaceSyncState.SYNCING, WorkspaceSyncState.DONE -> {
                    WrV4BrandMark()
                    WrV4TitleBlock(
                        title = WrStrings.workspaceSyncTitle(),
                        subtitle = WrStrings.v4SyncSubtitle(),
                        centered = true
                    )
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WrV4.space.s100)) {
                        WrV4ProgressBar(value = null, indeterminate = true)
                        Text(WrStrings.v4BringingDocuments(), style = WrV4.type.bodySmall, color = WrV4.colors.textSecondary)
                    }
                    WrV4Button(
                        text = WrStrings.workspaceSyncInBackground(),
                        onClick = onContinue,
                        kind = WrV4ButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("v4.sync.continue")
                    )
                }

                WorkspaceSyncState.FAILED -> {
                    Box(
                        modifier = Modifier.size(48.dp).background(WrV4.colors.warningSubtle, RoundedCornerShape(WrV4.radius.lg)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("!", style = WrV4.type.headingMedium, color = WrV4.colors.warning, textAlign = TextAlign.Center)
                    }
                    WrV4TitleBlock(
                        title = WrStrings.v4SyncFailedTitle(),
                        subtitle = WrStrings.v4SyncFailedSubtitle(),
                        centered = true
                    )
                    WrV4Button(
                        text = WrStrings.v4Continue(),
                        onClick = onContinue,
                        kind = WrV4ButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("v4.sync.continue")
                    )
                }
            }
        }
    }
}
