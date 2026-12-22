package io.writeopia.presentationassistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.test.assertTrue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.app.dto.ai.PresentationInterviewResponse
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import java.io.File
import javax.imageio.ImageIO
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.jobs.PresentationJobFollower
import io.writeopia.core.presentations.jobs.PresentationJobUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PresentationAssistantScreenTest {

    private val sent = mutableListOf<List<InterviewAnswer>>()
    private val opened = mutableListOf<String>()
    private val made = mutableListOf<Pair<String, String>>()
    private val defaultLocale = Locale.getDefault()

    // The texts asserted are the English ones: the resources follow the default locale.
    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(defaultLocale)
    }

    private val closed = mutableListOf<Unit>()

    /** The job ends with [finish]: published by default; null keeps it working. */
    private class Follower(private val finish: PresentationJobUpdate?) : PresentationJobFollower {
        override fun follow(workspaceId: String, jobId: String, description: String): Flow<PresentationJobUpdate> =
            listOfNotNull(PresentationJobUpdate.Working("planning"), finish).let { flowOf(*it.toTypedArray()) }

        override fun cancel(workspaceId: String, jobId: String) = Unit
    }

    private fun viewModel(
        vararg responses: PresentationInterviewResponse,
        finish: PresentationJobUpdate? = PresentationJobUpdate.Done(
            WebPresentation(id = "p1", documentId = "", title = "Q3", url = "https://slides.test/p1", updatedAt = 0)
        ),
    ): PresentationAssistantViewModel {
        val queue = ArrayDeque(responses.toList())
        return PresentationAssistantViewModel(
            api = { answers, _ ->
                sent += answers
                queue.removeFirstOrNull()?.let { ResultData.Complete(it) } ?: ResultData.Error()
            },
            currentWorkspace = { "w1" },
            startJob = { _, title, brief ->
                made += title to brief
                ResultData.Complete(StartedJob("w1", "j1"))
            },
            follower = Follower(finish),
            languageTags = { listOf("en") },
            handOffScope = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private fun ComposeUiTest.show(
        viewModel: PresentationAssistantViewModel,
        platform: PlatformType = PlatformType.DESKTOP,
        size: DpSize? = null,
    ) {
        setContent {
            CompositionLocalProvider(
                LocalPlatform provides platform,
                LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) {
                        opened += uri
                    }
                },
            ) {
                WriteopiaTheme(darkTheme = false) {
                    Box(if (size != null) Modifier.size(size) else Modifier.fillMaxSize()) {
                        PresentationAssistantScreen(viewModel = viewModel, onClose = { closed += Unit })
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
    }

    /** Saves what is on screen when `-Dwr.screenshots=<dir>` is set, to look at by eye. */
    private fun ComposeUiTest.screenshot(name: String) {
        val dir = System.getProperty("wr.screenshots") ?: return
        File(dir).mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "presentation-$name.png"))
    }

    @Test
    fun `the explanation, a question, the brief and the presentation`() = runComposeUiTest {
        show(
            viewModel(
                PresentationInterviewResponse(question = "Who is it for?", options = listOf("My team", "The board")),
                PresentationInterviewResponse(title = "Q3 results", brief = "Eight slides on the Q3 results for the board."),
            )
        )
        settle()

        // The first question is answered in a text box: no options.
        onNodeWithText("How would you like your presentation? Explain it to me.").assertIsDisplayed()
        onNodeWithTag("PresentationAssistant.option.0").assertDoesNotExist()
        screenshot("1-explain")
        onNodeWithTag("PresentationAssistant.description").performTextInput("A talk about our Q3 results")
        onNodeWithTag("PresentationAssistant.send").performClick()
        settle()

        onNodeWithText("Who is it for?").assertIsDisplayed()
        screenshot("2-question")
        onNodeWithTag("PresentationAssistant.option.1").performClick()
        settle()

        onNodeWithText("Here is the presentation I will make").assertIsDisplayed()
        onNodeWithText("Eight slides on the Q3 results for the board.").assertIsDisplayed()
        screenshot("3-brief")
        onNodeWithTag("PresentationAssistant.create").performClick()
        settle()

        onNodeWithText("Your presentation is ready").assertIsDisplayed()
        screenshot("4-done")
        assertEquals(listOf("A talk about our Q3 results", "The board"), sent.last().map { it.answer })
        assertEquals("Q3 results" to "Eight slides on the Q3 results for the board.", made.single())
        assertEquals(listOf("https://slides.test/p1"), opened)
    }

    @Test
    fun `on a phone it is a screen of its own and the brief takes the height left`() = runComposeUiTest {
        show(
            viewModel(PresentationInterviewResponse(title = "Q3 results", brief = "Eight slides on the Q3 results.")),
            platform = PlatformType.MOBILE_PORTRAIT,
            size = DpSize(390.dp, 760.dp),
        )
        settle()
        onNodeWithTag("PresentationAssistant.description").performTextInput("A talk about our Q3 results")
        onNodeWithTag("PresentationAssistant.send").performClick()
        settle()

        // No card around it: the screen's own background reaches the edges.
        onNodeWithTag("PresentationAssistant.brief").assertIsDisplayed()
        val brief = onNodeWithTag("PresentationAssistant.brief").getUnclippedBoundsInRoot()
        screenshot("5-phone-brief")
        assertTrue(brief.height > 200.dp, "the brief grows to the height left, got ${brief.height}")
        assertTrue(390.dp - brief.width < 48.dp, "edge to edge, no card: ${brief.width}")
    }

    @Test
    fun `while it is made, Do in background leaves and the job goes on`() = runComposeUiTest {
        show(
            viewModel(
                PresentationInterviewResponse(title = "Q3 results", brief = "Eight slides on the Q3 results."),
                finish = null,
            )
        )
        settle()
        onNodeWithTag("PresentationAssistant.description").performTextInput("A talk about our Q3 results")
        onNodeWithTag("PresentationAssistant.send").performClick()
        settle()
        onNodeWithTag("PresentationAssistant.create").performClick()
        settle()

        onNodeWithText("Making your presentation").assertIsDisplayed()
        screenshot("6-generating")
        onNodeWithTag("PresentationAssistant.inBackground").performClick()

        assertEquals(1, closed.size)
    }
}
