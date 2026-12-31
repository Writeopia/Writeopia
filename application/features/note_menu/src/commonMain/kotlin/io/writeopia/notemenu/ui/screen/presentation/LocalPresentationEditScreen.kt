package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.localpresentations.LocalAiStatus
import io.writeopia.localpresentations.LocalPresentationActivity
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.Slide
import io.writeopia.localpresentations.SlideImage
import io.writeopia.notemenu.ui.screen.file.fileChooserLoad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * How many times something was undone or redone: a text typed and undone at once looks unchanged to
 * its field, which must still take it back.
 */
private val LocalTravels = compositionLocalOf { 0 }

/** Something to ask the model, waiting for the person's words. */
private sealed interface Wish {
    data class Add(val after: String) : Wish

    data class Rewrite(val slide: String) : Wish
}

/**
 * Changes a presentation made on this computer: its texts, slides, theme and images. There is
 * nothing to save: each change is kept, and shown in the browser, right away. Only writing a slide
 * asks the model.
 */
@Composable
fun LocalPresentationEditScreen(
    library: LocalPresentations,
    id: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val presentations by library.presentations.collectAsState()
    val activity by remember(library, id) { library.activity(id) }.collectAsState(LocalPresentationActivity())
    val ai by produceState<LocalAiStatus>(LocalAiStatus.NotSetUp, library) { value = library.ai() }
    val hasAi = ai is LocalAiStatus.Ready
    var wish by remember { mutableStateOf<Wish?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    var travels by remember { mutableStateOf(0) }

    fun undo() {
        library.undo(id)
        travels++
    }

    fun redo() {
        library.redo(id)
        travels++
    }

    val deck = presentations.firstOrNull { it.id == id }?.deck
    LaunchedEffect(deck == null) { if (deck == null) onClose() }
    if (deck == null) return

    Column(
        modifier = modifier.fillMaxSize().onPreviewKeyEvent { event ->
            // Before the text fields, whose own undo knows only what was typed in one of them.
            val isUndo = event.key == Key.Z && (event.isMetaPressed || event.isCtrlPressed)
            if (isUndo && event.type == KeyEventType.KeyDown) {
                if (event.isShiftPressed) redo() else undo()
            }
            isUndo
        }
    ) {
        TopBar(deck.title, activity, onUndo = ::undo, onRedo = ::redo, onClose = onClose)
        HorizontalDivider()
        if (activity.isUnsaved) {
            Text(
                "Your last changes are not saved. Check that the disk isn't full: the next change saves them all.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("localPresentation.unsaved"),
            )
        }

        CompositionLocalProvider(LocalTravels provides travels) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item(key = "presentation") {
                        Section {
                            SyncedTextField(deck.title, { library.setTitle(id, it) }, label = "Title")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Theme", style = MaterialTheme.typography.bodyMedium)
                                library.themes.forEach { theme ->
                                    FilterChip(
                                        selected = theme.id == deck.theme.id,
                                        onClick = { library.setTheme(id, theme.id) },
                                        label = { Text(theme.id.replaceFirstChar { it.uppercase() }) },
                                    )
                                }
                            }
                            (ai as? LocalAiStatus.Refused)?.let {
                                Hint(
                                    "The local AI runs on another computer (${it.computer}), so it can't write slides in the private space."
                                )
                            }
                            if (!activity.isUnsaved) Hint("Changes are saved and shown in the browser as you make them.")
                        }
                    }
                    itemsIndexed(deck.slides, key = { _, slide -> slide.id }) { index, slide ->
                        val isRewriting = slide.id in activity.rewriting
                        Section {
                            SlideHeader(
                                slide = slide,
                                number = index + 1,
                                isBusy = isRewriting || (slide.status == Slide.Status.PENDING && activity.isWorking),
                                options = SlideOptions(
                                    moveUp = { library.moveSlide(id, slide.id, -1) }.takeIf { index > 0 },
                                    moveDown = { library.moveSlide(id, slide.id, 1) }.takeIf { index < deck.slides.lastIndex },
                                    add = { wish = Wish.Add(slide.id) }
                                        .takeIf { hasAi && deck.slides.size < LocalPresentations.MAX_SLIDES },
                                    rewrite = { wish = Wish.Rewrite(slide.id) }
                                        .takeIf { hasAi && !isRewriting && slide.status != Slide.Status.PENDING },
                                    delete = { library.removeSlide(id, slide.id) }.takeIf { deck.slides.size > 1 },
                                ),
                            )
                            SlideTexts(library, id, slide, enabled = !isRewriting)
                            SlidePicture(library, id, slide, onError = { error = it })
                        }
                    }
                }
            }
        }
    }

    wish?.let { current ->
        WishDialog(
            isRewrite = current is Wish.Rewrite,
            otherComputer = (ai as? LocalAiStatus.Ready)?.otherComputer,
            onAsk = { words ->
                wish = null
                when (current) {
                    is Wish.Add -> library.addSlide(id, current.after, words)
                    is Wish.Rewrite -> library.rewrite(id, current.slide, words)
                }
            },
            onDismiss = { wish = null },
        )
    }

    (error ?: activity.editFailure)?.let { message ->
        val dismiss = {
            if (error != null) error = null else library.dismissEditFailure(id)
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Something went wrong") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = dismiss) { Text("OK") } },
        )
    }
}

