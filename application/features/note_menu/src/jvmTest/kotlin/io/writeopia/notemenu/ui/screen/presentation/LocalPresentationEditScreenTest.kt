package io.writeopia.notemenu.ui.screen.presentation

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.localpresentations.DesktopPresentations
import io.writeopia.localpresentations.PresentationRequest
import io.writeopia.structured.LocalAiUnreachableException
import io.writeopia.structured.StructuredAi
import io.writeopia.structured.StructuredRequest
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalTestApi::class)
class LocalPresentationEditScreenTest {
    private val folder = Files.createTempDirectory("edit-presentations").toFile()
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var model: StructuredAi? = FakeModel(*GARDEN)
    private val desktop = DesktopPresentations(folder, AiTaskManager(scope = work, autoRemoveDelayMs = 50), { model }, { true }, port = 0)
    private val library = desktop.forWorkspace("w1")

    @AfterTest
    fun cleanUp() = runBlocking {
        // Slides may still be written, which would start the server again.
        work.coroutineContext.job.cancelAndJoin()
        desktop.stop()
        folder.deleteRecursively()
        Unit
    }

    private fun made(): String = runBlocking {
        val id = library.create(PresentationRequest(source = "A school garden", language = "en"))
        withTimeout(20.seconds) { library.activity(id).first { !it.isWorking } }
        id
    }

    private fun slides(id: String) = library[id]?.deck?.slides.orEmpty()

    private fun ComposeUiTest.show(id: String) = setContent {
        WriteopiaTheme(darkTheme = false) { LocalPresentationEditScreen(library, id, onClose = {}) }
    }

    private fun ComposeUiTest.screenshot(name: String) {
        val dir = System.getProperty("wr.screenshots") ?: return
        File(dir).mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "local-edit-$name.png"))
    }

    @Test
    fun `texts are changed as they are typed, and undone with the keyboard`() = runComposeUiTest {
        val id = made()
        show(id)
        screenshot("open")
        val title = hasSetTextAction() and hasText("A garden")
        onNode(title).performTextReplacement("Our garden")
        assertEquals("Our garden", slides(id)[0].fields.first { it.key == "title" }.text)

        onNode(hasSetTextAction() and hasText("Our garden")).performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) }
        }
        waitForIdle()
        onNode(title).assertExists()
        assertEquals("A garden", slides(id)[0].fields.first { it.key == "title" }.text)
    }

    @Test
    fun `changes that could not be saved are not called saved`() = runComposeUiTest {
        val id = made()
        show(id)
        onNodeWithText("Changes are saved", substring = true).assertExists()
        // A file where the folder was: nothing can be written there.
        val place = folder.resolve("w1/$id")
        place.deleteRecursively()
        place.writeText("")
        onNode(hasSetTextAction() and hasText("A garden")).performTextReplacement("Our garden")
        waitForIdle()
        onNodeWithTag("localPresentation.unsaved").assertExists()
        onNodeWithText("Changes are saved", substring = true).assertDoesNotExist()

        place.delete()
        onNode(hasSetTextAction() and hasText("Our garden")).performTextReplacement("A new garden")
        waitForIdle()
        onNodeWithTag("localPresentation.unsaved").assertDoesNotExist()
        onNodeWithText("Changes are saved", substring = true).assertExists()
    }

    @Test
    fun `a text undone before it was drawn goes back in its field`() = runComposeUiTest {
        val id = made()
        show(id)
        waitForIdle()
        val title = hasSetTextAction() and hasText("A garden")
        mainClock.autoAdvance = false
        onNode(title).performTextReplacement("Our garden")
        onNode(hasSetTextAction() and (hasText("Our garden") or hasText("A garden"))).performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) }
        }
        mainClock.autoAdvance = true
        waitForIdle()
        onNode(title).assertExists()
        assertEquals("A garden", slides(id)[0].fields.first { it.key == "title" }.text)
    }

    @Test
    fun `slides are moved, deleted and rewritten from their menu`() = runComposeUiTest {
        val id = made()
        show(id)
        val (first, second) = slides(id).map { it.id }
        onNodeWithTag("localPresentation.options.1").performClick()
        onNodeWithText("Move up").assertIsNotEnabled()
        onNodeWithText("Move down").performClick()
        assertEquals(listOf(second, first), slides(id).take(2).map { it.id })

        onNodeWithTag("localPresentation.options.1").performClick()
        onNodeWithText("Delete slide").performClick()
        assertEquals(3, slides(id).size)

        // Nobody answers: the slide stays, and the screen says why.
        model = FakeModel()
        onNodeWithTag("localPresentation.options.1").performClick()
        onNodeWithText("Rewrite with AI…").performClick()
        onNodeWithTag("localPresentation.wish").performTextInput("Shorter")
        onNodeWithText("Write").performClick()
        waitUntil(timeoutMillis = 10_000) { runBlocking { library.activity(id).first() }.editFailure != null }
        waitForIdle()
        onNodeWithText("OK").performClick()
        waitForIdle()
        onNodeWithText("Something went wrong").assertDoesNotExist()
        assertEquals(3, slides(id).size)
    }

    @Test
    fun `the menu shows how it goes until there are slides`() {
        model = null
        val id = made()
        runComposeUiTest {
            lateinit var menu: LocalPresentationsMenuState
            setContent {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                menu = androidx.compose.runtime.remember { LocalPresentationsMenuState(library, scope) }
                WriteopiaTheme(darkTheme = false) { LocalPresentationsHost(menu) }
            }
            waitForIdle()
            assertTrue(menu.showProgress(id))
            waitForIdle()
            model = FakeModel(*GARDEN)
            onNodeWithText("Try again").performClick()
            waitUntil(timeoutMillis = 20_000) { library[id]?.deck != null }
            waitForIdle()
            onNodeWithTag("localPresentation.waiting").assertDoesNotExist()
            assertEquals(false, menu.showProgress(id), "it opens in the browser now")
        }
    }

    @Test
    fun `fields have readable names`() {
        assertEquals("Title", localFieldLabel("title"))
        assertEquals("Point 2", localFieldLabel("point2"))
        assertEquals("Step 1: name", localFieldLabel("step1Label"))
        assertEquals("Step 1: text", localFieldLabel("step1Text"))
    }
}

/** Answers in order, as a small model would. */
private class FakeModel(vararg answers: String, override val otherComputer: String? = null) : StructuredAi {
    private val answers = ArrayDeque(answers.toList())

    override suspend fun generate(request: StructuredRequest): String =
        answers.removeFirstOrNull() ?: throw LocalAiUnreachableException(Exception("refused"))

    override suspend fun prewarm() = Unit
}

private val GARDEN = arrayOf(
    """{"slides":"none"}""",
    """{"language":"en","title":"Garden","theme":"mono","cover":{"layout":"cover","title":"A garden"},""" +
        """"slides":[{"layout":"timeline","title":"The plan"},{"layout":"timeline","title":"The people"}],""" +
        """"closing":{"layout":"closing","title":"Go"}}""",
    """{"subtitle":"Now"}""",
    """{"step":[{"label":"One","text":"Dig"},{"label":"Two","text":"Sow"},{"label":"Three","text":"Water"}]}""",
    """{"point":["Ana","Rui","Bia"]}""",
    """{"text":"Now"}""",
)
