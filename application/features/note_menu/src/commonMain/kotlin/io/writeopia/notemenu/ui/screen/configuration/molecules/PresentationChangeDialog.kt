package io.writeopia.notemenu.ui.screen.configuration.molecules

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import io.writeopia.commonui.dtos.MenuItemUi

/** What changes who can open a presentation, so it asks first. */
internal enum class PresentationChange { PUBLISH, UNPUBLISH, DELETE }

/** Asks before publishing, unpublishing or deleting a presentation. */
@Composable
internal fun PresentationChangeDialog(
    change: PresentationChange,
    presentation: MenuItemUi.PresentationUi,
    onDismiss: () -> Unit,
    onDelete: (String) -> Unit,
    onPublish: (String, Boolean) -> Unit,
) {
    val name = presentation.title.ifBlank { "Untitled presentation" }
    val title = when (change) {
        PresentationChange.PUBLISH -> "Publish this presentation?"
        PresentationChange.UNPUBLISH -> "Unpublish this presentation?"
        PresentationChange.DELETE -> "Delete this presentation?"
    }
    val text = when (change) {
        PresentationChange.PUBLISH -> "Anyone with the link of \"$name\" will be able to open it."
        PresentationChange.UNPUBLISH ->
            "The link of \"$name\" will stop working. Only the members of the workspace will be able to open it."

        PresentationChange.DELETE ->
            if (presentation.isPublished) {
                "\"$name\" will be deleted, and its link will stop working for everyone who has it."
            } else {
                "\"$name\" will be deleted."
            }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    when (change) {
                        PresentationChange.PUBLISH -> onPublish(presentation.documentId, true)
                        PresentationChange.UNPUBLISH -> onPublish(presentation.documentId, false)
                        PresentationChange.DELETE -> onDelete(presentation.documentId)
                    }
                }
            ) {
                when (change) {
                    PresentationChange.PUBLISH -> Text("Publish")
                    PresentationChange.UNPUBLISH -> Text("Unpublish")
                    PresentationChange.DELETE -> Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
