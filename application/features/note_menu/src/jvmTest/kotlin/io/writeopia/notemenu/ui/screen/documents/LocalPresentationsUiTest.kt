package io.writeopia.notemenu.ui.screen.documents

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.writeopia.ai.structured.StructuredAi
import io.writeopia.ai.structured.StructuredRequest
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.localpresentations.Deck
import io.writeopia.localpresentations.DeckViewer
import io.writeopia.localpresentations.LocalPresentation
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.PresentationStore
import io.writeopia.localpresentations.SlideCatalog
import io.writeopia.common.utils.presentations.LocalPresentationState
import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.localpresentations.PresentationRequest
import io.writeopia.core.configuration.models.NotesArrangement
import io.writeopia.notemenu.ui.dto.NotesUi
import io.writeopia.notemenu.ui.screen.presentation.LocalPresentationEditor
import io.writeopia.notemenu.viewmodel.LocalPresentationAction
import io.writeopia.notemenu.viewmodel.LocalPresentationsController
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LocalPresentationsUiTest {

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

    /** A library with one presentation, written. */
    private fun written(): Pair<LocalPresentations, String> = runBlocking {
        val library = library()
        val id = library.create(PresentationRequest("Baking bread", "en"), "root", "w", Model())
        val local = withTimeout(20_000) { library.listen("w").first { it.singleOrNull()?.local?.isWorking == false } }.single().local
        assertEquals(LocalPresentationState.READY, local, "${library.state.value.failures} ${library[id]?.deck}")
        library to id
    }

    private fun ComposeUiTest.showOnDesktop(content: @Composable () -> Unit) = setContent {
        CompositionLocalProvider(LocalPlatform provides PlatformType.DESKTOP, content = content)
    }

    private fun ComposeUiTest.screenshot(name: String) {
        val dir = System.getProperty("wr.screenshots") ?: return
        File(dir).mkdirs()
        ImageIO.write(onAllNodes(isRoot())[0].captureToImage().toAwtImage(), "png", File(dir, "local-$name.png"))
    }

    @Test
    fun `the editor changes the texts and slides, and undoes it`() = runComposeUiTest {
        val (library, id) = written()
        val controller = LocalPresentationsController(library, CoroutineScope(Dispatchers.Default))
        showOnDesktop {
            WriteopiaTheme(darkTheme = false) {
                Box(Modifier.size(900.dp, 1100.dp)) { LocalPresentationEditor(controller, id, openInBrowser = {}) }
            }
        }
        waitForIdle()
        screenshot("editor")
        onNodeWithTag("LocalPresentationEditor.undo").assertIsNotEnabled()

        val cover = checkNotNull(library[id]?.deck).slides.first()
        onNodeWithTag("LocalPresentationEditor.${cover.id}.title").performTextReplacement("Bread for all")
        waitForIdle()
        assertEquals("Bread for all", library[id]?.deck?.slides?.first()?.fields?.first { it.key == "title" }?.text)

        onNodeWithTag("LocalPresentationEditor.undo").assertIsEnabled().performClick()
        waitForIdle()
        assertEquals("Bread at home", library[id]?.deck?.slides?.first()?.fields?.first { it.key == "title" }?.text)

        onNodeWithTag("LocalPresentationEditor.${cover.id}.menu").performClick()
        waitForIdle()
        screenshot("editor-menu")
        onNodeWithText("Delete slide").performClick()
        waitForIdle()
        assertEquals(3, library[id]?.deck?.slides?.size)
    }

    private fun ComposeUiTest.showCard(
        state: LocalPresentationState,
        onAction: (String, LocalPresentationAction) -> Unit = { _, _ -> },
    ) {
        val card = MenuItemUi.PresentationUi(
            documentId = "p1",
            title = "Bread",
            selected = false,
            isFavorite = false,
            parentId = "root",
            url = "",
            workspaceId = "w",
            local = state,
        )
        showOnDesktop {
            WriteopiaTheme(darkTheme = false) {
                SharedTransitionLayout {
                    AnimatedVisibility(visible = true) {
                        NotesCardsScreen(
                            isDarkTheme = false,
                            documents = ResultData.Complete(NotesUi(listOf(card), NotesArrangement.GRID)),
                            showAddMenuState = MutableStateFlow(false),
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this,
                            loadNote = { _, _ -> },
                            selectionListener = { _, _ -> },
                            folderClick = {},
                            moveRequest = { _, _ -> },
                            changeIcon = { _, _, _, _ -> },
                            onSelection = {},
                            newNote = {},
                            newFolder = {},
                            hideShowMenu = {},
                            editFolder = {},
                            onLocalPresentation = onAction,
                            modifier = Modifier.size(700.dp, 500.dp),
                        )
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithContentDescription("Presentation options").performClick()
        waitForIdle()
    }

    @Test
    fun `the card of a finished one exports it and isn't shared`() = runComposeUiTest {
        val asked = mutableListOf<Pair<String, LocalPresentationAction>>()
        showCard(LocalPresentationState.READY) { id, action -> asked += id to action }

        screenshot("card")
        onNodeWithText("Share").assertDoesNotExist()
        onNodeWithText("Continue").assertDoesNotExist()
        onNodeWithText("Export as HTML…").performClick()
        assertEquals(listOf("p1" to LocalPresentationAction.EXPORT), asked)
    }

    @Test
    fun `one stopped before its slides can only be continued or deleted`() = runComposeUiTest {
        val asked = mutableListOf<LocalPresentationAction>()
        showCard(LocalPresentationState.STOPPED) { _, action -> asked += action }

        onNodeWithText("Edit").assertDoesNotExist()
        onNodeWithText("Delete").assertIsDisplayed()
        onNodeWithText("Continue").performClick()
        assertEquals(listOf(LocalPresentationAction.CONTINUE), asked)
    }

    @Test
    fun `waiting is only for the ones that can't be opened`() {
        val (library, id) = written()
        val controller = LocalPresentationsController(library, CoroutineScope(Dispatchers.Default))

        assertEquals(false, controller.waitFor(id))
        assertEquals(false, controller.waitFor("published"))
        controller.edit(id)
        assertTrue(controller.place.value is LocalPresentationsController.Place.Editing)
    }
}
