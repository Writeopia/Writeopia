package io.writeopia.localpresentations

import java.awt.Desktop
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import javax.imageio.ImageIO

internal fun openInBrowser(url: String): Boolean {
    val opened = runCatching {
        check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
        Desktop.getDesktop().browse(URI(url))
    }
    // Java only knows the browser of some Linux desktops.
    return opened.isSuccess || runCatching { ProcessBuilder("xdg-open", url).start() }.isSuccess
}

/** The image, or the image file, that was copied; null when it is something else. */
internal fun copiedImage(): ByteArray? {
    val clipboard = Toolkit.getDefaultToolkit().systemClipboard
    // A copied file may also offer its icon as an image, so the file goes first.
    if (clipboard.isDataFlavorAvailable(DataFlavor.javaFileListFlavor)) {
        val file = (clipboard.getData(DataFlavor.javaFileListFlavor) as? List<*>)?.firstOrNull() as? File
        return file?.readBytes()
    }
    if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return null
    val image = clipboard.getData(DataFlavor.imageFlavor) as? Image ?: return null
    val buffered = image as? BufferedImage
        ?: BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB).also { copy ->
            copy.createGraphics().apply {
                drawImage(image, 0, 0, null)
                dispose()
            }
        }
    return ByteArrayOutputStream().also { ImageIO.write(buffered, "png", it) }.toByteArray()
}
