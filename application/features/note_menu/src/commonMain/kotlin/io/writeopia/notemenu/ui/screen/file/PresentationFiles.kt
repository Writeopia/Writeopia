package io.writeopia.notemenu.ui.screen.file

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// The files of the presentations made on this computer: only the desktop has them, the others do nothing.

/** Asks for an image file; null when cancelled. */
expect fun chooseImage(): ByteArray?

/** The image copied to the clipboard, or the image file; null when there is none. */
expect fun copiedImage(): ByteArray?

/** Asks where to save [html], suggesting [name]. */
expect suspend fun saveHtml(name: String, html: String)

/** Takes an image file dropped here. */
@Composable
expect fun Modifier.imageDropTarget(onHover: (Boolean) -> Unit, onDrop: (ByteArray) -> Unit): Modifier
