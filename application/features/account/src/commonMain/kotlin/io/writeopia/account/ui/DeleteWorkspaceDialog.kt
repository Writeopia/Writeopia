package io.writeopia.account.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.writeopia.auth.core.manager.DeleteWorkspaceError
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.flow.StateFlow

/**
 * Asks for the name of the workspace before deleting it with everything in it, like the email
 * the account deletion asks for.
 */
@Composable
fun DeleteWorkspaceDialog(
    workspaceName: String,
    inProgress: StateFlow<Boolean>,
    error: StateFlow<DeleteWorkspaceError?>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isDeleting by inProgress.collectAsState()
    val failure by error.collectAsState()
    // The failure flag may be left over from an earlier dialog: only this one's attempt counts.
    var submitted by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    val canDelete = !isDeleting && workspaceName.isNotBlank() && nameInput.trim() == workspaceName.trim()

    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        title = { Text(text = WrStrings.deleteWorkspace()) },
        text = {
            Column {
                Text(text = WrStrings.deleteWorkspaceWarning(workspaceName), fontWeight = FontWeight.Bold)

                Spacer(modifier = Modifier.height(8.dp))

                Text(text = WrStrings.workspaceNameToConfirm())

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    enabled = !isDeleting,
                    placeholder = { Text(workspaceName.ifBlank { WrStrings.workspaceNamePlaceholder() }) }
                )

                val shownFailure = failure
                if (shownFailure != null && submitted && !isDeleting) {
                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = when (shownFailure) {
                            DeleteWorkspaceError.NOT_ADMIN -> WrStrings.deleteWorkspaceNotAdmin()
                            DeleteWorkspaceError.FAILED -> WrStrings.deleteWorkspaceFailed()
                        },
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
                    onConfirm()
                },
                enabled = canDelete
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(text = WrStrings.deleteWorkspace(), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isDeleting) {
                Text(text = WrStrings.cancel())
            }
        }
    )
}
