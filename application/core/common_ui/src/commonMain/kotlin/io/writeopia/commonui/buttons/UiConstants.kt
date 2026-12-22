package io.writeopia.commonui.buttons

// Side menu widths in dp (they were pixels: 500 and 550, which is what a density-2 screen showed).
const val SIDE_MENU_WIDTH_MOBILE = 250F
const val SIDE_MENU_WIDTH_DESKTOP = 275F

expect fun verticalPaddingCommonButton(): Int

expect fun sideMenuDefaultWidth(): Float
