package io.writeopia.account.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.writeopia.auth.core.manager.DeleteWorkspaceError
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.utils.toBoolean
import io.writeopia.sdk.models.workspace.Role
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.flow.StateFlow

@Composable
fun SettingsAccountScreen(
    isLoggedInState: StateFlow<ResultData<Boolean>>,
    workspacesState: StateFlow<ResultData<List<Workspace>>>,
    exportWorkspaceState: StateFlow<ResultData<Unit>>,
    deleteAccountInProgress: StateFlow<Boolean>,
    deleteAccountFailed: StateFlow<Boolean>,
    userEmail: StateFlow<String>,
    currentWorkspace: StateFlow<Workspace?>,
    deleteWorkspaceInProgress: StateFlow<Boolean>,
    deleteWorkspaceError: StateFlow<DeleteWorkspaceError?>,
    goToRegister: () -> Unit,
    switchSpace: () -> Unit,
    changeWorkspace: () -> Unit,
    exportWorkspace: (String) -> Unit,
    resetExportState: () -> Unit,
    resetPassword: () -> Unit,
    logout: () -> Unit,
    deleteAccount: () -> Unit,
    deleteWorkspace: (workspaceId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showDeleteWorkspaceDialog by remember { mutableStateOf(false) }
    val workspace by currentWorkspace.collectAsState()

    Column(
        modifier = modifier.fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        val isLoggedIn = isLoggedInState.collectAsState().value.toBoolean()

        if (!isLoggedIn) {
            Text(
                text = WrStrings.youAreOffline(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            AccountMenuItem(
                title = WrStrings.singIn(),
                icon = WrIcons.person,
                onClick = goToRegister
            )

            if (LocalPlatform.current != PlatformType.WEB) {
                Spacer(modifier = Modifier.height(8.dp))

                AccountMenuItem(
                    title = WrStrings.switchSpace(),
                    icon = WrIcons.group,
                    onClick = switchSpace
                )
            }
        } else {
            AccountMenuItem(
                title = WrStrings.changeWorkspace(),
                icon = WrIcons.group,
                onClick = changeWorkspace
            )

            Spacer(modifier = Modifier.height(8.dp))

            AccountMenuItem(
                title = WrStrings.exportWorkspace(),
                icon = WrIcons.download,
                onClick = { showExportDialog = true }
            )

            Spacer(modifier = Modifier.height(8.dp))

            AccountMenuItem(
                title = WrStrings.resetPassword(),
                icon = WrIcons.lock,
                onClick = resetPassword
            )

            Spacer(modifier = Modifier.height(8.dp))

            AccountMenuItem(
                title = WrStrings.logout(),
                icon = WrIcons.backArrowDesktop,
                onClick = { showLogoutDialog = true }
            )

            SubscriptionSection(
                signedIn = isLoggedIn,
                titleStyle = MaterialTheme.typography.titleMedium,
                actionButton = { text, destructive, onClick ->
                    AccountMenuItem(
                        title = text,
                        icon = if (destructive) WrIcons.close else WrIcons.link,
                        onClick = onClick,
                        destructive = destructive
                    )
                },
                modifier = Modifier.padding(top = 24.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            TrackingConsentSection()

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = WrStrings.dangerZone(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Only an admin can delete the workspace (the backend checks it too).
            if (workspace?.role.equals(Role.ADMIN.value, ignoreCase = true)) {
                AccountMenuItem(
                    title = WrStrings.deleteWorkspace(),
                    icon = WrIcons.delete,
                    onClick = { showDeleteWorkspaceDialog = true },
                    destructive = true
                )

                Spacer(modifier = Modifier.height(8.dp))
            }

            AccountMenuItem(
                title = WrStrings.deleteAccount(),
                icon = WrIcons.delete,
                onClick = { showDeleteDialog = true },
                destructive = true
            )
        }
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = {
                Text(text = WrStrings.logout())
            },
            text = {
                Text(text = WrStrings.areYouSure())
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        logout()
                    }
                ) {
                    Text(
                        text = WrStrings.logout(),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text(text = WrStrings.cancel())
                }
            }
        )
    }

    if (showDeleteDialog) {
        val isDeleting by deleteAccountInProgress.collectAsState()
        val failed by deleteAccountFailed.collectAsState()
        val email by userEmail.collectAsState()
        // The failure flag may be left over from an earlier dialog: only this one's attempt counts.
        var submitted by remember { mutableStateOf(false) }
        var confirmEmailInput by remember { mutableStateOf("") }
        val canDelete = !isDeleting &&
            email.isNotBlank() &&
            confirmEmailInput.trim().equals(email, ignoreCase = true)

        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteDialog = false },
            title = {
                Text(text = WrStrings.areYouSure())
            },
            text = {
                Column {
                    Text(text = WrStrings.notesWillBeDeleted(), fontWeight = FontWeight.Bold)

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(text = WrStrings.confirmEmail())

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = confirmEmailInput,
                        onValueChange = { confirmEmailInput = it },
                        singleLine = true,
                        enabled = !isDeleting,
                        placeholder = { Text(WrStrings.email()) }
                    )

                    if (failed && submitted && !isDeleting) {
                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = WrStrings.deleteAccountFailed(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        submitted = true
                        deleteAccount()
                    },
                    enabled = canDelete
                ) {
                    if (isDeleting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = WrStrings.deleteAccount(),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    enabled = !isDeleting
                ) {
                    Text(text = WrStrings.cancel())
                }
            }
        )
    }

    val workspaceToDelete = workspace
    if (showDeleteWorkspaceDialog && workspaceToDelete != null) {
        DeleteWorkspaceDialog(
            workspaceName = workspaceToDelete.name,
            inProgress = deleteWorkspaceInProgress,
            error = deleteWorkspaceError,
            onConfirm = { deleteWorkspace(workspaceToDelete.id) },
            onDismiss = { showDeleteWorkspaceDialog = false }
        )
    }

    if (showExportDialog) {
        ExportWorkspaceDialog(
            workspacesState = workspacesState,
            exportState = exportWorkspaceState,
            onExport = exportWorkspace,
            onDismiss = {
                showExportDialog = false
                resetExportState()
            }
        )
    }
}

@Composable
private fun AccountMenuItem(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    val contentColor = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onBackground
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(WriteopiaTheme.colorScheme.optionButton)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = contentColor,
            modifier = Modifier.size(24.dp)
        )

        Spacer(modifier = Modifier.width(16.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = contentColor,
            modifier = Modifier.weight(1f)
        )

        Icon(
            imageVector = WrIcons.arrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp)
        )
    }
}
