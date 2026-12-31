package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Takes a file dropped here, given its path; [onHover] says while one is over it. Only on the desktop. */
@Composable
internal expect fun Modifier.imageFileDrop(onHover: (Boolean) -> Unit, onDrop: (path: String) -> Unit): Modifier
