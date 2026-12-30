package io.writeopia.notemenu.ui.screen.file

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

actual fun chooseImage(): ByteArray? = null

actual fun copiedImage(): ByteArray? = null

actual suspend fun saveHtml(name: String, html: String) = Unit

@Composable
actual fun Modifier.imageDropTarget(onHover: (Boolean) -> Unit, onDrop: (ByteArray) -> Unit): Modifier = this
