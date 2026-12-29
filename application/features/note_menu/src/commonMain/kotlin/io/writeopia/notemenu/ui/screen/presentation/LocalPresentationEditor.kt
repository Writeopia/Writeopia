package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.Slide
import io.writeopia.localpresentations.SlideImage
import io.writeopia.localpresentations.addText
import io.writeopia.localpresentations.limitOf
import io.writeopia.localpresentations.missingKeys
import io.writeopia.localpresentations.moveSlide
import io.writeopia.localpresentations.redo
import io.writeopia.localpresentations.removeImage
import io.writeopia.localpresentations.removeSlide
import io.writeopia.localpresentations.setImageDescription
import io.writeopia.localpresentations.setImagePlace
import io.writeopia.localpresentations.setText
import io.writeopia.localpresentations.setTheme
import io.writeopia.localpresentations.setTitle
import io.writeopia.localpresentations.undo
import io.writeopia.notemenu.ui.screen.file.chooseImage
import io.writeopia.notemenu.ui.screen.file.copiedImage
import io.writeopia.notemenu.ui.screen.file.imageDropTarget
import io.writeopia.notemenu.viewmodel.LocalPresentationsController
import io.writeopia.notemenu.viewmodel.LocalPresentationsController.Problem
import io.writeopia.resources.LocalPresentationStrings
import io.writeopia.resources.WrStrings
import org.jetbrains.compose.resources.decodeToImageBitmap

private const val TAG = "LocalPresentationEditor"

/** Something to ask the model, waiting for the person's words. */
private sealed interface Wish {
    data class AddAfter(val slide: String) : Wish

    data class Rewrite(val slide: String) : Wish
}

/**
 * Changes a presentation made on this computer: its texts, slides, theme and images. There is
 * nothing to save: each change is kept, and shown in the browser, right away. Without a local
 * model everything but asking it still works.
 */
