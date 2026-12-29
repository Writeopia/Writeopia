package io.writeopia.localpresentations

import io.writeopia.ai.structured.LocalAiUnreachableException
import io.writeopia.ai.structured.StructuredAi
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.common.utils.presentations.LocalPresentationState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@OptIn(ExperimentalCoroutinesApi::class)
class LocalPresentationsTest {
    private val defaultLocale = Locale.getDefault()
    private val store = MemoryStore()
    private val viewer = FakeViewer()

    // The texts asserted are the English ones.
    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(defaultLocale)

    private fun TestScope.library(): LocalPresentations {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        return LocalPresentations(
            store,
            viewer,
            catalog,
            localAi = { null },
            preferredLanguages = { listOf("en") },
            tasks = AiTaskManager(dispatcher, backgroundScope),
            scope = backgroundScope,
        )
    }

    private suspend fun TestScope.made(library: LocalPresentations, ai: StructuredAi = goodAi()): String {
        val id = library.create(request(), "root", "w", ai)
        library.settled(id)
        runCurrent()
        return id
    }

    private suspend fun LocalPresentations.settled(id: String) {
        listen("w").first { items -> items.none { it.id == id && it.local?.isWorking == true } }
    }

    @Test
    fun `a presentation is written, opened once and kept`() = runTest {
        val library = library()
        val id = made(library)

        assertTrue(assertNotNull(library[id]).isFinished)
        assertEquals(listOf("http://here/$id/"), viewer.opened)
        assertEquals(library[id], store.saved[id])
        assertEquals(LocalPresentationState.READY, library.listen("w").first().single().local)
        assertEquals(emptyList(), library.listen("another").first())
    }

    @Test
    fun `an AI that can't be reached is told, and continuing writes the rest`() = runTest {
        val library = library()
        val id = made(library, FakeAi { _, _ -> throw LocalAiUnreachableException(Exception()) })
        assertEquals("The local AI can't be reached. Is Ollama running?", library.state.value.failures[id])
        assertEquals(LocalPresentationState.STOPPED, library.listen("w").first().single().local)

        library.resume(id, goodAi())
        library.settled(id)
        assertNull(library.state.value.failures[id])
        assertTrue(assertNotNull(library[id]).isFinished)
    }

    @Test
    fun `what the person changes while it is written stays`() = runTest {
        val library = library()
        val wait = CompletableDeferred<Unit>()
        val good = goodAi()
        val id = library.create(
            request(),
            "root",
            "w",
            FakeAi { request, _ ->
                if ("Write the texts of the slide \"Bread at home\"" in request.prompt) wait.await()
                good.generate(request)
            }
        )
        library.state.first { it[id]?.deck != null }
        library.setText(id, "s1", "title", "My bread")
        library.removeSlide(id, "s2")
        wait.complete(Unit)
        library.settled(id)

        val deck = assertNotNull(library[id]?.deck)
        assertEquals("My bread", deck.slides.first().title)
        assertEquals("Four ingredients", deck.slides.first().fields.last().text)
        assertEquals(listOf("s1", "s3", "s4"), deck.slides.map { it.id })
    }

    @Test
    fun `deleting stops the work and forgets it`() = runTest {
        val library = library()
        val id = library.create(request(), "root", "w", FakeAi { _, _ -> CompletableDeferred<String>().await() })
        runCurrent()
        assertTrue(library.isWorking(id))
        library.delete(id)
        runCurrent()
        assertFalse(library.isWorking(id))
        assertEquals(emptyMap(), store.saved)
    }

    @Test
    fun `moves and favorites are kept`() = runTest {
        val library = library()
        val id = made(library)
        library.move(listOf(id, "a document"), "folder")
        library.setFavorite(listOf(id), true)
        runCurrent()
        val info = assertNotNull(store.saved[id]).info
        assertEquals("folder" to true, info.folderId to info.favorite)
    }

    @Test
    fun `rewriting keeps the old text when it fails, and can be undone`() = runTest {
        val library = library()
        val id = made(library)
        val slide = assertNotNull(library[id]?.deck).slides.first { it.layout == "statement" }

        library.rewrite(id, slide.id, "shorter", FakeAi { _, _ -> "no" })
        library.settled(id)
        assertEquals(slide, library[id]?.deck?.slides?.first { it.id == slide.id })
        assertNotNull(library.state.value.editFailures[id])

        library.rewrite(id, slide.id, "shorter", FakeAi { _, _ -> """{"text":"Short"}""" })
        library.settled(id)
        runCurrent()
        assertEquals("Short", library[id]?.deck?.slides?.first { it.id == slide.id }?.fields?.last()?.text)
        assertFalse(library.state.value.isRewriting(id, slide.id))
        library.undo(id)
        assertEquals("It is easy", library[id]?.deck?.slides?.first { it.id == slide.id }?.fields?.last()?.text)
    }

    @Test
    fun `a rewrite cancelled before it starts lets the slide go`() = runTest {
        val library = library()
        val id = made(library)
        library.addSlide(id, "s1", "wait", FakeAi { _, _ -> CompletableDeferred<String>().await() })
        library.rewrite(id, "s2", "", goodAi())
        runCurrent()
        assertTrue(library.state.value.isRewriting(id, "s2"))
        library.delete(id)
        runCurrent()
        assertFalse(library.state.value.isRewriting(id, "s2"))
    }

    @Test
    fun `a new slide goes after the one chosen`() = runTest {
        val library = library()
        val id = made(library)
        library.addSlide(id, "s2", "about salt", goodAi())
        library.settled(id)
        assertEquals("A new one", library[id]?.deck?.slides?.get(2)?.title)
    }

    @Test
    fun `slides move, texts are added and images are placed`() = runTest {
        val library = library()
        val id = made(library)
        library.moveSlide(id, "s2", 1)
        library.moveSlide(id, "s1", -1)
        assertEquals(listOf("s1", "s3", "s2", "s4"), library[id]?.deck?.slides?.map { it.id })

        library.addText(id, "s2")
        val slide = assertNotNull(library[id]?.deck).slides.first { it.id == "s2" }
        assertEquals("point4", slide.fields.last().key)
        assertEquals(emptyList(), library.missingKeys(slide))

        library.setImage(id, "s2", "photo".encodeToByteArray())
        library.setImagePlace(id, "s2", SlideImage.Place.BACKGROUND)
        library.setImageDescription(id, "s2", "A loaf")
        assertEquals(
            SlideImage("assets/photo.png", "A loaf", SlideImage.Place.BACKGROUND),
            library[id]?.deck?.slides?.first { it.id == "s2" }?.image,
        )
    }

    @Test
    fun `typing is undone as one step, and what the model wrote since stays`() {
        val time = TimeSource.Monotonic.markNow()

        fun deck(title: String, text: String = "") = Deck(
            id = "d",
            title = title,
            language = "en",
            theme = Deck.Theme("paper"),
            slides = listOf(Slide("s1", "cover", Slide.Status.READY, fields = listOf(Slide.Field("subtitle", text)))),
        )

        val history = EditHistory()
            .add(deck(""), deck("a"), "title", time)
            .add(deck("a"), deck("ab"), "title", time + 1.seconds)
            .add(deck("ab"), deck("abc"), "title", time + 9.seconds)
        assertEquals(2, history.undos.size)

        val (undone, after) = assertNotNull(history.undo(deck("abc", "written since")))
        assertEquals(deck("ab", "written since"), undone)
        assertEquals(deck("abc", "written since"), after.redo(undone)?.first)
        assertNull(EditHistory().undo(undone))
    }
}
