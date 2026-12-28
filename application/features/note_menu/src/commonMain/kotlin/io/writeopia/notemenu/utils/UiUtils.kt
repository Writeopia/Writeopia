package io.writeopia.notemenu.utils

import androidx.compose.ui.unit.Dp

expect fun minimalNoteCardWidth(): Dp

const val DESKTOP_NOTE_WIDTH = 220
const val MOBILE_NOTE_WIDTH = 150

/** Whether the rows of the add menu draw their icons in the accent color (not on Android). */
expect fun addMenuIconsInAccent(): Boolean