@Composable
private fun TopBar(
    title: String,
    activity: LocalPresentationActivity,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(onClick = onClose) { Icon(WrIcons.close, contentDescription = "Close", modifier = Modifier.size(20.dp)) }
        Column(modifier = Modifier.weight(1f)) {
            Text("Edit presentation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                title.ifBlank { "Untitled presentation" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        IconButton(onClick = onUndo, enabled = activity.canUndo, modifier = Modifier.testTag("localPresentation.undo")) {
            Icon(WrIcons.undo, contentDescription = "Undo", modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onRedo, enabled = activity.canRedo, modifier = Modifier.testTag("localPresentation.redo")) {
            Icon(WrIcons.redo, contentDescription = "Redo", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Section(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun Hint(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)

/** What can be done with a slide now; null for what can't. */
private class SlideOptions(
    val moveUp: (() -> Unit)?,
    val moveDown: (() -> Unit)?,
    val add: (() -> Unit)?,
    val rewrite: (() -> Unit)?,
    val delete: (() -> Unit)?,
)

@Composable
private fun SlideHeader(slide: Slide, number: Int, isBusy: Boolean, options: SlideOptions) {
    var isOpen by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Slide $number",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        when {
            isBusy -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            slide.status != Slide.Status.READY -> Hint("Not written", MaterialTheme.colorScheme.error)
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            IconButton(onClick = { isOpen = true }, modifier = Modifier.size(32.dp).testTag("localPresentation.options.$number")) {
                Icon(WrIcons.moreHoriz, contentDescription = "Options of slide $number", modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
                @Composable
                fun Option(text: String, action: (() -> Unit)?) = DropdownMenuItem(
                    text = { Text(text) },
                    enabled = action != null,
                    onClick = {
                        isOpen = false
                        action?.invoke()
                    },
                )
                Option("Move up", options.moveUp)
                Option("Move down", options.moveDown)
                HorizontalDivider()
                Option("Add a slide after this one…", options.add)
                Option("Rewrite with AI…", options.rewrite)
                HorizontalDivider()
                Option("Delete slide", options.delete)
            }
        }
    }
}

@Composable
private fun SlideTexts(library: LocalPresentations, id: String, slide: Slide, enabled: Boolean) {
    slide.fields.forEach { field ->
        SyncedTextField(
            text = field.text,
            onChange = { library.setText(id, slide.id, field.key, it) },
            label = localFieldLabel(field.key),
            enabled = enabled,
        )
        val limit = library.limit(slide, field.key)
        if (limit != null && field.text.length > limit) {
            Hint(
                "This may be too long for the slide: ${field.text.length} characters, and $limit fit.",
                MaterialTheme.colorScheme.error,
            )
        }
    }
    if (enabled && library.hasRoomForText(slide)) {
        TextButton(onClick = { library.addText(id, slide.id) }) { Text("Add text") }
    }
}

@Composable
private fun SlidePicture(library: LocalPresentations, id: String, slide: Slide, onError: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var isHovered by remember { mutableStateOf(false) }

    fun keep(work: suspend () -> Result<Unit>) {
        scope.launch { work().onFailure { onError(it.message ?: "The image could not be added.") } }
    }

    fun choose() {
        fileChooserLoad("Choose an image").firstOrNull()?.let { file -> keep { library.setImage(id, slide.id, file.fullPath) } }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .imageFileDrop(onHover = { isHovered = it }) { path -> keep { library.setImage(id, slide.id, path) } }
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isHovered) 0.15f else 0f)),
    ) {
        val image = slide.image
        if (image == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = ::choose) { Text("Add image…") }
                TextButton(onClick = { keep { library.pasteImage(id, slide.id) } }) { Text("Paste") }
                Hint("or drop one here")
            }
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val picture by produceState<ImageBitmap?>(null, image.src) {
                value = library.image(id, slide)?.let { data ->
                    withContext(Dispatchers.Default) { runCatching { data.decodeToImageBitmap() }.getOrNull() }
                }
            }
            Box(modifier = Modifier.size(width = 120.dp, height = 80.dp).clip(RoundedCornerShape(8.dp))) {
                picture?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SyncedTextField(
                    text = image.alt,
                    onChange = { library.setImageDescription(id, slide.id, it) },
                    label = "Describe the image",
                    hint = "For people who can't see it",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlideImage.Place.entries.forEach { place ->
                        FilterChip(
                            selected = place == image.place,
                            onClick = { library.setImagePlace(id, slide.id, place) },
                            label = { Text(if (place == SlideImage.Place.SIDE) "Beside the text" else "Behind the text") },
                        )
                    }
                }
                Row {
                    TextButton(onClick = ::choose) { Text("Replace…") }
                    TextButton(onClick = { library.removeImage(id, slide.id) }) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

/**
 * A field that keeps its own copy of the text, so typing never waits for the library, and takes
 * [text] when something else changed it (undo, the model).
 */
@Composable
private fun SyncedTextField(
    text: String,
    onChange: (String) -> Unit,
    label: String,
    enabled: Boolean = true,
    hint: String? = null,
) {
    var value by remember { mutableStateOf(TextFieldValue(text)) }
    var sent by remember { mutableStateOf(text) }

    LaunchedEffect(text, LocalTravels.current) {
        if (text != sent) {
            sent = text
            value = TextFieldValue(text, TextRange(text.length))
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = { new ->
            val limited = if (new.text.length <= LocalPresentations.MAX_TEXT_LENGTH) new else value
            val isTyped = limited.text != value.text
            value = limited
            if (isTyped) {
                sent = limited.text
                onChange(limited.text)
            }
        },
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun WishDialog(isRewrite: Boolean, otherComputer: String?, onAsk: (String) -> Unit, onDismiss: () -> Unit) {
    var words by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isRewrite) "Rewrite this slide" else "Add a slide") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (otherComputer == null) {
                        "Your local AI writes it."
                    } else {
                        "Your local AI writes it. It runs on another computer ($otherComputer): the presentation is sent there."
                    }
                )
                OutlinedTextField(
                    value = words,
                    onValueChange = { words = it.take(MAX_WISH_LENGTH) },
                    label = { Text("What should it say?") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("localPresentation.wish"),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAsk(words) }) { Text("Write") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The name of a text of a slide: `title`, `point2`, `step1Label`. */
internal fun localFieldLabel(key: String): String {
    val match = Regex("([a-z]+)(\\d+)(Label|Text)?").matchEntire(key)
        ?: return key.replaceFirstChar { it.uppercase() }
    val (kind, number, part) = match.destructured
    val name = "${kind.replaceFirstChar { it.uppercase() }} $number"
    return when (part) {
        "Label" -> "$name: name"
        "Text" -> "$name: text"
        else -> name
    }
}

private const val MAX_WISH_LENGTH = 1000