@Composable
internal fun LocalPresentationEditor(
    controller: LocalPresentationsController,
    id: String,
    openInBrowser: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val library = controller.library
    val state by library.state.collectAsState()
    val deck = state[id]?.deck
    val hasAi by produceState(false) { value = library.ai() != null }
    var wish by remember { mutableStateOf<Wish?>(null) }

    // Deleted from somewhere else.
    if (deck == null) {
        LaunchedEffect(Unit) { controller.close() }
        return
    }

    Column(modifier = modifier.fillMaxSize().undoShortcuts(library, id)) {
        TopBar(
            canUndo = state.canUndo(id),
            canRedo = state.canRedo(id),
            onUndo = { library.undo(id) },
            onRedo = { library.redo(id) },
            onOpen = { openInBrowser(id) },
            onClose = controller::close,
        )
        HorizontalDivider()

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "deck") {
                    EditorCard {
                        TypedField(
                            value = deck.title,
                            onChange = { library.setTitle(id, it) },
                            label = LocalPresentationStrings.editTitle(),
                            modifier = Modifier.testTag("$TAG.title"),
                        )
                        ThemePicker(library, deck.theme.id, onPick = { library.setTheme(id, it) })
                        Text(
                            LocalPresentationStrings.editHint(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(deck.slides, key = { _, slide -> slide.id }) { index, slide ->
                    SlideEditor(
                        controller = controller,
                        id = id,
                        slide = slide,
                        index = index,
                        count = deck.slides.size,
                        isRewriting = state.isRewriting(id, slide.id),
                        hasAi = hasAi,
                        onWish = { wish = it },
                    )
                }
            }
        }
    }

    wish?.let { asked ->
        WishDialog(asked, onDismiss = { wish = null }) { words ->
            wish = null
            when (asked) {
                is Wish.AddAfter -> controller.addSlide(id, asked.slide, words)
                is Wish.Rewrite -> controller.rewrite(id, asked.slide, words)
            }
        }
    }
}

/** Before the text fields see them: each has its own undo, which knows nothing of the others. */
private fun Modifier.undoShortcuts(library: LocalPresentations, id: String): Modifier = onPreviewKeyEvent { event ->
    if (event.key != Key.Z || !(event.isMetaPressed || event.isCtrlPressed)) return@onPreviewKeyEvent false
    if (event.type == KeyEventType.KeyDown) {
        if (event.isShiftPressed) library.redo(id) else library.undo(id)
    }
    true
}

@Composable
private fun TopBar(
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpen: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(WrIcons.close, WrStrings.close(), onClick = onClose, tag = "close")
        Spacer(Modifier.width(8.dp))
        Text(
            LocalPresentationStrings.presentation(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        BarButton(WrIcons.undo, WrStrings.undo(), enabled = canUndo, onClick = onUndo, tag = "undo")
        BarButton(WrIcons.redo, WrStrings.redo(), enabled = canRedo, onClick = onRedo, tag = "redo")
        TextButton(onClick = onOpen, modifier = Modifier.testTag("$TAG.open")) { Text(LocalPresentationStrings.openBrowser()) }
    }
}

@Composable
private fun BarButton(icon: ImageVector, text: String, enabled: Boolean = true, tag: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag("$TAG.$tag")) {
        Icon(icon, contentDescription = text, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ThemePicker(library: LocalPresentations, selected: String, onPick: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(LocalPresentationStrings.editTheme(), style = MaterialTheme.typography.labelLarge)
        library.themes.forEach { theme ->
            FilterChip(
                selected = theme.id == selected,
                onClick = { onPick(theme.id) },
                label = { Text(theme.id.replaceFirstChar(Char::uppercase)) },
                modifier = Modifier.testTag("$TAG.theme.${theme.id}"),
            )
        }
    }
}

@Composable
private fun SlideEditor(
    controller: LocalPresentationsController,
    id: String,
    slide: Slide,
    index: Int,
    count: Int,
    isRewriting: Boolean,
    hasAi: Boolean,
    onWish: (Wish) -> Unit,
) {
    val library = controller.library
    var isTargeted by remember { mutableStateOf(false) }

    EditorCard(
        isHighlighted = isTargeted,
        modifier = Modifier.imageDropTarget(
            onHover = { isTargeted = it },
            onDrop = { controller.setImage(id, slide.id, it) },
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                LocalPresentationStrings.slide(index + 1),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            when {
                isRewriting || slide.status == Slide.Status.PENDING ->
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)

                slide.status == Slide.Status.FAILED -> Text(
                    LocalPresentationStrings.slideFailed(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.weight(1f))
            SlideMenu(library, id, slide, index, count, canAsk = hasAi, isRewriting = isRewriting, onWish = onWish)
        }

        slide.fields.forEach { field ->
            TypedField(
                value = field.text,
                onChange = { library.setText(id, slide.id, field.key, it) },
                label = labelOf(field.key),
                enabled = !isRewriting,
                modifier = Modifier.testTag("$TAG.${slide.id}.${field.key}"),
            )
            val limit = library.limitOf(field.key, slide)
            if (limit != null && field.text.length > limit) {
                Text(
                    LocalPresentationStrings.textTooLong(field.text.length, limit),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (slide.status != Slide.Status.PENDING && library.missingKeys(slide).isNotEmpty()) {
            TextButton(onClick = { library.addText(id, slide.id) }, enabled = !isRewriting) {
                Icon(WrIcons.add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(LocalPresentationStrings.addText())
            }
        }
        SlideImageEditor(controller, id, slide)
    }
}

@Composable
private fun SlideMenu(
    library: LocalPresentations,
    id: String,
    slide: Slide,
    index: Int,
    count: Int,
    canAsk: Boolean,
    isRewriting: Boolean,
    onWish: (Wish) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }

    @Composable
    fun Item(text: String, enabled: Boolean, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(text) },
        enabled = enabled,
        onClick = {
            isOpen = false
            onClick()
        },
    )

    Box {
        IconButton(onClick = { isOpen = true }, modifier = Modifier.size(32.dp).testTag("$TAG.${slide.id}.menu")) {
            Icon(WrIcons.moreHoriz, LocalPresentationStrings.slideOptions(), modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            Item(LocalPresentationStrings.moveUp(), enabled = index > 0) { library.moveSlide(id, slide.id, -1) }
            Item(LocalPresentationStrings.moveDown(), enabled = index < count - 1) { library.moveSlide(id, slide.id, 1) }
            HorizontalDivider()
            Item(LocalPresentationStrings.addSlideAfter(), enabled = canAsk && count < LocalPresentations.MAX_SLIDES) {
                onWish(Wish.AddAfter(slide.id))
            }
            Item(
                LocalPresentationStrings.rewrite(),
                enabled = canAsk && !isRewriting && slide.status != Slide.Status.PENDING,
            ) { onWish(Wish.Rewrite(slide.id)) }
            HorizontalDivider()
            Item(LocalPresentationStrings.deleteSlide(), enabled = count > 1) { library.removeSlide(id, slide.id) }
        }
    }
}

@Composable
private fun SlideImageEditor(controller: LocalPresentationsController, id: String, slide: Slide) {
    val library = controller.library
    val image = slide.image

    fun choose() {
        chooseImage()?.let { controller.setImage(id, slide.id, it) }
    }

    if (image == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = ::choose, modifier = Modifier.testTag("$TAG.${slide.id}.addImage")) {
                Text(LocalPresentationStrings.imageAdd())
            }
            TextButton(
                onClick = {
                    val copied = copiedImage()
                    if (copied == null) controller.tell(Problem.NOTHING_TO_PASTE) else controller.setImage(id, slide.id, copied)
                }
            ) { Text(LocalPresentationStrings.imagePaste()) }
            Text(
                LocalPresentationStrings.imageDrop(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val picture by produceState<ImageBitmap?>(null, image.name) {
        value = library.image(id, image.name)?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.width(120.dp).height(80.dp).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.background)
        ) {
            picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TypedField(
                value = image.alt,
                onChange = { library.setImageDescription(id, slide.id, it) },
                label = LocalPresentationStrings.imageDescribe(),
                hint = LocalPresentationStrings.imageDescribeHint(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SlideImage.Place.entries.forEach { place ->
                    FilterChip(
                        selected = image.place == place,
                        onClick = { library.setImagePlace(id, slide.id, place) },
                        label = {
                            Text(
                                when (place) {
                                    SlideImage.Place.SIDE -> LocalPresentationStrings.imageSide()
                                    SlideImage.Place.BACKGROUND -> LocalPresentationStrings.imageBackground()
                                }
                            )
                        },
                    )
                }
            }
            Row {
                TextButton(onClick = ::choose) { Text(LocalPresentationStrings.imageReplace()) }
                TextButton(onClick = { library.removeImage(id, slide.id) }) {
                    Text(LocalPresentationStrings.imageRemove(), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun WishDialog(wish: Wish, onDismiss: () -> Unit, onAsk: (String) -> Unit) {
    var words by remember(wish) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (wish is Wish.Rewrite) LocalPresentationStrings.rewriteTitle() else LocalPresentationStrings.addSlide())
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = words,
                    onValueChange = { words = it },
                    label = { Text(LocalPresentationStrings.wish()) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("$TAG.wish"),
                )
                Text(LocalPresentationStrings.wishHint(), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { onAsk(words) }, modifier = Modifier.testTag("$TAG.write")) { Text(LocalPresentationStrings.write()) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(WrStrings.cancel()) } },
    )
}

@Composable
private fun EditorCard(modifier: Modifier = Modifier, isHighlighted: Boolean = false, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isHighlighted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

/**
 * A text field that shows what is typed at once and follows [value] when something else changes it
 * (undoing, the model): waiting for [value] to come back would lose the cursor in fast typing.
 */
@Composable
private fun TypedField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    hint: String? = null,
) {
    var shown by remember { mutableStateOf(value) }
    var sent by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value != sent) {
            shown = value
            sent = value
        }
    }
    OutlinedTextField(
        value = shown,
        onValueChange = { text ->
            val kept = text.take(LocalPresentations.MAX_TEXT_LENGTH)
            shown = kept
            sent = kept
            onChange(kept)
        },
        label = { Text(label) },
        placeholder = hint?.let { { Text(it) } },
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
    )
}

private val REPEATED = Regex("([a-z]+)(\\d+)([A-Z][a-z]+)?")

/** The name of a text: `title`, `point2`, `step1Label`. */
@Composable
private fun labelOf(key: String): String {
    val match = REPEATED.matchEntire(key)
    val number = match?.groupValues?.get(2)?.toIntOrNull()
    if (match == null || number == null) {
        return when (key) {
            "title" -> LocalPresentationStrings.editTitle()
            "subtitle" -> LocalPresentationStrings.subtitle()
            "text" -> LocalPresentationStrings.text()
            "number" -> LocalPresentationStrings.number()
            "quote" -> LocalPresentationStrings.quote()
            "author" -> LocalPresentationStrings.author()
            else -> key.replaceFirstChar(Char::uppercase)
        }
    }
    return when (match.groupValues[1] + match.groupValues[3]) {
        "point" -> LocalPresentationStrings.point(number)
        "stepLabel" -> LocalPresentationStrings.stepName(number)
        "stepText" -> LocalPresentationStrings.stepText(number)
        "cardLabel" -> LocalPresentationStrings.cardName(number)
        "cardText" -> LocalPresentationStrings.cardText(number)
        "sideLabel" -> LocalPresentationStrings.sideName(number)
        "sideText" -> LocalPresentationStrings.sideText(number)
        else -> key.replaceFirstChar(Char::uppercase)
    }
}
