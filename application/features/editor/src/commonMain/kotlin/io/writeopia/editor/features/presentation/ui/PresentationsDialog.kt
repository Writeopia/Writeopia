package io.writeopia.editor.features.presentation.ui

import io.writeopia.resources.WrStrings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.commonui.sharing.ShareDialog
import io.writeopia.commonui.sharing.ShareSheet
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.editor.features.presentation.viewmodel.PresentationsController

/**
 * The Presentation dialog of the editor, like the sheet of the Mac app: the AI writes a deck of the
 * document as a web page, private until shared, which then lives in the documents menu. Only the deck
 * just made is shown here, with its link.
 */
@Composable
fun PresentationsDialog(
    controller: PresentationsController,
    openPresentation: (id: String, publicUrl: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    shareAsSheet: Boolean = false,
) {
    val isGenerating by controller.isGenerating.collectAsState()
    val error by controller.error.collectAsState()
    val created by controller.created.collectAsState()
    val stage by controller.stage.collectAsState()
    var sharedPresentation by remember { mutableStateOf<WebPresentation?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = modifier.widthIn(max = 440.dp).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(24.dp).fillMaxWidth()) {
                Text(
                    text = "Presentation",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "The AI writes a slide deck of this document as a web page. It shows in " +
                        "the documents menu, in the folder of this document. Only the members of the " +
                        "workspace can open it, until you share it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                created?.let { page ->
                    Spacer(modifier = Modifier.height(16.dp))
                    CreatedPresentation(
                        presentation = page,
                        open = { openPresentation(page.id, page.url) },
                        share = { sharedPresentation = page },
                    )
                }

                if (error != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = error ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (isGenerating) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stage ?: "Working…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = controller::cancel) { Text("Cancel") }
                        // Only closes the dialog: the job is followed apart from the editor.
                        TextButton(onClick = onDismiss) { Text(WrStrings.paInBackground()) }
                    } else {
                        Row(
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.medium)
                                .clickable(onClick = controller::generate)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = WrIcons.ai,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Create presentation",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = onDismiss) { Text("Done") }
                    }
                }
            }
        }
    }

    sharedPresentation?.let { presentation ->
        val title = presentation.title.ifBlank { "Untitled presentation" }
        val sharing = remember(presentation.id) { controller.sharing(presentation.id) }
        val dismiss = { sharedPresentation = null }
        if (shareAsSheet) {
            ShareSheet(title = title, sharing = sharing, onDismiss = dismiss)
        } else {
            ShareDialog(title = title, sharing = sharing, onDismiss = dismiss)
        }
    }
}

/** The deck just made: a click opens it in the browser. */
@Composable
private fun CreatedPresentation(
    presentation: WebPresentation,
    open: () -> Unit,
    share: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = open)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = WrIcons.play,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = presentation.title.ifBlank { "Untitled" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Click to open it in the browser",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = share) { Text("Share") }
    }
}
