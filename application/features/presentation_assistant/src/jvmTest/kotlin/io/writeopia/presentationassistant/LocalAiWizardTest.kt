package io.writeopia.presentationassistant

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import io.writeopia.ai.structured.StructuredAi
import io.writeopia.ai.structured.StructuredRequest
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.localpresentations.Deck
import io.writeopia.localpresentations.DeckViewer
import io.writeopia.localpresentations.LocalPresentation
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.PresentationStore
import io.writeopia.localpresentations.SlideCatalog
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.InterviewTurn
import io.writeopia.app.dto.ai.InterviewAnswer
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalTestApi::class)
class LocalAiWizardTest {

    private val defaultLocale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(defaultLocale)

    /** Answers what the prompt of the presentation module asks, by the shape it wants. */
    private class Model : StructuredAi {
        override suspend fun prewarm() = Unit

        override suspend fun generate(request: StructuredRequest): String {
            val schema = request.shape.schema()
            return when {
                "\"asked\"" in schema -> """{"words":"","asked":"no","slides":0}"""
                "\"cover\"" in schema ->
                    """{"language":"en","title":"Bread","theme":"paper","cover":{"layout":"cover","title":"Bread at home"},""" +
                        """"slides":[{"layout":"statement","title":"It is easy"},{"layout":"statement","title":"It is cheap"}],""" +
                        """"closing":{"layout":"closing","title":"Bake today"}}"""

                "\"subtitle\"" in schema -> """{"subtitle":"Four ingredients"}"""
                "\"point\"" in schema -> """{"point":["Flour","Water","Salt"]}"""
                else -> """{"text":"Flour and water"}"""
            }
        }
    }

    private class Store : PresentationStore {
        override suspend fun all() = emptyList<LocalPresentation>()

        override suspend fun save(presentation: LocalPresentation) = Unit

        override suspend fun delete(id: String) = Unit

        override suspend fun saveImage(id: String, image: ByteArray) = "image.png"

        override suspend fun image(id: String, name: String): ByteArray? = null
    }

    /** A browser that shows what it is asked to at once. */
    private class Browser : DeckViewer {
        private lateinit var decks: DeckViewer.Decks

        override fun connect(decks: DeckViewer.Decks) {
            this.decks = decks
        }

        override suspend fun url(id: String) = "http://here/$id"

        override fun openInBrowser(url: String) = decks.onShown(url.substringAfterLast("/"))

        override suspend fun export(deck: Deck, image: suspend (name: String) -> ByteArray?) = deck.title
    }

    private val catalog = SlideCatalog.parse(
        checkNotNull(LocalPresentations::class.java.getResource("/writeopia-slides/catalog.json")).readText()
    )

    private fun library(ai: StructuredAi? = Model()) = LocalPresentations(
        store = Store(),
        viewer = Browser(),
        catalog = catalog,
        localAi = { ai },
        preferredLanguages = { listOf("en") },
        tasks = AiTaskManager(Dispatchers.Default),
        scope = CoroutineScope(Dispatchers.Default),
    )

    /** Asks one question, then concludes, and makes it at once. */
    private class Maker(override val ai: PresentationAi, private val limit: Int = 100) : PresentationMaker {
        override fun isTooLong(answer: String, isFirst: Boolean) = answer.length > limit

        override suspend fun next(answers: List<InterviewAnswer>): ResultData<InterviewTurn<PresentationBrief>> =
            ResultData.Complete(
                if (answers.size < 2) {
                    InterviewTurn.Question(InterviewQuestion("Who is it for?", listOf("Friends", "My team")))
                } else {
                    InterviewTurn.Conclusion(PresentationBrief("Bread", "How to bake"))
                }
            )

        override fun make(brief: PresentationBrief, answers: List<InterviewAnswer>) = object : PresentationMaker.Making {
            override val updates = flowOf(
                PresentationMaker.Update.Done(MadePresentation("p", brief.title, url = "", ai = ai, isOpen = true))
            )

            override fun stop() = Unit
        }

        override suspend fun linkOf(presentation: MadePresentation): String? = null
    }

