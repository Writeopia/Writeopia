package io.writeopia.notemenu.ui.screen.configuration.molecules

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.commonui.sharing.ItemSharing
import io.writeopia.commonui.sharing.ShareDialog
import io.writeopia.commonui.sharing.ShareSheet

internal val MenuItemUi.PresentationUi.shownTitle: String get() = title.ifBlank { "Untitled presentation" }

/** Who can open the presentation: a bottom sheet on touch screens ([asSheet]), else a dialog. */
@Composable
internal fun PresentationShareDialog(
    presentation: MenuItemUi.PresentationUi,
    sharingOf: (String) -> ItemSharing?,
    onDismiss: () -> Unit,
    asSheet: Boolean = false,
) {
    val sharing = remember(presentation.documentId) { sharingOf(presentation.documentId) } ?: return
    if (asSheet) {
        ShareSheet(title = presentation.shownTitle, sharing = sharing, onDismiss = onDismiss)
    } else {
        ShareDialog(title = presentation.shownTitle, sharing = sharing, onDismiss = onDismiss)
    }
}

/** Asks before deleting a presentation. */
@Composable
internal fun PresentationDeleteDialog(
    presentation: MenuItemUi.PresentationUi,
    onDismiss: () -> Unit,
    onDelete: (String) -> Unit,
) {
    val name = presentation.shownTitle
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete this presentation?") },
        text = {
            Text(
                if (presentation.isLocal) {
                    "\"$name\" will be deleted from this computer."
                } else {
                    "\"$name\" will be deleted, and its link will stop working for everyone who has it."
                }
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onDelete(presentation.documentId)
                }
            ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
