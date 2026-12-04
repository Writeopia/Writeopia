package io.writeopia.commonui.v4

import androidx.compose.runtime.Composable

/**
 * While in composition, the system bars (Android's status and navigation bars) draw their icons
 * for a dark background when [darkBackground] is true, for a light one otherwise; the earlier
 * look comes back when it leaves. Nothing on the other platforms.
 */
@Composable
expect fun WrV4SystemBars(darkBackground: Boolean)
