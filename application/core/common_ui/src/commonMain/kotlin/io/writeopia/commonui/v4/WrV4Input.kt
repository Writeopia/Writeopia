package io.writeopia.commonui.v4

import androidx.compose.runtime.staticCompositionLocalOf

/** How the person reaches the v4 screens: a finger, or a mouse and a keyboard. */
enum class WrV4Input {
    /** Android and iOS: a hold previews, the way back is the top app bar's arrow. */
    TOUCH,

    /**
     * Desktop and web: the pointer over a card previews it, like the Mac app, and the way back is
     * a labelled link at the top of the window.
     */
    POINTER
}

/**
 * Provided by the desktop and web apps as [WrV4Input.POINTER]. Touch by default, so the mobile
 * app and the tests need nothing.
 */
val LocalWrV4Input = staticCompositionLocalOf { WrV4Input.TOUCH }
