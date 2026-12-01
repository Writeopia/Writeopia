package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.notemenu.viewmodel.EditableSlide
import io.writeopia.notemenu.viewmodel.PresentationEditState
import io.writeopia.notemenu.viewmodel.PresentationEditor

/** Shows the edit screen of a presentation while [editor] has one open. */
@Composable
fun PresentationEditHost(editor: PresentationEditor) {
    val state by editor.state.collectAsState()
    val current = state ?: return

    Dialog(
        onDismissRequest = { editor.close() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            PresentationEditScreen(
                state = current,
                onTextChange = editor::setText,
                onUpdate = editor::update,
                onClose = { editor.close() },
                onAddSlide = editor::askAddSlide,
                onRemoveSlide = editor::askRemoveSlide,
            )
        }
    }

    current.addingAfter?.let { after -> AddSlideDialog(after, onAdd = editor::addSlide, onCancel = editor::cancelSlideChange) }

    current.removing?.let { index ->
        AlertDialog(
            onDismissRequest = editor::cancelSlideChange,
            title = { Text("Remove slide ${index + 1}?") },
            text = { Text("The AI takes the slide out of the page and republishes it at the same link.") },
            confirmButton = {
                TextButton(onClick = editor::removeSlide) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = editor::cancelSlideChange) { Text("Cancel") } },
        )
    }

    if (current.askDiscard) {
        AlertDialog(
            onDismissRequest = editor::keepEditing,
            title = { Text("Discard your changes?") },
            confirmButton = {
                TextButton(onClick = { editor.close(discard = true) }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = editor::keepEditing) { Text("Keep editing") } },
        )
    }
}

/**
 * The texts of a presentation, one card per slide, each text in a field; "Update" puts them in
 * the page. Only the texts change: the design of the page stays as the AI made it.
 */
@Composable
fun PresentationEditScreen(
    state: PresentationEditState,
    onTextChange: (slide: Int, field: Int, text: String) -> Unit,
    onUpdate: () -> Unit,
    onClose: () -> Unit,
    onAddSlide: (afterIndex: Int) -> Unit = {},
    onRemoveSlide: (index: Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopBar(state, onUpdate, onClose)
        HorizontalDivider()

        state.slideChange?.let { progress ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = progress.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        state.updated?.let { presentation -> UpdatedBanner(presentation.url) }
        state.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }

        when {
            state.isLoading -> Message(loading = true, text = "Loading the texts…")
            !state.isEditable && state.error == null -> Message(
                loading = false,
                text = "This presentation can't be edited in the app. Only presentations made with the " +
                    "Presentation button of the editor can."
            )

            else -> SlideList(
                slides = state.slides.orEmpty(),
                enabled = !state.isBusy,
                onTextChange = onTextChange,
                onAddSlide = onAddSlide,
                onRemoveSlide = onRemoveSlide,
            )
        }
    }
}

@Composable
private fun TopBar(state: PresentationEditState, onUpdate: () -> Unit, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = WrIcons.close,
            contentDescription = "Close",
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClose).padding(8.dp).size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Edit presentation",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = state.title.ifBlank { "Untitled presentation" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (state.isEditable) {
            Button(onClick = onUpdate, enabled = state.hasChanges && !state.isBusy) {
                if (state.isUpdating) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Updating…")
                } else {
                    Text("Update")
                }
            }
        }
    }
}

@Composable
private fun UpdatedBanner(url: String) {
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Updated. The page shows the new texts within a minute.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { runCatching { uriHandler.openUri(url) } }) { Text("Open") }
    }
}

@Composable
private fun Message(loading: Boolean, text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                Spacer(modifier = Modifier.height(12.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 480.dp),
            )
        }
    }
}

@Composable
private fun SlideList(
    slides: List<EditableSlide>,
    enabled: Boolean,
    onTextChange: (slide: Int, field: Int, text: String) -> Unit,
    onAddSlide: (afterIndex: Int) -> Unit,
    onRemoveSlide: (index: Int) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "add-first") { AddSlideButton(enabled) { onAddSlide(-1) } }
            itemsIndexed(slides, key = { _, slide -> slide.id }) { slideIndex, slide ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Slide ${slideIndex + 1}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                // A presentation keeps at least one slide.
                                if (slides.size > 1) {
                                    IconButton(
                                        onClick = { onRemoveSlide(slideIndex) },
                                        enabled = enabled,
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = WrIcons.remove,
                                            contentDescription = "Remove slide ${slideIndex + 1}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                            slide.fields.forEachIndexed { fieldIndex, field ->
                                OutlinedTextField(
                                    value = field.text,
                                    onValueChange = { text -> onTextChange(slideIndex, fieldIndex, text) },
                                    label = { Text(field.label) },
                                    enabled = enabled,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    AddSlideButton(enabled) { onAddSlide(slideIndex) }
                }
            }
        }
    }
}

/** The "+" between two slides: the AI adds one there. */
@Composable
private fun AddSlideButton(enabled: Boolean, onClick: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = onClick, enabled = enabled) {
            Icon(imageVector = WrIcons.add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add a slide here", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Asks what the new slide says; empty lets the AI choose from the document and the slides around it. */
@Composable
private fun AddSlideDialog(afterIndex: Int, onAdd: (String) -> Unit, onCancel: () -> Unit) {
    var instruction by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (afterIndex < 0) "Add a first slide" else "Add a slide after slide ${afterIndex + 1}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Say what the new slide should show. The AI writes it in the style of the others.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { if (it.length <= MAX_INSTRUCTION_LENGTH) instruction = it },
                    placeholder = { Text("Leave empty to let the AI choose") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(instruction) }) { Text("Add slide") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

/** The backend's limit (`SlideChanges.MAX_INSTRUCTION_LENGTH`). */
private const val MAX_INSTRUCTION_LENGTH = 1_000
