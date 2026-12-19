package io.writeopia.workspaceassistant

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import io.writeopia.app.dto.ai.DocumentTemplate
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.WorkspaceInterviewResponse
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class WorkspaceAssistantScreenTest {

    private val sent = mutableListOf<List<InterviewAnswer>>()
    private var exit: WorkspaceAssistantExit? = null

    private fun viewModel(vararg responses: WorkspaceInterviewResponse): WorkspaceAssistantViewModel {
        val queue = ArrayDeque(responses.toList())
        return WorkspaceAssistantViewModel(
            repository = WorkspaceInterviewRepository(InMemoryWorkspaceInterviewDao()),
            api = object : WorkspaceInterviewApi {
                override suspend fun next(answers: List<InterviewAnswer>, languages: List<String>) =
                    queue.removeFirstOrNull().also { sent += answers }?.let { ResultData.Complete(it) } ?: ResultData.Error()

                override suspend fun create(name: String, structure: WorkspaceStructure): ResultData<String> =
                    ResultData.Complete("ws")
            },
            userId = { "user" },
            createWorkspace = { _, _ -> ResultData.Complete(Unit) },
            languageTags = { listOf("en") },
            now = { 0L },
        )
    }

    private fun ComposeUiTest.show(viewModel: WorkspaceAssistantViewModel, platform: PlatformType = PlatformType.DESKTOP) {
        setContent {
            CompositionLocalProvider(LocalPlatform provides platform) {
                WriteopiaTheme(darkTheme = false) {
                    WorkspaceAssistantScreen(viewModel = viewModel, onClose = {}, onExit = { exit = it })
                }
            }
        }
    }

    /** Past the typing of the assistant's line, which takes about 20 ms a character. */
    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
    }

    /** Saves what is on screen when `-Dwr.screenshots=<dir>` is set, to look at by eye. */
    private fun ComposeUiTest.screenshot(name: String) {
        val dir = System.getProperty("wr.screenshots") ?: return
        File(dir).mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "$name.png"))
    }

    @Test
    fun `the whole interview, from the greeting to the workspace`() = runComposeUiTest {
        show(
            viewModel(
                WorkspaceInterviewResponse(question = "Who will use this workspace?", options = listOf("Just me", "My team")),
                WorkspaceInterviewResponse(
                    structure = WorkspaceStructure(
                        folders = listOf(
                            FolderTemplate(
                                "Projects",
                                folders = listOf(FolderTemplate("Archive")),
                                documents = listOf(DocumentTemplate("Project brief")),
                            ),
                            FolderTemplate("Meetings", documents = listOf(DocumentTemplate("Meeting notes"))),
                            FolderTemplate("Team"),
                        )
                    ),
                    workspaceName = "Team projects"
                )
            )
        )
        settle()

        onNodeWithText("Hi, let's create your workspace").assertIsDisplayed()
        screenshot("1-welcome")
        onNodeWithTag("WorkspaceAssistant.create").performClick()
        settle()

        onNodeWithText("What are you using Writeopia for?").assertIsDisplayed()
        screenshot("2-first-question")
        onNodeWithTag("WorkspaceAssistant.option.0").performClick()
        settle()

        onNodeWithText("Who will use this workspace?").assertIsDisplayed()
        onNodeWithTag("WorkspaceAssistant.describe").performClick()
        settle()
        onNodeWithTag("WorkspaceAssistant.description").performTextInput("Me and two friends from school")
        screenshot("3-free-text")
        onNodeWithTag("WorkspaceAssistant.send").performClick()
        settle()

        onNodeWithText("Here's the workspace I'd create").assertIsDisplayed()
        onNodeWithText("Project brief").assertIsDisplayed()
        onNodeWithText("Tutorials").assertIsDisplayed()
        screenshot("4-proposal")

        // Removing a folder takes its subfolders and templates with it; Tutorials can't be removed.
        // Hidden until hovered, but reachable with the keyboard: focus shows it too.
        onNodeWithTag("WorkspaceAssistant.remove.1").performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithTag("WorkspaceAssistant.remove.1").assertIsFocused()
        onNodeWithText("Projects").performMouseInput { moveTo(center) }
        settle()
        screenshot("4b-hover")
        onNodeWithTag("WorkspaceAssistant.remove.0").performClick()
        settle()
        onNodeWithText("Project brief").assertDoesNotExist()
        onNodeWithText("Archive").assertDoesNotExist()
        onNodeWithText("Meetings").assertIsDisplayed()
        onNodeWithText("Tutorials").assertIsDisplayed()
        screenshot("5-folder-removed")

        // A template goes on its own, leaving its folder.
        onNodeWithText("Meeting notes").performMouseInput { moveTo(center) }
        settle()
        onNodeWithTag("WorkspaceAssistant.removeDocument.0.0").performClick()
        settle()
        onNodeWithText("Meeting notes").assertDoesNotExist()
        onNodeWithText("Meetings").assertIsDisplayed()
        screenshot("5b-document-removed")
        assertEquals("Me and two friends from school", sent.last().last().answer)

        onNodeWithTag("WorkspaceAssistant.createWorkspace").performClick()
        waitForIdle()
        assertEquals(WorkspaceAssistantExit.CREATED, exit)
    }

    @Test
    fun `skipping leaves at once`() = runComposeUiTest {
        show(viewModel(), PlatformType.MOBILE_PORTRAIT)
        settle()

        screenshot("5-welcome-mobile")
        onNodeWithTag("WorkspaceAssistant.skip").performClick()
        waitForIdle()

        assertEquals(WorkspaceAssistantExit.SKIPPED, exit)
    }

    @Test
    fun `a failure offers to try again`() = runComposeUiTest {
        show(viewModel())
        settle()

        onNodeWithTag("WorkspaceAssistant.create").performClick()
        settle()
        onNodeWithTag("WorkspaceAssistant.option.2").performClick()
        settle()

        onNodeWithText("Try again").assertIsDisplayed()
        screenshot("6-failed")
    }
}
