package io.writeopia.notemenu.ui.screen.file

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** More than any photo: reading a file dropped by mistake would freeze the app. */
private const val MAX_FILE_SIZE = 100L * 1024 * 1024

actual fun chooseImage(): ByteArray? {
    val dialog = FileDialog(ComposeWindow(), "", FileDialog.LOAD).apply {
        isMultipleMode = false
        isVisible = true
    }
    return dialog.files.firstOrNull()?.readImage()
}

// A file copied in the file manager may also offer its icon as an image, so the file goes first.
actual fun copiedImage(): ByteArray? = runCatching {
    val copied = Toolkit.getDefaultToolkit().systemClipboard.getContents(null)
    copied?.file()?.let { return@runCatching it.readImage() }
    if (copied?.isDataFlavorSupported(DataFlavor.imageFlavor) != true) return@runCatching null
    (copied.getTransferData(DataFlavor.imageFlavor) as? Image)?.toPng()
}.getOrNull()

actual suspend fun saveHtml(name: String, html: String) {
    val file = withContext(Dispatchers.Main) {
        val dialog = FileDialog(ComposeWindow(), "", FileDialog.SAVE).apply {
            file = name.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) ' ' else it }.joinToString("").trim()
                .ifEmpty { "presentation" } + ".html"
            isVisible = true
        }
        dialog.file?.let { File(dialog.directory, it) }
    } ?: return
    withContext(Dispatchers.IO) { file.writeText(html) }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
actual fun Modifier.imageDropTarget(onHover: (Boolean) -> Unit, onDrop: (ByteArray) -> Unit): Modifier {
    val currentOnHover by rememberUpdatedState(onHover)
    val currentOnDrop by rememberUpdatedState(onDrop)
    val target = remember {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) = currentOnHover(true)

            override fun onExited(event: DragAndDropEvent) = currentOnHover(false)

            override fun onEnded(event: DragAndDropEvent) = currentOnHover(false)

            override fun onDrop(event: DragAndDropEvent): Boolean {
                val image = event.awtTransferable.file()?.readImage() ?: return false
                currentOnDrop(image)
                return true
            }
        }
    }
    return dragAndDropTarget(
        shouldStartDragAndDrop = { it.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor) },
        target = target,
    )
}

private fun Transferable.file(): File? = runCatching {
    if (!isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return@runCatching null
    (getTransferData(DataFlavor.javaFileListFlavor) as? List<*>)?.firstOrNull() as? File
}.getOrNull()

/** Empty when it can't be an image, which is then told as one that can't be read. */
private fun File.readImage(): ByteArray =
    runCatching { if (isFile && length() <= MAX_FILE_SIZE) readBytes() else null }.getOrNull() ?: ByteArray(0)

private fun Image.toPng(): ByteArray? {
    val width = getWidth(null)
    val height = getHeight(null)
    if (width <= 0 || height <= 0) return null
    val picture = this as? BufferedImage ?: BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).also { copy ->
        copy.createGraphics().apply {
            drawImage(this@toPng, 0, 0, null)
            dispose()
        }
    }
    return ByteArrayOutputStream().also { ImageIO.write(picture, "png", it) }.toByteArray()
}
