package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal actual fun Modifier.imageFileDrop(onHover: (Boolean) -> Unit, onDrop: (path: String) -> Unit): Modifier = this
