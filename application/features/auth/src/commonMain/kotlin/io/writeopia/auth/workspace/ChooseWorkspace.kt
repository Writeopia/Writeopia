package io.writeopia.auth.workspace

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.buttons.WrTextLink
import io.writeopia.auth.ui.WorkspaceRow
import io.writeopia.designsystem.feedback.WrEmptyState
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.feedback.WrPill
import io.writeopia.designsystem.feedback.WrPillKind
import io.writeopia.designsystem.feedback.WrStatusBanner
import io.writeopia.auth.ui.OnboardingBack
import io.writeopia.designsystem.layout.WrDivider
import io.writeopia.auth.ui.OnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/**
 * "Choose a workspace": the workspaces of the account signed in, the one used last marked, and a
 * new one. The way out signs out, or goes back when the choice was opened from the settings.
 */
@Composable
fun ChooseWorkspace(
    workspacesState: StateFlow<ResultData<List<Workspace>>>,
    createWorkspaceState: StateFlow<ResultData<Unit>>,
    userEmailState: StateFlow<String?>,
    lastUsedWorkspaceIdState: StateFlow<String?>,
    signOutState: StateFlow<ResultData<Unit>>,
    onWorkspaceSelected: (Workspace) -> Unit,
    onCreateWorkspace: (String) -> Unit,
    onResetCreateWorkspaceState: () -> Unit,
    retry: () -> Unit,
    onBackClick: () -> Unit,
    onSignOut: () -> Unit,
    canGoBack: Boolean,
    modifier: Modifier = Modifier,
    /** "New workspace" goes here (the workspace assistant) instead of the name dialog when set. */
    onNewWorkspace: (() -> Unit)? = null,
    /** Opens the name dialog right away (the person skipped the workspace assistant). */
    openCreateDialog: Boolean = false,
    onCreateDialogOpened: () -> Unit = {},
) {
    val workspacesResult by workspacesState.collectAsState()
    val userEmail by userEmailState.collectAsState()
    val lastUsedId by lastUsedWorkspaceIdState.collectAsState()
    val signOut by signOutState.collectAsState()
    val signingOut = signOut is ResultData.Loading
    var showCreateDialog by remember { mutableStateOf(false) }
    var confirmsSignOut by remember { mutableStateOf(false) }
    val platform = LocalPlatform.current

    LaunchedEffect(openCreateDialog) {
        if (openCreateDialog) {
            showCreateDialog = true
            onCreateDialogOpened()
        }
    }

    if (showCreateDialog) {
        CreateWorkspaceDialog(
            createWorkspaceState = createWorkspaceState,
            onCreateWorkspace = onCreateWorkspace,
            onDismiss = {
                showCreateDialog = false
                onResetCreateWorkspaceState()
            }
        )
    }

    // Signing out leaves the open space, and the way out is only an arrow: ask first.
    if (confirmsSignOut) {
        AlertDialog(
            onDismissRequest = { confirmsSignOut = false },
            title = { Text(WrStrings.obSignOutQuestion()) },
            confirmButton = {
                TextButton(onClick = {
                    confirmsSignOut = false
                    onSignOut()
                }) {
                    Text(WrStrings.obSignOut(), color = WriteopiaTheme.palette.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmsSignOut = false }) { Text(WrStrings.cancel()) }
            }
        )
    }

    val back = when {
        platform == PlatformType.WEB && canGoBack -> null
        canGoBack -> OnboardingBack(WrStrings.obBack(), onBackClick)
        else -> OnboardingBack(WrStrings.obSignOut()) { if (!signingOut) confirmsSignOut = true }
    }

    OnboardingScreen(modifier = modifier, width = 520.dp, back = back) {
        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s300)) {
            WrTitleBlock(
                title = WrStrings.obChooseAWorkspace(),
                eyebrow = WrStrings.obOpenSpace(),
                subtitle = userEmail?.let { WrStrings.obSignedInAs(it) } ?: WrStrings.obPickWorkspace()
            )

            // Still signed in: say so, with a way to try again.
            if (signOut is ResultData.Error) {
                Column(
                    modifier = Modifier.testTag("Workspace.signOutFailed"),
                    verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
                ) {
                    WrErrorText(WrStrings.unknownError())
                    WrTextLink(WrStrings.obTryAgain(), onClick = onSignOut, style = WrTypography.labelSmall)
                }
            }

            // 16 dp from the list to "New workspace", 24 above it.
            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s200)) {
                when (val result = workspacesResult) {
                    is ResultData.Complete -> {
                        val workspaces = result.data
                        if (workspaces.isEmpty()) {
                            WrEmptyState(
                                icon = WrIcons.group,
                                title = WrStrings.obNoTeamYet(),
                                description = WrStrings.obNoTeamYetDesc()
                            )
                        } else {
                            WorkspaceList(workspaces, lastUsedId, onWorkspaceSelected)
                        }
                    }

                    is ResultData.Error -> {
                        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s150)) {
                            WrErrorText(WrStrings.errorLoadingWorkspaces())
                            WrButton(WrStrings.obTryAgain(), onClick = retry)
                        }
                    }

                    is ResultData.Idle, is ResultData.InProgress, is ResultData.Loading -> {
                        WrStatusBanner(WrStrings.obLoadingWorkspaces())
                    }
                }

                WrButton(
                    text = WrStrings.obNewWorkspace(),
                    onClick = { onNewWorkspace?.invoke() ?: run { showCreateDialog = true } },
                    fillsWidth = true,
                    modifier = Modifier.testTag("Workspace.new"),
                    leading = {
                        Icon(WrIcons.add, contentDescription = null, modifier = Modifier.size(WrSizes.iconSm))
                    }
                )
            }
        }
    }
}

@Composable
private fun WorkspaceList(workspaces: List<Workspace>, lastUsedId: String?, onSelected: (Workspace) -> Unit) {
    val shape = RoundedCornerShape(WrRadii.lg)
    Column(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, WriteopiaTheme.palette.borderDefault, shape)
    ) {
        workspaces.forEachIndexed { index, workspace ->
            if (index > 0) WrDivider()
            WorkspaceRow(
                name = workspace.name,
                meta = WrStrings.obWorkspaceMeta(
                    workspace.role.lowercase().replaceFirstChar { it.uppercase() },
                    workspace.documentCount
                ),
                onClick = { onSelected(workspace) },
                badge = if (workspace.id == lastUsedId) {
                    { WrPill(WrStrings.obLastUsed(), WrPillKind.NEUTRAL) }
                } else {
                    null
                },
                modifier = Modifier.testTag("Workspace.${workspace.name}")
            )
        }
    }
}
