package io.writeopia.presentationassistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.runtime.CompositionLocalProvider
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import io.writeopia.localpresentations.DesktopPresentations
import io.writeopia.localpresentations.PresentationRequest
import io.writeopia.structured.LocalAiUnreachableException
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.structured.StructuredAi
import io.writeopia.structured.StructuredRequest
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The assistant with the local AI: the real library, with a model that answers in order. */
@OptIn(ExperimentalTestApi::class)
class LocalPresentationAssistantTest {
    private val folder = Files.createTempDirectory("assistant-presentations").toFile()
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val opened = mutableListOf<String>()
    private var model: StructuredAi? = null
    private val desktop = DesktopPresentations(folder, AiTaskManager(scope = work), { model }, { opened.add(it) }, port = 0)
    private val library = desktop.forWorkspace("w1")
    private val defaultLocale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun cleanUp() = runBlocking {
        Locale.setDefault(defaultLocale)
        // Slides may still be written, which would start the server again.
        work.coroutineContext.job.cancelAndJoin()
        desktop.stop()
        folder.deleteRecursively()
        Unit
    }

    private fun viewModel(isOnline: Boolean, prefersLocal: Boolean = true, workspace: String = "w1") = PresentationAssistantViewModel(
        api = { _, _ -> error("the cloud is not asked") },
        currentWorkspace = { workspace },
        startJob = { _, _, _ -> error("the cloud is not asked") },
        follower = object : PresentationJobFollower {
            override fun follow(workspaceId: String, jobId: String, description: String): Flow<PresentationJobUpdate> = emptyFlow()

            override fun cancel(workspaceId: String, jobId: String) = Unit
        },
        languageTags = { listOf("en") },
        localPresentations = { desktop.forWorkspace(it) },
        isCloudReady = { isOnline },
        prefersLocal = { prefersLocal },
        folderId = "talks",
    )

