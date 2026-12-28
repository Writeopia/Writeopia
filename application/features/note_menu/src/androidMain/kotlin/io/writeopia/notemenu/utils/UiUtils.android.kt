package io.writeopia.notemenu.utils

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

actual fun minimalNoteCardWidth(): Dp = MOBILE_NOTE_WIDTH.dp

/** Whether the rows of the add menu draw their icons in the accent color (not on Android). */
actual fun addMenuIconsInAccent(): Boolean = false
