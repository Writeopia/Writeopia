package io.writeopia.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WriteopiaPaletteTest {

    @Test
    fun `white text that is hard to read on a bright accent turns black`() {
        // Dark mode draws the orange accent's light color, with the white text of the theme.
        val palette = writeopiaPalette(darkTheme = true, bgApp = Color.Black, accent = Color(0xFFFF9800), onAccent = Color.White)

        assertEquals(Color.Black, palette.textOnAccent)
        assertTrue(contrastRatio(palette.textOnAccent, palette.accent) >= 4.5F)
    }

    @Test
    fun `the theme's text on the accent stays when it reads well`() {
        val palette = writeopiaPalette(darkTheme = false, bgApp = Color.White, accent = Color(0xFF662D91), onAccent = Color.White)

        assertEquals(Color.White, palette.textOnAccent)
    }
}