    private fun ComposeUiTest.show(viewModel: PresentationAssistantViewModel) {
        setContent {
            CompositionLocalProvider(LocalPlatform provides PlatformType.DESKTOP) {
                WriteopiaTheme(darkTheme = false) {
                    Box(Modifier.fillMaxSize()) { PresentationAssistantScreen(viewModel = viewModel, onClose = {}) }
                }
            }
        }
        settle()
    }

    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
    }

    private fun ComposeUiTest.screenshot(name: String) {
        val dir = System.getProperty("wr.screenshots") ?: return
        File(dir).mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "local-presentation-$name.png"))
    }

    private val question = """{"audienceKnown":"no","goalKnown":"yes","pointsKnown":"yes","next":"ask",""" +
        """"question":"Who is it for?","options":["Parents","Pupils"]}"""
    private val enough = """{"audienceKnown":"yes","goalKnown":"yes","pointsKnown":"yes","next":"create","question":"","options":[]}"""
    private val understood = """{"title":"The garden","brief":"Four slides for the parents."}"""

    @Test
    fun `the interview and the presentation stay on this computer`() = runComposeUiTest {
        model = FakeModel(question, enough, understood, *GARDEN)
        val viewModel = viewModel(isOnline = true)
        show(viewModel)
        onNodeWithTag("PresentationAssistant.ai.local").assertIsSelected()
        screenshot("choice")

        onNodeWithTag("PresentationAssistant.description").performTextInput("A garden at school")
        onNodeWithTag("PresentationAssistant.send").performClick()
        waitUntil(timeoutMillis = 10_000) { (viewModel.state.value as? PresentationAssistantUiState.Asking)?.number == 2 }
        settle()
        onNodeWithTag("PresentationAssistant.ai.cloud").assertDoesNotExist()
        onNodeWithText("Parents").performClick()
        waitUntil(timeoutMillis = 10_000) { viewModel.state.value is PresentationAssistantUiState.Ready }

        viewModel.create("The garden", "Four slides for the parents, with the plan.")
        waitUntil(timeoutMillis = 20_000) { viewModel.state.value is PresentationAssistantUiState.Done }
        settle()
        screenshot("done")
        onNodeWithText("Your presentation is on this computer").assertExists()

        val made = library.presentations.value.single()
        assertEquals("talks", made.info.folderId)
        assertEquals("The garden", made.info.request.title)
        assertTrue(made.info.request.isBriefChanged)
        waitUntil(timeoutMillis = 20_000) { opened.isNotEmpty() }
        assertEquals(1, opened.size, "only the library opens it")
    }

    @Test
    fun `the private space has only the local AI, and says how to set it up`() = runComposeUiTest {
        val viewModel = viewModel(isOnline = false)
        show(viewModel)
        assertEquals(listOf(PresentationAi.LOCAL), viewModel.aiChoice.value?.options)
        onNodeWithTag("PresentationAssistant.setup").assertExists()
        screenshot("setup")

        viewModel.answer("A garden at school")
        assertIs<PresentationAssistantUiState.Asking>(viewModel.state.value)
    }

    @Test
    fun `the private space refuses an AI on another computer, and says why`() = runComposeUiTest {
        model = FakeModel(question, otherComputer = "10.0.0.7")
        val viewModel = viewModel(isOnline = false, workspace = Workspace.disconnectedWorkspace().id)
        show(viewModel)
        onNodeWithTag("PresentationAssistant.setup").assertExists()
        onNodeWithText("10.0.0.7", substring = true).assertExists()
        screenshot("refused")
        viewModel.answer("A garden at school")
        assertEquals(1, assertIs<PresentationAssistantUiState.Asking>(viewModel.state.value).number)
    }

    @Test
    fun `online an AI on another computer is told`() = runComposeUiTest {
        model = FakeModel(question, otherComputer = "10.0.0.7")
        show(viewModel(isOnline = true))
        onNodeWithTag("PresentationAssistant.otherComputer").assertExists()
        onNodeWithTag("PresentationAssistant.description").assertExists()
        screenshot("other-computer")
        onNodeWithTag("PresentationAssistant.ai.cloud").performClick()
        settle()
        onNodeWithTag("PresentationAssistant.otherComputer").assertDoesNotExist()
    }

    @Test
    fun `online the cloud is picked until the local AI is set up`() = runComposeUiTest {
        val viewModel = viewModel(isOnline = true)
        show(viewModel)
        assertEquals(PresentationAi.CLOUD, viewModel.aiChoice.value?.selected)
        onNodeWithTag("PresentationAssistant.ai.local").performClick()
        settle()
        onNodeWithTag("PresentationAssistant.setup").assertExists()
    }

    @Test
    fun `what was typed stays when the AI is changed`() = runComposeUiTest {
        show(viewModel(isOnline = true))
        onNodeWithTag("PresentationAssistant.description").performTextInput("A garden at school")
        onNodeWithTag("PresentationAssistant.ai.local").performClick()
        settle()
        onNodeWithTag("PresentationAssistant.setup").assertExists()
        onNodeWithTag("PresentationAssistant.ai.cloud").performClick()
        settle()
        onNodeWithText("A garden at school").assertExists()
    }

    @Test
    fun `a sent answer is not in the next question, nor after starting over`() = runComposeUiTest {
        model = FakeModel(question)
        val viewModel = viewModel(isOnline = true)
        show(viewModel)
        onNodeWithTag("PresentationAssistant.description").performTextInput("A garden at school")
        // Until the text is drawn, there is nothing to send.
        waitForIdle()
        onNodeWithTag("PresentationAssistant.send").performClick()
        waitUntil(timeoutMillis = 10_000) { (viewModel.state.value as? PresentationAssistantUiState.Asking)?.number == 2 }
        settle()
        onNodeWithText("Parents").assertExists()
        onNodeWithTag("PresentationAssistant.description").assertDoesNotExist()
        onNodeWithText("Parents").performClick()
        // The model has no more answers.
        waitUntil(timeoutMillis = 10_000) { viewModel.state.value is PresentationAssistantUiState.Failed }
        settle()
        onNodeWithText("Start over").performClick()
        settle()
        onNodeWithTag("PresentationAssistant.description").assertExists()
        onNodeWithText("A garden at school").assertDoesNotExist()
    }

    @Test
    fun `the interview does not wait for the local model to load`() = runComposeUiTest {
        val answers = FakeModel(question)
        model = object : StructuredAi by answers {
            override suspend fun prewarm() = awaitCancellation()
        }
        val viewModel = viewModel(isOnline = true)
        show(viewModel)
        viewModel.answer("A garden at school")
        waitUntil(timeoutMillis = 10_000) { (viewModel.state.value as? PresentationAssistantUiState.Asking)?.number == 2 }
    }

    @Test
    fun `a text too long for the local AI can't be sent`() = runComposeUiTest {
        model = FakeModel()
        show(viewModel(isOnline = false))
        val field = onNodeWithTag("PresentationAssistant.description")
        field.performTextReplacement("a".repeat(PresentationRequest.MAX_SOURCE_SIZE))
        settle()
        onNodeWithText("This text is too long. Shorten it.").assertDoesNotExist()
        field.performTextReplacement("a".repeat(PresentationRequest.MAX_SOURCE_SIZE + 1))
        settle()
        onNodeWithText("This text is too long. Shorten it.").assertExists()
        onNodeWithTag("PresentationAssistant.send").assertIsNotEnabled()
    }

    @Test
    fun `a presentation that got no slides is replaced when tried again`() = runComposeUiTest {
        model = FakeModel(enough, understood)
        val viewModel = viewModel(isOnline = false)
        show(viewModel)
        viewModel.answer("A garden at school")
        waitUntil(timeoutMillis = 10_000) { viewModel.state.value is PresentationAssistantUiState.Ready }
        viewModel.create("The garden", "Four slides.")
        waitUntil(timeoutMillis = 20_000) { viewModel.state.value is PresentationAssistantUiState.GenerationFailed }
        assertEquals(1, library.presentations.value.size)

        model = FakeModel(*GARDEN)
        viewModel.create("The garden", "Four slides.")
        waitUntil(timeoutMillis = 20_000) { viewModel.state.value is PresentationAssistantUiState.Done }
        assertEquals(1, library.presentations.value.size)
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
