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
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.commonui.presentations.rememberPresentationOpener
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.notemenu.viewmodel.EditableSlide
import io.writeopia.notemenu.viewmodel.PresentationEditState
import io.writeopia.notemenu.viewmodel.PresentationEditor
import io.writeopia.notemenu.viewmodel.PresentationEditViewModel
import kotlinx.coroutines.flow.first

/** Shows the edit screen of a presentation, in a dialog, while [editor] has one open (desktop). */
@Composable
fun PresentationEditHost(editor: PresentationEditor) {
    val state by editor.state.collectAsState()
    val current = state ?: return

    Dialog(
        onDismissRequest = { if (!current.isUpdating) editor.close() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // Inside the dialog, the dialogs of the screen too: shown from outside, they would open behind its window.
        PresentationEditContent(editor, current, Modifier.fillMaxSize())
    }
}

/**
 * The edit screen of a presentation as a screen of its own (mobile): it opens [presentationId] and
 * goes back once the editor closes (the close button, the system back, or an update handed to the AI).
 */
@Composable
fun PresentationEditRoute(
    viewModel: PresentationEditViewModel,
    presentationId: String,
    title: String,
    navigateBack: () -> Unit,
) {
    val editor = viewModel.editor

    LaunchedEffect(presentationId) {
        viewModel.start(presentationId, title)
        editor.state.first { it == null }
        navigateBack()
    }

    val current = editor.state.collectAsState().value ?: return

    // A text update runs only a moment and can't be left; anything else asks before dropping changes.
    PresentationEditBackHandler(enabled = true) {
        if (current.progress == null) editor.close()
    }

    PresentationEditContent(editor, current, Modifier.fillMaxSize().safeDrawingPadding())
}

/** The edit screen of [state], with the dialogs it may show. */
@Composable
private fun PresentationEditContent(editor: PresentationEditor, state: PresentationEditState, modifier: Modifier) {
    val openPresentation = rememberPresentationOpener(editor::link)

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        PresentationEditScreen(
            state = state,
            actions = PresentationEditActions(
                onTextChange = editor::setText,
                onInstructionChange = editor::setInstruction,
                onUpdate = editor::update,
                onClose = { editor.close() },
                onAskAddSlide = editor::askAddSlide,
                onAddSlide = editor::addSlide,
                onCancelAddSlide = editor::cancelAddSlide,
                onRemoveSlide = editor::removeSlide,
                onOpen = { presentation -> openPresentation(presentation.id, presentation.url) },
            ),
            modifier = modifier,
        )
    }

    state.progress?.let { progress -> UpdatingDialog(progress) }

    if (state.askDiscard) {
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

/** What the edit screen can ask of its editor. */
class PresentationEditActions(
    val onTextChange: (slide: Int, field: Int, text: String) -> Unit = { _, _, _ -> },
    val onInstructionChange: (slide: Int, instruction: String) -> Unit = { _, _ -> },
    val onUpdate: () -> Unit = {},
    val onClose: () -> Unit = {},
    val onAskAddSlide: (afterIndex: Int) -> Unit = {},
    val onAddSlide: (instruction: String) -> Unit = {},
    val onCancelAddSlide: () -> Unit = {},
    val onRemoveSlide: (index: Int) -> Unit = {},
    val onOpen: (WebPresentation) -> Unit = {},
)

/**
 * The slides of a presentation, one card per slide, each text in a field. "+" adds a slide (with
 * how it should look) and "−" removes one, only on the screen; "Update" sends every change at once.
 */
@Composable
fun PresentationEditScreen(
    state: PresentationEditState,
    actions: PresentationEditActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopBar(state, actions.onUpdate, actions.onClose)
        HorizontalDivider()

        state.updated?.let { presentation -> UpdatedBanner(onOpen = { actions.onOpen(presentation) }) }
        state.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }

        when {
            state.aiWorking -> Message(loading = true, text = PresentationEditor.AI_WORKING)
            state.isLoading -> Message(loading = true, text = "Loading the texts…")
            // Not loaded (the error above says why), or a page with no texts to edit: no slide list,
            // whose "+" would add slides that can never be sent.
            !state.isEditable -> if (state.error == null) {
                Message(
                    loading = false,
                    text = "This presentation can't be edited in the app. Only presentations made with the " +
                        "Presentation button of the editor can."
                )
            }

            else -> SlideList(state, actions)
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
            Button(onClick = onUpdate, enabled = state.hasChanges && !state.isUpdating) { Text("Update") }
        }
    }
    if (state.changesSlides && state.hasChanges && !state.isUpdating) {
        Text(
            text = "Slides were added or removed: the AI changes the page in the background when you press Update, " +
                "and the AI tasks show how it goes.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        )
    }
}

/** While "Update" runs: it can't be dismissed, and says what is happening. */
@Composable
private fun UpdatingDialog(progress: String) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Card(shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier.padding(28.dp).widthIn(min = 260.dp, max = 360.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Updating the presentation",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(20.dp))
                CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = progress,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun UpdatedBanner(onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Updated. The page shows the changes within a minute.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onOpen) { Text("Open") }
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
private fun SlideList(state: PresentationEditState, actions: PresentationEditActions) {
    val slides = state.slides.orEmpty()
    val enabled = !state.isUpdating

    /** The "+" after [index], or the box to describe the new slide when it was pressed. */
    @Composable
    fun AddPlace(index: Int) {
        if (state.addingAfter == index) {
            NewSlideBox(index, onAdd = actions.onAddSlide, onCancel = actions.onCancelAddSlide)
        } else {
            AddSlideButton(enabled) { actions.onAskAddSlide(index) }
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "add-first") { AddPlace(-1) }
            itemsIndexed(slides, key = { _, slide -> slide.id }) { slideIndex, slide ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlideCard(
                        number = slideIndex + 1,
                        slide = slide,
                        enabled = enabled,
                        // A presentation keeps at least one slide.
                        canRemove = slides.size > 1,
                        onRemove = { actions.onRemoveSlide(slideIndex) },
                        onTextChange = { field, text -> actions.onTextChange(slideIndex, field, text) },
                        onInstructionChange = { text -> actions.onInstructionChange(slideIndex, text) },
                    )
                    AddPlace(slideIndex)
                }
            }
        }
    }
}

/** One slide: "Slide N" with its "−", then its texts, or, for a new slide, how it should look. */
@Composable
private fun SlideCard(
    number: Int,
    slide: EditableSlide,
    enabled: Boolean,
    canRemove: Boolean,
    onRemove: () -> Unit,
    onTextChange: (field: Int, text: String) -> Unit,
    onInstructionChange: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (slide.isNew) "Slide $number · new" else "Slide $number",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (canRemove) {
                    IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = WrIcons.remove,
                            contentDescription = "Remove slide $number",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (slide.isNew) {
                InstructionField(slide.instruction.orEmpty(), enabled, onInstructionChange)
                Text(
                    text = "The AI writes this slide when you press Update.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                slide.fields.forEachIndexed { fieldIndex, field ->
                    OutlinedTextField(
                        value = field.text,
                        onValueChange = { text -> onTextChange(fieldIndex, text) },
                        label = { Text(field.label) },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** How a new slide should look: three lines tall at first, growing with the text. */
@Composable
private fun InstructionField(
    value: String,
    enabled: Boolean,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= PresentationEditor.MAX_INSTRUCTION_LENGTH) onChange(it) },
        label = { Text("How should the slide look?") },
        placeholder = { Text("What it shows and how. Leave empty to let the AI choose.") },
        minLines = 3,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
    )
}

/** The "+" between two slides. */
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

/**
 * Where the "+" was pressed: how the new slide should look. "Add slide" puts it in the list; the
 * AI writes it only when the person presses "Update".
 */
@Composable
private fun NewSlideBox(afterIndex: Int, onAdd: (String) -> Unit, onCancel: () -> Unit) {
    var instruction by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (afterIndex < 0) "New first slide" else "New slide after slide ${afterIndex + 1}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            InstructionField(instruction, enabled = true, onChange = { instruction = it }, modifier = Modifier.focusRequester(focus))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Spacer(modifier = Modifier.width(8.dp))
                Button(onClick = { onAdd(instruction) }) { Text("Add slide") }
            }
        }
    }
}
