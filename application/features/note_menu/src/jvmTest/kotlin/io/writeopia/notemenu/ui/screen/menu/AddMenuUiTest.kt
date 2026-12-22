package io.writeopia.notemenu.ui.screen.menu

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import io.writeopia.commonui.BarsDim
import io.writeopia.commonui.LocalBarsDim
import io.writeopia.theme.WriteopiaTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalSharedTransitionApi::class)
class AddMenuUiTest {

    private val chosen = mutableListOf<String>()
    private val barsDim = BarsDim()
    private val defaultLocale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(defaultLocale)
    }

    /** Like the phone's screen: the button at the bottom end, the card over everything. */
    private fun ComposeUiTest.show(withPresentation: Boolean) {
        setContent {
            WriteopiaTheme(darkTheme = false) {
                CompositionLocalProvider(LocalBarsDim provides barsDim) {
                    val state = rememberAddMenuState()
                    Box(Modifier.size(390.dp, 760.dp)) {
                        SharedTransitionLayout(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
                                AddMenuButton(state = state)
                            }
                            AddMenuCard(
                                state = state,
                                newDocument = { chosen += "document" },
                                newFolder = { chosen += "folder" },
                                newPresentation = { chosen += "presentation" }.takeIf { withPresentation },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
    }

    /** Saves what is on screen when `-Dwr.screenshots=<dir>` is set, to look at by eye. */
    private fun ComposeUiTest.screenshot(name: String) {
        val dir = System.getProperty("wr.screenshots") ?: return
        File(dir).mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "add-menu-$name.png"))
    }

    @Test
    fun `the button grows into a card the width of the screen, where the button was`() = runComposeUiTest {
        show(withPresentation = true)
        settle()
        onNodeWithTag("AddMenu.card").assertDoesNotExist()
        val button = onNodeWithTag("addNote").getUnclippedBoundsInRoot()
        screenshot("1-button")

        onNodeWithTag("addNote").performClick()
        settle()

        val card = onNodeWithTag("AddMenu.card").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(390.dp - card.width <= 32.dp, "the card takes the width of the screen: ${card.width}")
        assertTrue((card.bottom - button.bottom).value in -1f..1f, "the card ends where the button was: ${card.bottom} vs ${button.bottom}")
        assertTrue(card.height > button.height)
        onNodeWithTag("AddMenu.document").assertIsDisplayed()
        onNodeWithTag("AddMenu.folder").assertIsDisplayed()
        onNodeWithTag("AddMenu.presentation").assertIsDisplayed()
        // Documents and presentations are content, folders organise them.
        onNodeWithText("Content").assertIsDisplayed()
        onNodeWithText("Organization").assertIsDisplayed()
        assertTrue(
            onNodeWithTag("AddMenu.presentation").getUnclippedBoundsInRoot().top <
                onNodeWithText("Organization").getUnclippedBoundsInRoot().top,
            "Presentation is under Content, above Organization",
        )
        onNodeWithTag("addNote").assertDoesNotExist()
        screenshot("2-card")
        // Nothing is made until an option is chosen.
        assertEquals(emptyList(), chosen)
    }

    @Test
    fun `an option makes its item and the card goes back to the button`() = runComposeUiTest {
        show(withPresentation = true)
        settle()

        onNodeWithTag("addNote").performClick()
        settle()
        onNodeWithTag("AddMenu.presentation").performClick()
        settle()

        assertEquals(listOf("presentation"), chosen)
        onNodeWithTag("AddMenu.card").assertDoesNotExist()
        onNodeWithTag("addNote").assertIsDisplayed()
    }

    @Test
    fun `a tap outside closes it without making anything`() = runComposeUiTest {
        show(withPresentation = true)
        settle()

        onNodeWithTag("addNote").performClick()
        settle()
        onNodeWithTag("AddMenu.scrim").performClick()
        settle()

        onNodeWithTag("AddMenu.card").assertDoesNotExist()
        onNodeWithTag("addNote").assertIsDisplayed()
        assertEquals(emptyList(), chosen)
    }

    @Test
    fun `without presentations (private space) only documents and folders are offered`() = runComposeUiTest {
        show(withPresentation = false)
        settle()

        onNodeWithTag("addNote").performClick()
        settle()

        onNodeWithTag("AddMenu.document").assertIsDisplayed()
        onNodeWithTag("AddMenu.folder").assertIsDisplayed()
        onNodeWithTag("AddMenu.presentation").assertDoesNotExist()
    }

    @Test
    fun `the bars of the app are dimmed with the screen and a tap on them closes the card`() = runComposeUiTest {
        show(withPresentation = true)
        settle()
        assertNull(barsDim.onTap)

        onNodeWithTag("addNote").performClick()
        settle()
        val onTap = assertNotNull(barsDim.onTap, "the navigation bar is dimmed while the card shows")

        runOnIdle { onTap() }
        settle()

        onNodeWithTag("AddMenu.card").assertDoesNotExist()
        assertNull(barsDim.onTap)
        assertEquals(emptyList(), chosen)
    }

    @Test
    fun framesForScreenshots() = runComposeUiTest {
        if (System.getProperty("wr.screenshots") == null) return@runComposeUiTest
        show(withPresentation = true)
        settle()
        mainClock.autoAdvance = false
        onNodeWithTag("addNote").performClick()
        listOf(16L, 48L, 110L).fold(0L) { at, t ->
            mainClock.advanceTimeBy(t - at)
            screenshot("frame-$t")
            t
        }
    }
}
