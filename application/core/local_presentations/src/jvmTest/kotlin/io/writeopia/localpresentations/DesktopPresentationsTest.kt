package io.writeopia.localpresentations

import io.writeopia.ai.task.AiTaskManager
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.structured.StructuredAi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class DesktopPresentationsTest {
    private val folder: File = Files.createTempDirectory("local-presentations").toFile()
    private val tasks = AiTaskManager(autoRemoveDelayMs = 50)
    private val opened = mutableListOf<String>()
    private val started = mutableListOf<DesktopPresentations>()
    private var model: StructuredAi? = null

    /** As after opening the app. */
    private fun start(workspace: String = "w1"): LocalPresentations {
        val presentations = DesktopPresentations(folder, tasks, { model }, { opened.add(it) }, port = 0)
        started += presentations
        return presentations.forWorkspace(workspace)
    }

    @AfterTest
    fun cleanUp() = runBlocking {
        started.forEach { it.stop() }
        folder.deleteRecursively()
        Unit
    }

    private suspend fun LocalPresentations.finish(id: String): LocalPresentationActivity =
        withTimeout(20.seconds) { activity(id).first { !it.isWorking } }

    private val id = "00000000-0000-0000-0000-000000000001"

    /** A presentation with two written slides and one that failed. */
    private fun saved(): LocalPresentations {
        val slides = listOf(
            Slide("s1", "cover", Slide.Status.READY, fields("title" to "Horta")),
            Slide("s2", "bullets", Slide.Status.READY, fields("title" to "Plano", "point1" to "a", "point2" to "b", "point3" to "c")),
            Slide("s3", "timeline", Slide.Status.FAILED, fields("title" to "Passos")),
        )
        PresentationFiles(folder.resolve("w1")).save(
            LocalPresentation(
                id,
                LocalPresentation.Info(garden, Clock.System.now()),
                Deck(id, "Horta", "pt", Deck.Theme("mono"), slides)
            )
        )
        return start()
    }

    private val LocalPresentations.slides get() = get(id)?.deck?.slides.orEmpty()

    private fun assets() = folder.resolve("w1/$id/assets").list().orEmpty().toList()

    // Making

    @Test
    fun goesOnWhereItStopped() = runBlocking {
        val library = start()
        // The model goes away after the first slide.
        model = FakeModel(NO_COUNT, OUTLINE, SUBTITLE)
        val id = library.create(garden, "f1")
        assertContains(assertNotNull(library.finish(id).failure), "Ollama")
        assertEquals(1, opened.size, "opened once there is an outline")

        val later = start()
        val pending = Slide.Status.PENDING
        assertEquals(listOf(Slide.Status.READY, pending, pending, pending), later[id]?.deck?.slides?.map { it.status })
        assertEquals("f1", later[id]?.info?.folderId)
        val again = FakeModel(STEPS, POINTS, CLOSING)
        model = again
        later.resume(id)
        assertNull(later.finish(id).failure)
        assertEquals(true, later[id]?.isFinished)
        assertEquals(3, again.requests.size)

        later.delete(id)
        assertEquals(emptyList(), start().presentations.value)
    }

    @Test
    fun saysWhenNoModelIsSetUp() = runBlocking {
        val library = start()
        assertEquals(LocalAiStatus.NotSetUp, library.ai())
        val id = library.create(garden)
        assertContains(assertNotNull(library.finish(id).failure), "Settings")
    }

    @Test
    fun nothingOfThePrivateSpaceIsSentToAnotherComputer() = runBlocking {
        val library = start(Workspace.disconnectedWorkspace().id)
        val away = FakeModel(NO_COUNT, OUTLINE, SUBTITLE, STEPS, POINTS, CLOSING, otherComputer = "10.0.0.7")
        model = away
        assertEquals(LocalAiStatus.Refused("10.0.0.7"), library.ai())
        library.prewarm()
        assertContains(assertIs<LocalInterviewAnswer.Failed>(library.interview(garden)).message, "10.0.0.7")
        val id = library.create(garden)
        assertContains(assertNotNull(library.finish(id).failure), "10.0.0.7")
        library.resume(id)
        assertContains(assertNotNull(library.finish(id).failure), "10.0.0.7")
        assertEquals(0, away.requests.size)

        // Made here, it isn't changed there either.
        model = FakeModel(NO_COUNT, OUTLINE, SUBTITLE, STEPS, POINTS, CLOSING)
        assertEquals(LocalAiStatus.Ready(), library.ai())
        library.resume(id)
        assertNull(library.finish(id).failure)
        model = away
        val slide = library[id]!!.deck!!.slides[1].id
        library.rewrite(id, slide, "shorter")
        assertContains(assertNotNull(library.finish(id).editFailure), "10.0.0.7")
        library.addSlide(id, slide, "more")
        assertContains(assertNotNull(library.finish(id).editFailure), "10.0.0.7")
        assertEquals(0, away.requests.size)
    }

    @Test
    fun anOnlineWorkspaceMayUseAnotherComputer() = runBlocking {
        val library = start()
        model = FakeModel(NO_COUNT, OUTLINE, SUBTITLE, STEPS, POINTS, CLOSING, otherComputer = "10.0.0.7")
        assertEquals(LocalAiStatus.Ready("10.0.0.7"), library.ai())
        assertNull(library.finish(library.create(garden)).failure)
    }

    @Test
    fun theFailureIsKnownOnceTheWorkEnds() = runBlocking {
        val library = start()
        val id = library.create(garden)
        repeat(2000) {
            assertNotNull(library.finish(id).failure, "try $it")
            library.resume(id)
        }
        library.finish(id)
        Unit
    }

    @Test
    fun aDeletedPresentationStopsBeingWritten() = runBlocking {
        val library = start()
        var id = ""
        model = FakeModel(NO_COUNT, OUTLINE, SUBTITLE, STEPS, onAsked = { if (library[id]?.deck != null) library.delete(id) })
        id = library.create(garden)
        library.finish(id)
        delay(100)
        assertNull(library[id])
        assertFalse(folder.resolve("w1/$id").exists())
    }

    @Test
    fun workspacesDontMix() = runBlocking {
        model = FakeModel()
        val presentations = DesktopPresentations(folder, tasks, { model }, { true }, port = 0)
        val id = presentations.forWorkspace("w1").create(garden)
        assertNotNull(presentations.forWorkspace("w1")[id])
        assertNull(presentations.forWorkspace("w2")[id])
        presentations.forWorkspace("../../outside").create(garden)
        assertEquals(setOf("w1", "______outside"), folder.list()?.toSet())
    }

    // Editing

    @Test
    fun eachChangeIsSaved() {
        val library = saved()
        library.setText(id, "s2", "point2", "novo")
        library.setTheme(id, "aurora")
        library.moveSlide(id, "s2", -1)
        library.moveSlide(id, "s2", -1)
        library.removeSlide(id, "s1")
        library.setFavorite(id, true)
        library.move(id, "f2")
        val later = start()
        assertEquals(library[id], later[id])
        assertEquals("aurora", later[id]?.deck?.theme?.id)
        assertEquals(listOf("s2", "s3"), later.slides.map { it.id })
        assertEquals("novo", later.slides[0].text("point2"))
        assertEquals("f2" to true, later[id]?.info?.let { it.folderId to it.favorite })
        library.removeSlide(id, "s2")
        library.removeSlide(id, "s3")
        assertEquals(1, library.slides.size, "the last slide stays")
    }

    @Test
    fun textsAreAddedUpToWhatTheLayoutHolds() {
        val library = saved()
        assertTrue(library.hasRoomForText(library.slides[0]))
        library.addText(id, "s2")
        assertEquals("point4", library.slides[1].fields.last().key)
        assertFalse(library.hasRoomForText(library.slides[1]))
        library.addText(id, "s3")
        assertEquals(listOf("title", "step1Label", "step1Text"), library.slides[2].fields.map { it.key })
        library.setText(id, "s3", "step1Text", "Cavar")
        assertEquals(Slide.Status.READY, library.slides[2].status, "written by hand")
    }

    @Test
    fun continuingFillsTheTextsLeftEmpty() = runBlocking {
        val library = saved()
        library.addText(id, "s3")
        library.setText(id, "s3", "title", "")
        model = FakeModel(STEPS)
        library.resume(id)
        assertNull(library.finish(id).failure)
        val slide = library.slides[2]
        assertEquals(Slide.Status.READY, slide.status)
        assertEquals(listOf("title"), slide.fields.filter { it.text.isEmpty() }.map { it.key }, "the title was emptied by the person")
    }

    @Test
    fun knowsHowMuchFits() {
        val library = saved()
        val timeline = Slide("x", "timeline", Slide.Status.READY, emptyList())
        assertEquals(60, library.limit(timeline, "title"))
        assertEquals(22, library.limit(timeline, "step3Label"))
        assertEquals(80, library.limit(timeline, "step3Text"))
        assertEquals(90, library.limit(library.slides[1], "point4"))
        assertNull(library.limit(timeline, "other"))
    }

    @Test
    fun everyChangeCanBeUndoneAndMadeAgain() = runBlocking {
        val library = saved()
        val decks = mutableListOf(library[id]?.deck)
        listOf<() -> Unit>(
            { library.setText(id, "s2", "point2", "novo") },
            { library.setTheme(id, "aurora") },
            { library.addText(id, "s2") },
            { library.moveSlide(id, "s2", -1) },
            { library.removeSlide(id, "s2") },
            { library.setText(id, "s3", "title", "Cavar") },
            { library.setTitle(id, "Outra") },
        ).forEach { change ->
            change()
            decks += library[id]?.deck
        }
        decks.dropLast(1).reversed().forEach { deck ->
            library.undo(id)
            assertEquals(deck, library[id]?.deck)
        }
        assertFalse(library.activity(id).first().canUndo)
        decks.drop(1).forEach { deck ->
            library.redo(id)
            assertEquals(deck, library[id]?.deck)
        }
        assertFalse(library.activity(id).first().canRedo)
        library.undo(id)
        library.setTheme(id, "paper")
        assertFalse(library.activity(id).first().canRedo, "a new change ends what could be made again")
    }

    @Test
    fun typingIsUndoneTogether() {
        val library = saved()
        listOf("n", "no", "nov").forEach { library.setText(id, "s2", "point1", it) }
        library.setText(id, "s2", "point2", "x")
        library.undo(id)
        assertEquals("nov", library.slides[1].text("point1"))
        library.undo(id)
        assertEquals("a", library.slides[1].text("point1"))

        val time = TestTimeSource()
        val history = EditHistory(time)

        fun deck(title: String) = library[id]!!.deck!!.copy(title = title)
        history.add(deck("a"), deck("ab"), "title")
        time += 1.seconds
        history.add(deck("ab"), deck("abc"), "title")
        time += 5.seconds
        history.add(deck("abc"), deck("abcd"), "title")
        assertEquals("abc", history.undo(deck("abcd"))?.title, "after a pause")
        assertEquals("a", history.undo(deck("abc"))?.title)
        assertFalse(history.canUndo)
    }

    @Test
    fun undoingKeepsWhatTheModelWroteSince() = runBlocking {
        val library = saved()
        library.setText(id, "s3", "title", "Outro")
        library.moveSlide(id, "s3", -1)
        model = FakeModel(STEPS)
        library.resume(id)
        library.finish(id)
        library.undo(id)
        library.undo(id)
        assertEquals(listOf("s1", "s2", "s3"), library.slides.map { it.id })
        assertEquals("Passos", library.slides[2].title)
        assertEquals(Slide.Status.READY, library.slides[2].status)
        assertEquals("Cavar", library.slides[2].text("step1Text"))
    }

    @Test
    fun editsMadeWhileTheModelWritesAreKept() = runBlocking {
        val library = saved()
        model = FakeModel(
            STEPS,
            onAsked = {
                library.setText(id, "s3", "title", "Outro título")
                library.setText(id, "s2", "point1", "mudou")
                library.removeSlide(id, "s1")
            }
        )
        library.resume(id)
        library.finish(id)
        assertEquals(listOf("s2", "s3"), library.slides.map { it.id })
        assertEquals("mudou", library.slides[0].text("point1"))
        assertEquals("Outro título", library.slides[1].title)
        assertEquals("Cavar", library.slides[1].text("step1Text"))
    }

    @Test
    fun rewritingKeepsTheOldTextsWhenItFails() = runBlocking {
        val library = saved()
        val before = library.slides[1]
        model = FakeModel("{", "{")
        library.rewrite(id, "s2", "mais curto")
        val failed = library.finish(id)
        assertEquals(before, library.slides[1])
        assertNotNull(failed.editFailure)
        assertEquals(emptySet(), failed.rewriting)

        var rewriting = emptySet<String>()
        val again = FakeModel(
            """{"point":["x","y","z"]}""",
            onAsked = {
                rewriting = runBlocking { library.activity(id).first().rewriting }
                library.setText(id, "s2", "title", "Plano novo")
            }
        )
        model = again
        library.rewrite(id, "s2", "mais curto")
        assertNull(library.finish(id).editFailure)
        assertEquals(setOf("s2"), rewriting)
        assertEquals("x", library.slides[1].text("point1"))
        assertEquals("Plano novo", library.slides[1].title, "changed while it was written")
        library.undo(id)
        assertEquals("a", library.slides[1].text("point1"))
        assertContains(again.requests[0].prompt, "mais curto")
    }

    @Test
    fun aNewSlideGoesAfterTheOneChosen() = runBlocking {
        val library = saved()
        model = FakeModel("""{"layout":"bullets","title":"Custos"}""", POINTS)
        library.addSlide(id, "s1", "quanto custa")
        library.finish(id)
        assertEquals(listOf("Horta", "Custos", "Plano", "Passos"), library.slides.map { it.title })
        assertEquals(4, library.slides.map { it.id }.toSet().size)
    }

    // Images

    private fun picture(width: Int, height: Int, transparent: Boolean = false): ByteArray {
        val surface = Surface.makeRasterN32Premul(width, height)
        if (!transparent) surface.canvas.clear(Color.RED)
        return surface.makeImageSnapshot()
            .encodeToData(if (transparent) EncodedImageFormat.PNG else EncodedImageFormat.JPEG, 90)!!.bytes
    }

    /** A JPEG as a camera held upright writes it: turned, with an EXIF block that says so. */
    private fun photo(width: Int, height: Int): ByteArray {
        val jpeg = picture(width, height)
        val tiff = "II".encodeToByteArray() + byteArrayOf(42, 0, 8, 0, 0, 0, 1, 0, 0x12, 1, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0)
        val exif = "Exif".encodeToByteArray() + byteArrayOf(0, 0) + tiff
        val length = exif.size + 2
        return jpeg.copyOf(2) + byteArrayOf(-1, 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + exif +
            jpeg.copyOfRange(2, jpeg.size)
    }

    @Test
    fun imagesAreMadeSmallerAndForgetWhereTheyWereTaken() {
        val kept = SlideImageFile.of(photo(4000, 1000))
        val image = Image.makeFromEncoded(kept.data)
        assertEquals(640 to 2560, image.width to image.height, "turned the way the camera was held")
        assertFalse("Exif" in kept.data.decodeToString())
        assertTrue(kept.name.endsWith(".jpg"))

        val small = SlideImageFile.of(picture(40, 10, transparent = true))
        assertEquals(40, Image.makeFromEncoded(small.data).width)
        assertTrue(small.name.endsWith(".png"), "keeps what is transparent")
        assertFailsWith<SlideImageFile.Unreadable> { SlideImageFile.of("<svg onload='x'/>".encodeToByteArray()) }
    }

    @Test
    fun anImageIsReplacedRemovedAndExported() = runBlocking {
        val library = saved()
        val file = folder.resolve("picture.jpg")
        file.writeBytes(picture(40, 30))
        assertTrue(library.setImage(id, "s2", file.path).isSuccess)
        library.setImagePlace(id, "s2", SlideImage.Place.BACKGROUND)
        val first = assertNotNull(library.slides[1].image)
        library.setImage(id, "s2", file.path)
        val second = assertNotNull(library.slides[1].image)
        assertEquals(SlideImage.Place.BACKGROUND, second.place)
        assertNotEquals(first.name, second.name)
        library.undo(id)
        assertEquals(first, library.slides[1].image)
        assertContains(assets(), first.name)
        library.redo(id)
        assertEquals(second, library.slides[1].image)

        val page = File(library.export(id, folder.path).getOrThrow())
        assertEquals("Horta.html", page.name)
        assertContains(page.readText(), "data:image/jpeg;base64,")
        assertEquals("Horta 2.html", File(library.export(id, folder.path).getOrThrow()).name, "never over another file")

        start()
        assertEquals(listOf(second.name), assets(), "starting again deletes the unused ones")
        library.removeImage(id, "s2")
        start()
        assertEquals(emptyList(), assets())
        assertTrue(library.setImage(id, "s2", page.path).isFailure)
    }

    // The server

    private val http = HttpClient.newHttpClient()

    private fun get(url: String, method: String = "GET"): HttpResponse<String> = http.send(
        HttpRequest.newBuilder(URI(url)).method(method, HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString()
    )

    @Test
    fun servesTheDeckAndNothingElse() = runBlocking {
        val library = saved()
        folder.resolve("picture.jpg").writeBytes(picture(40, 30))
        library.setImage(id, "s2", folder.resolve("picture.jpg").path)
        library.setText(id, "s1", "title", "Linha\nnova")
        val url = assertNotNull(library.url(id))
        val page = get(url)
        assertContains(page.body(), "slides.js")
        assertContains(page.headers().firstValue("Content-Security-Policy").get(), "default-src 'none'")
        assertEquals(200, get(url + "slides.js").statusCode())
        assertEquals(library[id]?.deck, PresentationJson.decodeFromString<Deck>(get(url + "deck.json").body()))
        val image = get(url + library.slides[1].image?.src)
        assertEquals("image/jpeg", image.headers().firstValue("Content-Type").get())

        val root = url.removeSuffix("$id/")
        listOf(
            "${root}other/",
            "${url}catalog.json",
            "${url}info.json",
            "${url}assets/b.jpg",
            "${url}assets/..",
            "$url..%2f..%2finfo.json",
            "${url}assets/..%2finfo.json",
            root,
            "http://127.0.0.1:${URI(url).port}/wrong/$id/"
        ).forEach { assertEquals(404, get(it).statusCode(), it) }
        assertEquals(405, get(url, "POST").statusCode())
        assertEquals(403, statusWithHost(url, "evil.example:${URI(url).port}"))
        assertEquals(200, statusWithHost(url, "localhost:${URI(url).port}"))
    }

    /** The JDK's client doesn't let a request say another host. */
    private fun statusWithHost(url: String, host: String): Int =
        java.net.Socket("127.0.0.1", URI(url).port).use { socket ->
            socket.getOutputStream().write("GET ${URI(url).path} HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".encodeToByteArray())
            socket.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
        }

    @Test
    fun sendsTheDeckAgainWhenItChanges() = runBlocking {
        val library = saved()
        val url = assertNotNull(library.url(id))
        assertFalse(library.activity(id).first().isShown, "having the address is not enough")
        val lines = http.send(HttpRequest.newBuilder(URI(url + "events")).build(), HttpResponse.BodyHandlers.ofInputStream())
            .body().bufferedReader()

        fun title() = generateSequence { lines.readLine() }.first { it.startsWith("data: ") }
            .let { PresentationJson.decodeFromString<Deck>(it.removePrefix("data: ")).title }

        withTimeout(20.seconds) {
            assertEquals("Horta", title())
            assertTrue(library.activity(id).first().isShown)
            library.setTitle(id, "Depois")
            assertEquals("Depois", title())
        }
        lines.close()
    }

    @Test
    fun usesAnotherPortWhenItsOwnIsTaken() = runBlocking {
        val decks = object : ShownDecks {
            override fun deck(id: String): Deck? = null

            override fun changes(id: String) = kotlinx.coroutines.flow.emptyFlow<Deck>()

            override fun asset(id: String, name: String): ByteArray? = null

            override fun onShown(id: String) = Unit
        }
        val port = java.net.ServerSocket(0).use { it.localPort }
        val first = SlidesServer(decks, port)
        val second = SlidesServer(decks, port)
        assertEquals(port, URI(first.url("a")).port)
        val other = URI(second.url("a")).port
        assertNotEquals(port, other)
        assertEquals(404, get("http://127.0.0.1:$other/x").statusCode())
        first.stop()
        second.stop()
    }

    @Test
    fun aSlideBroughtBackMeanwhileLeavesNoRoomForTheNewOne() = runBlocking {
        saved()
        val slides = List(LocalPresentations.MAX_SLIDES) { Slide("n$it", "cover", Slide.Status.READY, fields("title" to "$it")) }
        val files = PresentationFiles(folder.resolve("w1"))
        val full = files.all().single()
        files.save(full.copy(deck = full.deck?.copy(slides = slides)))
        val library = start()
        library.removeSlide(id, "n5")
        model = FakeModel("""{"layout":"bullets","title":"Novo"}""", POINTS, onAsked = { library.undo(id) })
        library.addSlide(id, "n0", "")
        assertContains(assertNotNull(library.finish(id).editFailure), "${LocalPresentations.MAX_SLIDES} slides")
        assertEquals(slides, library.slides)
    }

    @Test
    fun saysWhenAChangeIsNotSaved() = runBlocking {
        val library = saved()
        // A file where the folder was: nothing can be written there, whoever runs this.
        val place = folder.resolve("w1/$id")
        place.deleteRecursively()
        place.writeText("")
        library.setText(id, "s1", "title", "Outra")
        assertTrue(library.activity(id).first().isUnsaved)
        library.dismissEditFailure(id)
        assertTrue(library.activity(id).first().isUnsaved, "until it is written")

        place.delete()
        library.setText(id, "s1", "title", "Outra horta")
        assertFalse(library.activity(id).first().isUnsaved)
        assertEquals("Outra horta", start().slides[0].title)
    }

    @Test
    fun onePartlyDeletedIsStillListed() {
        saved()
        val place = folder.resolve("w1")
        assertFalse(PresentationFiles(place) { it.name != "deck.json" && it.delete() }.delete(id))
        assertEquals(id, PresentationFiles(place).all().single().id)
        assertTrue(PresentationFiles(place).delete(id))
        assertFalse(place.resolve(id).exists())
    }

    @Test
    fun whatCannotBeDeletedStays() {
        saved()
        var isInUse = true
        val files = PresentationFiles(folder.resolve("w1")) { !(isInUse && it.name == "deck.json") && it.delete() }
        val library = DesktopLocalPresentations(files, tasks, { model }, { "" }, { true })
        assertFalse(library.delete(id))
        assertNotNull(library[id])

        isInUse = false
        assertTrue(library.delete(id))
        assertNull(library[id])
        assertEquals(emptyList(), start().presentations.value)
    }
}