    private fun ComposeUiTest.show(viewModel: PresentationAssistantViewModel) {
        setContent {
            CompositionLocalProvider(LocalPlatform provides PlatformType.DESKTOP) {
                WriteopiaTheme(darkTheme = false) { PresentationAssistantScreen(viewModel, onClose = {}) }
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
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(dir, "presentation-$name.png"))
    }

    @Test
    fun `the AI is picked before the first answer, and is a badge from then on`() = runComposeUiTest {
        var remembered: PresentationAi? = null
        val viewModel = PresentationAssistantViewModel(
            listOf(Maker(PresentationAi.CLOUD), Maker(PresentationAi.LOCAL)),
            remember = { remembered = it },
        )
        show(viewModel)

        onNodeWithTag("PresentationAssistant.ai.cloud").assertIsSelected()
        onNodeWithTag("PresentationAssistant.ai.local").performClick()
        settle()
        onNodeWithTag("PresentationAssistant.ai.local").assertIsSelected()
        assertEquals(PresentationAi.LOCAL, remembered)
        screenshot("6-choice")

        onNodeWithTag("PresentationAssistant.description").performTextInput("Bread")
        onNodeWithTag("PresentationAssistant.send").performClick()
        settle()
        onNodeWithTag("PresentationAssistant.ai.local").assertDoesNotExist()
        onNodeWithTag("PresentationAssistant.aiBadge").assertIsDisplayed()
        onNodeWithText("Local").assertIsDisplayed()
        screenshot("7-badge")

        viewModel.pick(PresentationAi.CLOUD)
        assertEquals(PresentationAi.LOCAL, viewModel.ai.value.selected, "it doesn't change in the middle")
    }

    @Test
    fun `an answer the AI can't take isn't sent`() = runComposeUiTest {
        show(PresentationAssistantViewModel(listOf(Maker(PresentationAi.LOCAL, limit = 10))))

        onNodeWithTag("PresentationAssistant.description").performTextInput("Longer than ten")
        settle()
        onNodeWithTag("PresentationAssistant.send").assertIsNotEnabled()
        screenshot("8-too-long")
        onNodeWithTag("PresentationAssistant.description").performTextReplacement("Short")
        settle()
        onNodeWithTag("PresentationAssistant.send").performClick()
        settle()
        onNodeWithText("Who is it for?").assertIsDisplayed()
    }

    @Test
    fun `without a model it says how to set one up`() = runComposeUiTest {
        show(PresentationAssistantViewModel(listOf(LocalPresentationMaker(library(ai = null), "root", { "w" }))))

        waitUntil { onAllNodes(hasTestTag("PresentationAssistant.setup")).fetchSemanticsNodes().isNotEmpty() }
        screenshot("9-setup")
    }

    @Test
    fun `the local maker is done when the browser shows the presentation`() = runBlocking<Unit> {
        val library = library()
        val maker = LocalPresentationMaker(library, "folder", { "w" })

        val making = maker.make(PresentationBrief("Bread", "How to bake"), listOf(InterviewAnswer("?", "Bread")))
        val done = withTimeout(20_000) { making.updates.first { it is PresentationMaker.Update.Done } }

        val made = assertIs<PresentationMaker.Update.Done>(done).presentation
        assertEquals("folder", library[made.id]?.info?.folderId)
        assertEquals("http://here/${made.id}", maker.linkOf(made))
    }

    @Test
    fun `one that fails before its slides says why, and is replaced when tried again`() = runBlocking<Unit> {
        val library = library(
            object : StructuredAi {
                override suspend fun generate(request: StructuredRequest) = "not JSON"

                override suspend fun prewarm() = Unit
            }
        )
        val maker = LocalPresentationMaker(library, "folder", { "w" })

        repeat(2) {
            val making = maker.make(PresentationBrief("Bread", "How to bake"), listOf(InterviewAnswer("?", "Bread")))
            withTimeout(20_000) { making.updates.first { it is PresentationMaker.Update.Failed } }
        }
        assertEquals(1, library.state.value.presentations.size)
    }
}
