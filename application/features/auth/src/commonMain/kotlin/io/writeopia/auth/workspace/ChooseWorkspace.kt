package io.writeopia.auth.workspace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.writeopia.auth.onboarding.OnboardingFrame
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrDivider
import io.writeopia.designsystem.components.WrErrorText
import io.writeopia.designsystem.components.WrStatusBanner
import io.writeopia.designsystem.components.WrTitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.flow.StateFlow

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
